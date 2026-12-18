package com.aiinbox.core.contract

enum class SyncScope { IMPORTANT_AND_TODOS, ALL_MESSAGES }

data class SyncDeviceInfo(val id: String, val name: String, val platform: String)
data class SyncUser(val id: String, val username: String)
class SyncAuthResult(val token: String, val user: SyncUser, val device: SyncDeviceInfo, val serverTimeMillis: Long)
data class SyncAccount(val user: SyncUser, val devices: List<SyncDeviceInfo>)
class WebhookTokenInfo(val configured: Boolean, val maskedPreview: String?,
    val webhookToken: String? = null, val ingestUrl: String? = null)

data class SyncMessageDto(
    val syncId: String,
    val sourceType: String,
    val chatType: String,
    val conversationLabel: String? = null,
    val groupName: String? = null,
    val sender: String? = null,
    val body: String? = null,
    val receivedAtMillis: Long,
    val priority: String? = null,
    val analysisStatus: String? = null,
    val summary: String? = null,
    val reason: String? = null,
    val actionRequired: Boolean = false,
    val suggestedAction: String? = null,
    val deadline: String? = null,
    val confidence: Double? = null,
    val externalUrl: String? = null,
    val originPlatform: String = "android",
    val updatedAtMillis: Long,
    val deleted: Boolean = false,
    val serverSeq: Long? = null
)

data class SyncTodoDto(
    val syncId: String,
    val sourceMessageSyncId: String? = null,
    val title: String,
    val priority: String,
    val status: String,
    val deadlineText: String? = null,
    val deadlineAtMillis: Long? = null,
    val snoozedUntilMillis: Long? = null,
    val isManual: Boolean = false,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val deleted: Boolean = false,
    val serverSeq: Long? = null
)

data class SyncBriefingDto(
    val briefingDate: String,
    val headline: String,
    val contentJson: String,
    val plainText: String,
    val fromAi: Boolean,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val serverSeq: Long? = null
)

data class SyncRulesBundleDto(val updatedAtMillis: Long, val settingsJson: String, val serverSeq: Long? = null)

data class SyncPushPayload(
    val deviceId: String,
    val messages: List<SyncMessageDto> = emptyList(),
    val todos: List<SyncTodoDto> = emptyList(),
    val briefings: List<SyncBriefingDto> = emptyList(),
    val rulesBundle: SyncRulesBundleDto? = null
)

data class SyncPushResult(val accepted: Map<String, Int>, val serverSeq: Long, val serverTimeMillis: Long)
data class SyncPullResult(
    val serverSeq: Long,
    val hasMore: Boolean,
    val serverTimeMillis: Long,
    val messages: List<SyncMessageDto>,
    val todos: List<SyncTodoDto>,
    val briefings: List<SyncBriefingDto>,
    val rulesBundle: SyncRulesBundleDto? = null
)
