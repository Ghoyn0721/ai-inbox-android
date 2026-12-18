package com.aiinbox.core.database

import android.content.Context
import java.util.UUID
import androidx.room.withTransaction
import com.aiinbox.core.contract.*
import com.aiinbox.core.contract.ListenerEventType.*

data class TodayDashboardStats(
    val todayTotal: Long = 0,
    val todayP0: Long = 0,
    val todayP1: Long = 0,
    val todayP2: Long = 0,
    val todayP3: Long = 0,
    val todayOther: Long = 0,
    val todaySkipped: Long = 0,
    val todayWeChat: Long = 0,
    val todayWeCom: Long = 0,
    val todayQq: Long = 0,
    val todayQqMail: Long = 0,
    val todayDingTalk: Long = 0,
    val todayDiscord: Long = 0,
    val todayGitHub: Long = 0,
    val todayGmail: Long = 0,
    val lastReceivedAtMillis: Long? = null
)

/** Source-scoped counts from AnalysisDao. Incomplete messages can also have a priority. */
data class PriorityCounts(
    val allCount: Long = 0,
    val p0Count: Long = 0,
    val p1Count: Long = 0,
    val p2Count: Long = 0,
    val p3Count: Long = 0,
    val pendingOrIncompleteCount: Long = 0
)

data class IngestSummary(val inserted: Int, val duplicates: Int, val ignoredReason: String? = null,
    val insertedMessageIds: List<Long> = emptyList())
data class ExportSnapshot(
    val stats: MessageStats,
    val events: List<ListenerEventEntity>,
    val messages: List<CapturedMessageEntity>,
    val analyses: List<MessageAnalysisEntity> = emptyList(),
    val usage: AiUsageStats = AiUsageStats()
)

class InboxRepository(
    private val db: AppDatabase,
    private val parser: NotificationParser = WeChatWeComNotificationParser(),
    private val dedupe: MessageDeduplicator = MessageDeduplicator()
) : AnalysisDao by db.analysis(), WorkflowDao by db.workflow() {
    constructor(context: Context) : this(AppDatabase.getInstance(context))

    // Only local writes notify the scheduler. Pulls use the underlying DAOs directly.
    var onSyncChange: () -> Unit = {}
    var onSyncDelete: (kind: String, syncId: String, updatedAt: Long) -> Unit = { _, _, _ -> }

    override suspend fun upsertAnalysis(entity: MessageAnalysisEntity) {
        db.withTransaction {
            db.analysis().upsertAnalysis(entity)
            touchMessage(entity.messageId, System.currentTimeMillis())
        }
        if (entity.priority == "P0" || entity.priority == "P1" || entity.actionRequired) onSyncChange()
    }

    override suspend fun upsertBriefing(entity: DailyBriefingEntity): Long = db.withTransaction {
        // Generation can span a complete sync. Stamp the local write at commit time.
        val previous = findBriefingByDate(entity.briefingDate)
        val stamp = maxOf(System.currentTimeMillis(), entity.generatedAtMillis, (previous?.updatedAtMillis ?: -1) + 1)
        db.workflow().upsertBriefing(entity.copy(updatedAtMillis = stamp))
    }

    suspend fun editTodo(id: Long, title: String, priority: PriorityLevel, deadline: String?): Boolean =
        db.withTransaction {
            val current = findTodoById(id) ?: return@withTransaction false
            upsertTodo(current.copy(title = title.trim(), priority = priority.name, deadlineText = deadline,
                deadlineAtMillis = DeadlineParser.parseMillis(deadline, current.createdAtMillis),
                updatedAtMillis = System.currentTimeMillis()))
            true
        }

    override suspend fun upsertTodo(todo: TodoEntity): Long {
        val id = db.withTransaction {
            val old = if (todo.id == 0L) null else findTodoById(todo.id)
            val stamp = maxOf(System.currentTimeMillis(), todo.updatedAtMillis, (old?.updatedAtMillis ?: -1) + 1)
            db.workflow().upsertTodo(todo.copy(updatedAtMillis = stamp,
                syncId = old?.syncId ?: todo.syncId ?: UUID.randomUUID().toString()))
        }
        onSyncChange()
        return id
    }

    override suspend fun markDone(id: Long, now: Long) {
        db.workflow().markDone(id, now)
        onSyncChange()
    }

    override suspend fun reopen(id: Long, now: Long) {
        db.workflow().reopen(id, now)
        onSyncChange()
    }

    override suspend fun snooze(id: Long, untilMillis: Long, now: Long) {
        db.workflow().snooze(id, untilMillis, now)
        onSyncChange()
    }

    override suspend fun wakeSnoozed(now: Long): Int =
        db.workflow().wakeSnoozed(now).also { if (it > 0) onSyncChange() }

    override suspend fun deleteTodo(id: Long) {
        db.withTransaction {
            val todo = findTodoById(id) ?: return@withTransaction
            todo.syncId?.let { onSyncDelete("todo", it, maxOf(System.currentTimeMillis(), todo.updatedAtMillis + 1)) }
            db.workflow().deleteTodo(id)
        }
        onSyncChange()
    }

    override suspend fun deleteMessage(messageId: Long) {
        db.withTransaction {
            val m = findMessageWithAnalysis(messageId)?.message ?: return@withTransaction
            m.syncId?.let { onSyncDelete("message", it, maxOf(System.currentTimeMillis(), m.updatedAtMillis + 1)) }
            db.analysis().deleteMessage(messageId)
        }
        onSyncChange()
    }

    private suspend fun messageKey(m: CapturedMessageEntity): String {
        m.syncId?.let { return it }
        val key = UUID.nameUUIDFromBytes("message/${m.id}/${m.firstSeenAtMillis}/${m.dedupeFingerprint}".toByteArray())
        return key.toString().also { assignMessageSyncId(m.id, it) }
    }

    suspend fun outgoingMessages(since: Long, scope: SyncScope, afterId: Long, limit: Int) = db.withTransaction {
        modifiedMessages(since, scope == SyncScope.ALL_MESSAGES, afterId, limit).map { (m, a) ->
            m.id to SyncMessageDto(messageKey(m), m.sourceType, m.chatType, m.conversationLabel,
                m.groupName, m.sender, m.body, m.receivedAtMillis, a?.priority, a?.status, a?.summary,
                a?.reason, a?.actionRequired == true, a?.suggestedAction, a?.deadline, a?.confidence,
                m.externalUrl, m.originPlatform, m.updatedAtMillis)
        }
    }

    suspend fun outgoingTodos(since: Long, afterId: Long, limit: Int) = db.withTransaction {
        modifiedTodos(since, afterId, limit).map { t ->
            val key = t.syncId ?: UUID.nameUUIDFromBytes("todo/${t.id}/${t.createdAtMillis}".toByteArray())
                .toString().also { assignTodoSyncId(t.id, it) }
            val source = t.sourceMessageId?.let { findMessageWithAnalysis(it)?.message }?.let { messageKey(it) }
            t.id to SyncTodoDto(key, source, t.title.replace(Regex("[\\x00-\\x1f]"), " ").trim().take(4096),
                t.priority, t.status, t.deadlineText, t.deadlineAtMillis, t.snoozedUntilMillis,
                t.isManual, t.createdAtMillis, t.updatedAtMillis)
        }
    }

    // Match by stable keys inside the write transaction. Never REPLACE a message:
    // deleting and reinserting would detach its todo and cascade its analysis.
    private suspend fun applyMessage(row: SyncMessageDto) {
        val existing = findMessageBySyncId(row.syncId)
        val old = existing?.message
        if (old != null && old.updatedAtMillis >= row.updatedAtMillis) return
        if (row.deleted) {
            if (old != null) db.analysis().deleteMessage(old.id)
            return
        }
        val blank = row.body.isNullOrBlank()
        val base = old ?: CapturedMessageEntity(
            sourceType = row.sourceType, packageName = "sync.hub", notificationKey = row.syncId,
            notificationId = 0, notificationTag = null, groupKey = null, chatType = row.chatType,
            conversationLabel = null, groupName = null, sender = null, body = null, rawTitle = null,
            rawText = null, receivedAtMillis = row.receivedAtMillis, sourceMessageTimeMillis = null,
            foldedCount = null, captureStatus = "PARTIAL", contentKind = "EMPTY", parseNotes = null,
            diagnosticMetaJson = "{}", dedupeFingerprint = "hub/${row.syncId}",
            firstSeenAtMillis = row.receivedAtMillis, lastSeenAtMillis = row.receivedAtMillis, syncId = row.syncId)
        val message = base.copy(sourceType = row.sourceType, chatType = row.chatType,
            conversationLabel = row.conversationLabel, groupName = row.groupName, sender = row.sender,
            body = row.body, receivedAtMillis = row.receivedAtMillis, originPlatform = row.originPlatform,
            externalUrl = row.externalUrl, updatedAtMillis = row.updatedAtMillis,
            captureStatus = if (blank) "PARTIAL" else "COMPLETE", contentKind = if (blank) "EMPTY" else "TEXT")
        val id = if (old == null) messages.insert(message) else {
            updateSyncedMessage(message)
            old.id
        }
        if (row.analysisStatus == null && row.priority == null && row.summary == null && row.reason == null &&
            !row.actionRequired && row.suggestedAction == null && row.deadline == null && row.confidence == null) {
            deleteAnalysis(id)
        } else {
            db.analysis().upsertAnalysis(MessageAnalysisEntity(id, "hub/${row.syncId}",
                row.analysisStatus ?: "ANALYZED", row.updatedAtMillis, row.priority, row.summary, row.reason,
                row.actionRequired, row.suggestedAction, row.deadline, confidence = row.confidence,
                alertNotifiedAtMillis = existing?.analysis?.alertNotifiedAtMillis))
        }
    }

    suspend fun applySyncPage(page: SyncPullResult, pending: Map<String, String>,
        deleted: (String) -> Map<String, Long>): Map<String, String> = db.withTransaction {
            // Read local deletion clocks after obtaining the Room write lock.
            val removedMessages = deleted("message")
            val removedTodos = deleted("todo")
            for (row in page.messages) {
                if ((removedMessages[row.syncId] ?: -1) < row.updatedAtMillis) applyMessage(row)
            }
            val links = pending.toMutableMap()
            for (row in page.todos) {
                if ((removedTodos[row.syncId] ?: -1) >= row.updatedAtMillis) continue
                val old = findTodoBySyncId(row.syncId)
                if (old != null && old.updatedAtMillis >= row.updatedAtMillis) {
                    // Rebuild a pending link if the app stopped after committing the page to Room.
                    if (old.updatedAtMillis == row.updatedAtMillis && old.sourceMessageId == null) {
                        row.sourceMessageSyncId?.let { links[row.syncId] = it }
                    }
                    continue
                }
                links.remove(row.syncId)
                if (row.deleted) {
                    if (old != null) db.workflow().deleteTodo(old.id)
                    continue
                }
                val source = row.sourceMessageSyncId?.let { findMessageBySyncId(it)?.message?.id }
                val available = source?.takeIf {
                    val owner = findTodoBySourceMessageId(it)
                    owner == null || owner.syncId == row.syncId
                }
                if (row.sourceMessageSyncId != null && available == null) {
                    links[row.syncId] = requireNotNull(row.sourceMessageSyncId)
                }
                val keepReminder = old != null && old.deadlineAtMillis == row.deadlineAtMillis && old.status == row.status
                db.workflow().upsertTodo(TodoEntity(old?.id ?: 0, available, row.isManual, row.title,
                    row.priority, row.status, row.deadlineText, row.deadlineAtMillis, row.snoozedUntilMillis,
                    if (keepReminder) old?.lastRemindedAtMillis else null,
                    if (keepReminder) old?.remindCount ?: 0 else 0, row.createdAtMillis, row.updatedAtMillis, row.syncId))
            }
            // The server pages changes by sequence, so a parent may arrive on a later page.
            for ((todoKey, sourceKey) in links.toMap()) {
                val todo = findTodoBySyncId(todoKey)
                if (todo == null || todo.sourceMessageId != null) {
                    links.remove(todoKey)
                    continue
                }
                val source = findMessageBySyncId(sourceKey)?.message ?: continue
                if (findTodoBySourceMessageId(source.id) == null) {
                    db.workflow().upsertTodo(todo.copy(sourceMessageId = source.id))
                    links.remove(todoKey)
                }
            }
            for (row in page.briefings) {
                val old = findBriefingByDate(row.briefingDate)
                if (old != null && old.updatedAtMillis >= row.updatedAtMillis) continue
                saveBriefing(DailyBriefingEntity(old?.id ?: 0, row.briefingDate, row.headline,
                    row.contentJson, row.fromAi, row.createdAtMillis, row.updatedAtMillis))
            }
            links
        }

    private val messages = db.messages()
    private val events = db.events()

    suspend fun ensureDefaultKeywordsSeeded() =
        insertKeywords(DefaultCampusKeywords.words.map { KeywordRuleEntity(keyword = it) })

    suspend fun applyKeywords(selected: List<String>, replace: Boolean) = db.withTransaction {
        val words = selected.map(String::trim).filter(String::isNotEmpty).distinctBy { it.lowercase() }
        if (words.isEmpty()) return@withTransaction
        if (replace) clearKeywords()
        val existing = keywordRules().mapTo(mutableSetOf()) { it.keyword.lowercase() }
        insertKeywords(words.filterNot { it.lowercase() in existing }.map { KeywordRuleEntity(keyword = it) })
    }

    suspend fun replaceSyncedRules(expected: SettingsBackupData, replacement: SettingsBackupData): Boolean =
        db.withTransaction {
            val current = filterContext(AiOutboundPolicy.ALL_EXCEPT_BLACKLIST)
            if (current.chatRules != expected.chatRules || current.keywordRules != expected.keywords) {
                return@withTransaction false
            }
            replaceRules(replacement)
            true
        }

    suspend fun replaceRules(backup: SettingsBackupData) = db.withTransaction {
        clearKeywords()
        clearChats()
        insertKeywords(backup.keywords.map { KeywordRuleEntity(keyword = it.keyword, enabled = it.enabled) })
        for (rule in backup.chatRules) {
            upsertChatRule(ChatRuleEntity(value = rule.value, action = rule.action.name, target = rule.target.name,
                sourceType = rule.sourceType?.name, enabled = rule.enabled))
        }
    }

    suspend fun resetDefaultKeywords() = db.withTransaction {
        clearKeywords()
        ensureDefaultKeywordsSeeded()
    }

    suspend fun setConversationRule(value: String, action: RuleAction?, target: RuleMatchTarget, sourceType: String?) =
        db.withTransaction {
            val name = value.trim()
            if (name.isEmpty()) return@withTransaction
            val key = name.lowercase()
            chatRules().filter {
                it.target == target.name && it.sourceType == sourceType && it.value.trim().lowercase() == key
            }.forEach { deleteChatRule(it.id) }
            if (action != null) {
                upsertChatRule(ChatRuleEntity(value = name, action = action.name, target = target.name, sourceType = sourceType))
            }
        }

    suspend fun filterContext(policy: AiOutboundPolicy, groupNoise: GroupNoisePolicy = GroupNoisePolicy()) = db.withTransaction {
        FilterContext(policy, chatRules().map {
            ChatRule(it.value, RuleAction.valueOf(it.action), RuleMatchTarget.valueOf(it.target),
                it.sourceType?.let(SourceType::valueOf), it.enabled)
        }, keywordRules().map { KeywordRule(it.keyword, it.enabled) }, groupNoise)
    }

    fun observeMessages(sourceType: String?, onlyIncomplete: Boolean, query: String?) =
        messages.observeMessages(sourceType, onlyIncomplete, query?.trim()?.ifEmpty { null })
    fun observeStats() = messages.observeStats()
    fun observeEvents() = events.observeRecent()

    suspend fun ingestSnapshot(snapshot: RawNotificationSnapshot, options: ParseOptions) = db.withTransaction {
        val outcome = parser.parse(snapshot, options)
        if (outcome is ParseOutcome.Ignored) {
            log(FILTERED_OUT, "已跳过通知", snapshot.packageName, outcome.reason)
            return@withTransaction IngestSummary(0, 0, outcome.reason)
        }
        outcome as ParseOutcome.Parsed
        outcome.warning?.let { log(PARSE_WARNING, "解析存在限制", snapshot.packageName, it) }
        var duplicates = 0
        val ids = mutableListOf<Long>()
        for (message in outcome.messages) {
            val fingerprint = dedupe.computeFingerprint(message)
            // 历史 MessagingStyle 条目可能在很久之后再次出现。
            val since = if (message.sourceMessageTimeMillis != null) Long.MIN_VALUE
                else message.receivedAtMillis.coerceAtLeast(Long.MIN_VALUE + 15_000) - 15_000
            val candidates = messages.findRecentByFingerprint(fingerprint, since).map {
                DedupeExistingRecord(it.id, it.dedupeFingerprint, it.notificationKey,
                    it.receivedAtMillis, it.sourceMessageTimeMillis, it.foldedCount)
            }
            val now = System.currentTimeMillis()
            when (val decision = dedupe.decide(message, fingerprint, candidates)) {
                DedupeDecision.KeepNew -> ids += messages.insert(message.toEntity(fingerprint, now))
                is DedupeDecision.DuplicateOf -> {
                    duplicates++
                    messages.markDuplicate(decision.existingId, now)
                    log(DEDUP_SKIPPED, "已合并重复消息", snapshot.packageName, decision.reason)
                }
            }
        }
        IngestSummary(ids.size, duplicates, insertedMessageIds = ids)
    }

    private suspend fun log(type: ListenerEventType, summary: String, pkg: String?, detail: String?) {
        events.insert(ListenerEventEntity(createdAtMillis = System.currentTimeMillis(), eventType = type.name,
            packageName = pkg, summary = summary, detail = detail))
        events.trimToLatest()
    }

    suspend fun recordEvent(type: ListenerEventType, summary: String, packageName: String? = null, detail: String? = null) =
        db.withTransaction { log(type, summary, packageName, detail) }

    suspend fun recentCorrectionHints(limit: Int = 8): List<UserCorrectionHint> =
        getRecentCorrectionsSnapshot(limit.coerceAtLeast(0)).map {
            UserCorrectionHint(it.conversationLabel, PriorityLevel.valueOf(it.newPriority),
                it.previousPriority?.let(PriorityLevel::valueOf), SourceType.valueOf(it.sourceType))
        }

    suspend fun createManualTodo(title: String, priority: PriorityLevel = PriorityLevel.P1,
        deadlineText: String? = null, deadlineAtMillis: Long? = null): Long {
        require(title.isNotBlank())
        val now = System.currentTimeMillis()
        return upsertTodo(TodoEntity(title = title.trim(), priority = priority.name, isManual = true, createdAtMillis = now,
            deadlineText = deadlineText, deadlineAtMillis = deadlineAtMillis ?: DeadlineParser.parseMillis(deadlineText, now)))
    }

    suspend fun createTodoFromMessage(messageId: Long): Long? = db.withTransaction {
        val item = findMessageWithAnalysis(messageId) ?: return@withTransaction null
        // A repeated notification action must not overwrite a user-edited deadline.
        if (findTodoBySourceMessageId(messageId) != null) return@withTransaction null
        insertTodoIfAbsent(item.message, item.analysis)
    }

    suspend fun syncTodoFromAnalysis(item: MessageWithAnalysis, entity: MessageAnalysisEntity): Long? {
        if (entity.priority !in setOf("P0", "P1") && !entity.actionRequired) return null
        return db.withTransaction { insertTodoIfAbsent(item.message, entity) }
    }

    private fun similarTitles(left: String, right: String): Boolean {
        val a = left.lowercase().filter(Char::isLetterOrDigit)
        val b = right.lowercase().filter(Char::isLetterOrDigit)
        if (a.isEmpty() || b.isEmpty()) return false
        if (a.contains(b) || b.contains(a)) return true
        val pairs = a.windowed(2).groupingBy { it }.eachCount().toMutableMap()
        var overlap = 0
        for (pair in b.windowed(2)) {
            val count = pairs[pair] ?: continue
            if (count > 0) {
                pairs[pair] = count - 1
                overlap++
            }
        }
        // Dice = 2 * overlap / total bigram count. Compare against 0.5 without division.
        return overlap > 0 && 4 * overlap >= a.length + b.length - 2
    }

    private suspend fun insertTodoIfAbsent(message: CapturedMessageEntity, analysis: MessageAnalysisEntity?): Long? {
        val original = findTodoBySourceMessageId(message.id)
        if (original?.status == TodoStatus.DONE.name) return null
        val now = System.currentTimeMillis()
        val deadline = analysis?.deadline?.takeIf { it.isNotBlank() && message.body.orEmpty().contains(it) }
        val title = listOfNotNull(analysis?.suggestedAction, analysis?.summary, message.body, message.conversationLabel)
            .firstOrNull { it.isNotBlank() }?.take(160) ?: "消息待办"
        val due = DeadlineParser.parseMillis(deadline, message.sourceMessageTimeMillis ?: message.receivedAtMillis)
        val label = message.conversationLabel
        val recent = if (original == null && !label.isNullOrBlank()) {
            findRecentActiveTodosByConversation(message.sourceType, label, now - 43_200_000L)
        } else emptyList()
        val match = original ?: recent.firstOrNull { similarTitles(it.title, title) }
            ?: recent.singleOrNull()?.takeIf {
                deadline != null && (it.deadlineText != deadline || it.deadlineAtMillis != due)
            }
        if (match != null) {
            val changed = deadline != null && (match.deadlineText != deadline || match.deadlineAtMillis != due)
            upsertTodo(match.copy(priority = if (analysis?.priority == "P0") "P0" else match.priority,
                deadlineText = deadline ?: match.deadlineText,
                deadlineAtMillis = if (changed) due else match.deadlineAtMillis,
                lastRemindedAtMillis = if (changed) null else match.lastRemindedAtMillis,
                remindCount = if (changed) 0 else match.remindCount, updatedAtMillis = now))
            return null
        }
        return upsertTodo(TodoEntity(sourceMessageId = message.id, title = title,
            priority = analysis?.priority ?: "P1", deadlineText = deadline,
            deadlineAtMillis = due, createdAtMillis = now))
    }

    suspend fun saveCorrection(item: MessageWithAnalysis, priority: PriorityLevel, note: String?) = db.withTransaction {
        val m = item.message
        val now = System.currentTimeMillis()
        insertCorrection(UserCorrectionEntity(messageId = m.id, sourceType = m.sourceType,
            conversationLabel = m.conversationLabel, previousPriority = item.analysis?.priority,
            newPriority = priority.name, note = note?.trim()?.takeIf { it.isNotBlank() }, createdAtMillis = now))
        val reason = "用户纠正优先级"
        val entity = (item.analysis ?: MessageAnalysisEntity(m.id, m.dedupeFingerprint,
            AnalysisStatus.LOCAL_FALLBACK.name, now, isFallback = true)).copy(priority = priority.name, reason = reason)
        if (item.analysis == null) upsertAnalysis(entity) else {
            overrideAnalysisPriority(m.id, priority.name, reason)
            touchMessage(m.id, now)
            onSyncChange()
        }
        log(USER_CORRECTED, reason, null, priority.name)
        if (priority == PriorityLevel.P0 || priority == PriorityLevel.P1) syncTodoAndLog(item, entity)
    }

    suspend fun syncTodoAndLog(item: MessageWithAnalysis, entity: MessageAnalysisEntity) {
        if (syncTodoFromAnalysis(item, entity) != null) recordEvent(TODO_AUTO_CREATED, "已自动创建待办")
    }

    suspend fun clearAll() = db.withTransaction {
        clearTodos()
        clearBriefings()
        clearCorrections()
        messages.deleteAll()
        events.deleteAll()
        clearUsage()
        clearChats()
        resetDefaultKeywords()
        log(CLEARED, "本地记录已清空", null, null)
    }

    suspend fun exportSnapshot() = db.withTransaction {
        ExportSnapshot(messages.getStats(), events.getRecentSnapshot(), messages.getAllSnapshot(),
            allAnalyses(), getTodayUsage(java.time.LocalDate.now().toString()))
    }
}
