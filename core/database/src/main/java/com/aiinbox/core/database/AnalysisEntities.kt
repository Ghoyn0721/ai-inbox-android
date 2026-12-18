package com.aiinbox.core.database

import androidx.room.*
import com.aiinbox.core.contract.*

@Entity(tableName = "chat_rules")
data class ChatRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val value: String,
    val action: String,
    val target: String,
    val sourceType: String? = null,
    val enabled: Boolean = true
)

@Entity(tableName = "keyword_rules",
    indices = [
        Index(value = ["keyword"], name = "index_keyword_rules_keyword", unique = true)
    ])
data class KeywordRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val keyword: String,
    val enabled: Boolean = true
)

@Entity(tableName = "message_analyses",
    foreignKeys = [ForeignKey(entity = CapturedMessageEntity::class, parentColumns = ["id"],
        childColumns = ["messageId"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index(value = ["messageId"], name = "index_message_analyses_messageId", unique = true),
        Index(value = ["contentFingerprint"], name = "index_message_analyses_contentFingerprint"),
        Index(value = ["priority"], name = "index_message_analyses_priority"),
        Index(value = ["status"], name = "index_message_analyses_status")
    ])
data class MessageAnalysisEntity(
    @PrimaryKey val messageId: Long,
    val contentFingerprint: String,
    val status: String,
    val createdAtMillis: Long,
    val priority: String? = null,
    val summary: String? = null,
    val reason: String? = null,
    val actionRequired: Boolean = false,
    val suggestedAction: String? = null,
    val deadline: String? = null,
    val originalQuote: String? = null,
    val confidence: Double? = null,
    val modelName: String? = null,
    val promptTokens: Long = 0,
    val completionTokens: Long = 0,
    val estimatedCostUsd: Double = 0.0,
    val isFallback: Boolean = false,
    val fromCache: Boolean = false,
    val errorMessage: String? = null,
    val alertNotifiedAtMillis: Long? = null
)

@Entity(tableName = "ai_usage_logs",
    indices = [
        Index(value = ["createdAtMillis"], name = "index_ai_usage_logs_createdAtMillis"),
        Index(value = ["dayKey"], name = "index_ai_usage_logs_dayKey")
    ])
data class AiUsageLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAtMillis: Long,
    val dayKey: String,
    val status: String,
    val called: Boolean,
    val error: Boolean,
    val promptTokens: Long = 0,
    val completionTokens: Long = 0,
    val estimatedCostUsd: Double = 0.0
)

data class MessageWithAnalysis(
    @Embedded val message: CapturedMessageEntity,
    @Embedded val analysis: MessageAnalysisEntity?
)

data class ConversationCandidate(val sourceType: String, val conversationLabel: String, val chatType: String = "UNKNOWN")

data class AiUsageStats(
    val todayCalls: Long = 0,
    val todayTokens: Long = 0,
    val todayCostUsd: Double = 0.0,
    val totalCalls: Long = 0,
    val totalTokens: Long = 0,
    val totalCostUsd: Double = 0.0,
    val cacheHits: Long = 0,
    val fallbacks: Long = 0,
    val errors: Long = 0
)

fun CapturedMessageEntity.normalized() = NormalizedMessage(
    SourceType.valueOf(sourceType), packageName, notificationKey, notificationId, notificationTag,
    groupKey, ChatType.valueOf(chatType), conversationLabel, groupName, sender, body, rawTitle, rawText,
    receivedAtMillis, sourceMessageTimeMillis, foldedCount, CaptureStatus.valueOf(captureStatus),
    ContentKind.valueOf(contentKind), parseNotes, diagnosticMetaJson
)
