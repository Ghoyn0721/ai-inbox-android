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
) : AnalysisDao by db.analysis() {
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

    suspend fun resetDefaultKeywords() = db.withTransaction {
        clearKeywords()
        ensureDefaultKeywordsSeeded()
    }

    suspend fun filterContext(policy: AiOutboundPolicy) = db.withTransaction {
        FilterContext(policy, chatRules().map {
            ChatRule(it.value, RuleAction.valueOf(it.action), RuleMatchTarget.valueOf(it.target),
                it.sourceType?.let(SourceType::valueOf), it.enabled)
        }, keywordRules().map { KeywordRule(it.keyword, it.enabled) })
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

    suspend fun clearAll() = db.withTransaction {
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
