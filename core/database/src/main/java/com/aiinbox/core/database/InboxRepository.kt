package com.aiinbox.core.database

import android.content.Context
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
        if (item.analysis == null) upsertAnalysis(entity) else overrideAnalysisPriority(m.id, priority.name, reason)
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
