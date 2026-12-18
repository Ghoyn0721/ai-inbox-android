package com.aiinbox.core.database

import androidx.room.*
import kotlinx.coroutines.flow.Flow

private const val INCOMPLETE = """a.status IS NULL OR (a.status != 'LOCAL_FILTERED' AND m.captureStatus != 'COMPLETE')
    OR a.status IN ('PENDING','FAILED','LOCAL_FALLBACK','SKIPPED')"""

private const val JOINED = """SELECT m.*, a.* FROM captured_messages AS m
    LEFT JOIN message_analyses AS a ON m.id = a.messageId """

private const val USAGE = """SELECT
    COUNT(CASE WHEN dayKey = :todayKey AND called = 1 THEN 1 END) AS todayCalls,
    COALESCE(SUM(CASE WHEN dayKey = :todayKey THEN promptTokens + completionTokens END),0) AS todayTokens,
    COALESCE(SUM(CASE WHEN dayKey = :todayKey THEN estimatedCostUsd END),0.0) AS todayCostUsd,
    COUNT(CASE WHEN called = 1 THEN 1 END) AS totalCalls,
    COALESCE(SUM(promptTokens + completionTokens),0) AS totalTokens,
    COALESCE(SUM(estimatedCostUsd),0.0) AS totalCostUsd,
    COUNT(CASE WHEN status = 'CACHE_HIT' THEN 1 END) AS cacheHits,
    COUNT(CASE WHEN status = 'LOCAL_FALLBACK' THEN 1 END) AS fallbacks,
    COUNT(CASE WHEN error = 1 THEN 1 END) AS errors FROM ai_usage_logs"""

@Dao
interface AnalysisDao {
    @Query(JOINED + "WHERE m.syncId = :syncId")
    suspend fun findMessageBySyncId(syncId: String): MessageWithAnalysis?

    @Query(JOINED + """WHERE m.updatedAtMillis >= :since AND m.id > :afterId
        AND (:allMessages OR a.priority IN ('P0','P1') OR a.actionRequired = 1)
        ORDER BY m.id LIMIT :limit""")
    suspend fun modifiedMessages(since: Long, allMessages: Boolean, afterId: Long, limit: Int): List<MessageWithAnalysis>

    @Query("UPDATE captured_messages SET syncId = :syncId WHERE id = :id AND syncId IS NULL")
    suspend fun assignMessageSyncId(id: Long, syncId: String)

    @Query("UPDATE captured_messages SET updatedAtMillis = MAX(updatedAtMillis + 1, :now) WHERE id = :id")
    suspend fun touchMessage(id: Long, now: Long)

    @Update
    suspend fun updateSyncedMessage(message: CapturedMessageEntity)

    @Query("DELETE FROM message_analyses WHERE messageId = :messageId")
    suspend fun deleteAnalysis(messageId: Long)

    @Query("""SELECT * FROM captured_messages
        WHERE sourceType = :sourceType AND conversationLabel = :conversationLabel AND id < :beforeMessageId
        AND receivedAtMillis BETWEEN :sinceMillis AND
            (SELECT receivedAtMillis FROM captured_messages WHERE id = :beforeMessageId)
        AND contentKind = 'TEXT' AND body IS NOT NULL AND trim(body) != ''
        ORDER BY receivedAtMillis DESC, id DESC LIMIT :limit""")
    suspend fun findRecentConversationMessages(sourceType: String, conversationLabel: String,
        beforeMessageId: Long, sinceMillis: Long, limit: Int = 3): List<CapturedMessageEntity>

    @Query("""SELECT m.id FROM captured_messages m LEFT JOIN message_analyses a ON m.id = a.messageId
        WHERE m.packageName != 'sync.hub' AND m.receivedAtMillis >= :sinceMillis AND (a.status IS NULL OR a.status IN ('PENDING','FAILED')
        OR (a.status = 'LOCAL_FALLBACK' AND a.errorMessage IN ('NETWORK_ERROR','TIMEOUT','SERVER_ERROR','RATE_LIMITED')))
        ORDER BY m.receivedAtMillis DESC, m.id DESC LIMIT :limit""")
    suspend fun findRecoverableMessageIds(sinceMillis: Long, limit: Int = 20): List<Long>

    @Query("""SELECT COUNT(*) AS todayTotal,
        COUNT(CASE WHEN a.priority = 'P0' THEN 1 END) AS todayP0,
        COUNT(CASE WHEN a.priority = 'P1' THEN 1 END) AS todayP1,
        COUNT(CASE WHEN a.priority = 'P2' THEN 1 END) AS todayP2,
        COUNT(CASE WHEN a.priority = 'P3' THEN 1 END) AS todayP3,
        COUNT(CASE WHEN a.priority IS NULL THEN 1 END) AS todayOther,
        COUNT(CASE WHEN a.status = 'SKIPPED' THEN 1 END) AS todaySkipped,
        COUNT(CASE WHEN m.sourceType = 'WECHAT' THEN 1 END) AS todayWeChat,
        COUNT(CASE WHEN m.sourceType = 'WECOM' THEN 1 END) AS todayWeCom,
        COUNT(CASE WHEN m.sourceType = 'QQ' THEN 1 END) AS todayQq,
        COUNT(CASE WHEN m.sourceType = 'QQ_MAIL' THEN 1 END) AS todayQqMail,
        COUNT(CASE WHEN m.sourceType = 'GMAIL' THEN 1 END) AS todayGmail,
        COUNT(CASE WHEN m.sourceType = 'DINGTALK' THEN 1 END) AS todayDingTalk,
        COUNT(CASE WHEN m.sourceType = 'DISCORD' THEN 1 END) AS todayDiscord,
        COUNT(CASE WHEN m.sourceType = 'GITHUB' THEN 1 END) AS todayGitHub,
        MAX(m.receivedAtMillis) AS lastReceivedAtMillis
        FROM captured_messages AS m LEFT JOIN message_analyses AS a ON m.id = a.messageId
        WHERE m.receivedAtMillis >= :todayStartMillis""")
    fun observeTodayDashboard(todayStartMillis: Long): Flow<TodayDashboardStats>

    @Query("""SELECT COUNT(*) AS allCount,
        COUNT(CASE WHEN a.priority = 'P0' THEN 1 END) AS p0Count,
        COUNT(CASE WHEN a.priority = 'P1' THEN 1 END) AS p1Count,
        COUNT(CASE WHEN a.priority = 'P2' THEN 1 END) AS p2Count,
        COUNT(CASE WHEN a.priority = 'P3' THEN 1 END) AS p3Count,
        COUNT(CASE WHEN $INCOMPLETE THEN 1 END) AS pendingOrIncompleteCount
        FROM captured_messages AS m LEFT JOIN message_analyses AS a ON m.id = a.messageId
        WHERE (:sourceType IS NULL OR m.sourceType = :sourceType)""")
    fun observePriorityCounts(sourceType: String?): Flow<PriorityCounts>

    @Query(JOINED + """WHERE (:sourceType IS NULL OR m.sourceType = :sourceType)
        AND (:priority IS NULL OR a.priority = :priority)
        AND (:onlyPendingOrIncomplete = 0 OR $INCOMPLETE)
        AND (:query IS NULL OR instr(lower(coalesce(m.conversationLabel,'') || ' ' ||
            coalesce(m.sender,'') || ' ' || coalesce(m.body,'') || ' ' || coalesce(a.summary,'')), lower(:query)) > 0)
        ORDER BY m.receivedAtMillis DESC, m.id DESC""")
    fun observeMessagesWithAnalysis(sourceType: String?, priority: String?, onlyPendingOrIncomplete: Boolean,
        query: String?): Flow<List<MessageWithAnalysis>>

    @Query(JOINED + "WHERE m.id = :messageId")
    suspend fun findMessageWithAnalysis(messageId: Long): MessageWithAnalysis?

    @Query(JOINED + "WHERE m.id = :messageId")
    fun observeMessage(messageId: Long): Flow<MessageWithAnalysis?>

    @Query("""SELECT * FROM message_analyses WHERE contentFingerprint = :fingerprint
        AND createdAtMillis >= :sinceMillis AND status = 'ANALYZED' AND priority IS NOT NULL
        ORDER BY createdAtMillis DESC LIMIT 1""")
    suspend fun findCachedAnalysis(fingerprint: String, sinceMillis: Long): MessageAnalysisEntity?

    @Upsert
    suspend fun upsertAnalysis(entity: MessageAnalysisEntity)

    @Query("UPDATE message_analyses SET alertNotifiedAtMillis = :notifiedAtMillis WHERE messageId = :messageId")
    suspend fun markAlertNotified(messageId: Long, notifiedAtMillis: Long)

    @Query("""SELECT EXISTS(SELECT 1 FROM message_analyses WHERE contentFingerprint = :fingerprint
        AND alertNotifiedAtMillis >= :sinceMillis)""")
    suspend fun hasRecentAlertForFingerprint(fingerprint: String, sinceMillis: Long): Boolean

    @Query("SELECT * FROM message_analyses")
    suspend fun allAnalyses(): List<MessageAnalysisEntity>

    @Query("DELETE FROM captured_messages WHERE id = :messageId")
    suspend fun deleteMessage(messageId: Long)

    @Query("DELETE FROM captured_messages WHERE receivedAtMillis < :cutoffMillis")
    suspend fun deleteMessagesOlderThan(cutoffMillis: Long): Int

    @Query("""SELECT sourceType, conversationLabel,
        CASE WHEN SUM(CASE WHEN chatType = 'GROUP' THEN 1 ELSE 0 END) > 0 THEN 'GROUP'
             WHEN SUM(CASE WHEN chatType = 'DIRECT' THEN 1 ELSE 0 END) > 0 THEN 'DIRECT'
             ELSE 'UNKNOWN' END AS chatType
        FROM captured_messages
        WHERE conversationLabel IS NOT NULL AND trim(conversationLabel) != ''
        GROUP BY sourceType, conversationLabel ORDER BY MAX(receivedAtMillis) DESC LIMIT :limit""")
    fun observeRecentConversations(limit: Int = 30): Flow<List<ConversationCandidate>>

    @Query("SELECT * FROM chat_rules ORDER BY id DESC")
    fun observeChatRules(): Flow<List<ChatRuleEntity>>

    @Query("SELECT * FROM chat_rules")
    suspend fun chatRules(): List<ChatRuleEntity>

    @Upsert
    suspend fun upsertChatRule(rule: ChatRuleEntity)

    @Query("DELETE FROM chat_rules WHERE id = :id")
    suspend fun deleteChatRule(id: Long)

    @Query("SELECT * FROM keyword_rules ORDER BY id")
    fun observeKeywordRules(): Flow<List<KeywordRuleEntity>>

    @Query("SELECT * FROM keyword_rules")
    suspend fun keywordRules(): List<KeywordRuleEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertKeywords(rules: List<KeywordRuleEntity>)

    @Upsert
    suspend fun upsertKeywordRule(rule: KeywordRuleEntity)

    @Query("DELETE FROM keyword_rules WHERE id = :id")
    suspend fun deleteKeywordRule(id: Long)

    @Query("DELETE FROM keyword_rules")
    suspend fun clearKeywords()

    @Query("DELETE FROM chat_rules")
    suspend fun clearChats()

    @Query("DELETE FROM ai_usage_logs")
    suspend fun clearUsage()

    @Insert
    suspend fun insertUsageLog(entity: AiUsageLogEntity)

    @Query(USAGE)
    fun observeUsageStats(todayKey: String): Flow<AiUsageStats>

    @Query(USAGE)
    suspend fun getTodayUsage(todayKey: String): AiUsageStats
}
