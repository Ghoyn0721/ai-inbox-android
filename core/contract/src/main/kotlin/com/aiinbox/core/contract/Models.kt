package com.aiinbox.core.contract

enum class SourceType(val packageName: String?) {
    WECHAT("com.tencent.mm"), WECOM("com.tencent.wework"),
    SELF_TEST("com.aiinbox.assistant"), QQ("com.tencent.mobileqq"),
    QQ_MAIL("com.tencent.androidqqmail"), GMAIL("com.google.android.gm"),
    DINGTALK("com.alibaba.android.rimet"), DISCORD("com.discord"), GITHUB("com.github.android"),
    FEISHU(null), SLACK(null), OUTLOOK(null), CUSTOM(null),
    EMAIL(null), CALENDAR(null), UNKNOWN(null);

    companion object {
        fun fromPackageName(name: String?, selfTestPackage: String? = SELF_TEST.packageName) = when {
            name.isNullOrBlank() -> UNKNOWN
            name == WECHAT.packageName -> WECHAT
            name == WECOM.packageName -> WECOM
            name == selfTestPackage -> SELF_TEST
            name == QQ.packageName || name == "com.tencent.tim" || name == "com.tencent.minihd.qq" -> QQ
            name == QQ_MAIL.packageName -> QQ_MAIL
            name == GMAIL.packageName -> GMAIL
            name == DINGTALK.packageName -> DINGTALK
            name == DISCORD.packageName -> DISCORD
            name == GITHUB.packageName -> GITHUB
            else -> UNKNOWN
        }
    }
}

enum class ChatType { DIRECT, GROUP, UNKNOWN }
enum class CaptureStatus { COMPLETE, PARTIAL, BODY_HIDDEN, GROUP_SUMMARY, SENSITIVE_REDACTED, MEDIA_PLACEHOLDER }
enum class ContentKind { TEXT, MEDIA_PLACEHOLDER, HIDDEN_OR_REDACTED, EMPTY, SUMMARY }
enum class ListenerEventType {
    CONNECTED, DISCONNECTED, REBIND_REQUESTED, BOOT_REBIND, DEDUP_SKIPPED,
    FILTERED_OUT, PARSE_WARNING, ACTIVE_SYNC, ERROR, EXPORT, CLEARED,
    AI_ANALYZED, AI_CACHE_HIT, AI_SKIPPED, AI_FALLBACK, AI_ERROR, P0_ALERT_SENT, P1_ALERT_SENT, RETENTION_CLEANUP,
    ALERT_SUPPRESSED_DND, TODO_AUTO_CREATED, TODO_REMINDER_SENT, BRIEFING_GENERATED, USER_CORRECTED,
    AI_BATCH_ANALYZED, AI_ESCALATED, AI_RECOVERY_RETRY, SETTINGS_BACKUP, SETTINGS_RESTORE,
    SYNC_COMPLETED, SYNC_ERROR, ACCOUNT_LOGIN, ACCOUNT_LOGOUT
}

data class MessageSourceDescriptor(
    val id: String,
    val type: SourceType,
    val displayName: String,
    val enabledByDefault: Boolean
)

data class RawMessagingItem(val sender: String?, val text: String?, val timestampMillis: Long?)

data class RawNotificationSnapshot(
    val packageName: String,
    val notificationKey: String,
    val notificationId: Int,
    val tag: String? = null,
    val groupKey: String? = null,
    val postTimeMillis: Long,
    val whenMillis: Long? = null,
    val channelId: String? = null,
    val category: String? = null,
    val flags: Int = 0,
    val isOngoing: Boolean = false,
    val isGroupSummary: Boolean = false,
    val template: String? = null,
    val title: String? = null,
    val titleBig: String? = null,
    val text: String? = null,
    val bigText: String? = null,
    val subText: String? = null,
    val conversationTitle: String? = null,
    val isGroupConversation: Boolean? = null,
    val messages: List<RawMessagingItem> = emptyList(),
    val textLines: List<String> = emptyList(),
    val tickerText: String? = null,
    val diagnosticMetaJson: String = "{}"
)

data class NormalizedMessage(
    val sourceType: SourceType,
    val packageName: String,
    val notificationKey: String,
    val notificationId: Int,
    val notificationTag: String?,
    val groupKey: String?,
    val chatType: ChatType,
    val conversationLabel: String?,
    val groupName: String?,
    val sender: String?,
    val body: String?,
    val rawTitle: String?,
    val rawText: String?,
    val receivedAtMillis: Long,
    val sourceMessageTimeMillis: Long?,
    val foldedCount: Int?,
    val captureStatus: CaptureStatus,
    val contentKind: ContentKind,
    val parseNotes: String?,
    val diagnosticMetaJson: String
)

data class ParseOptions(
    val ignoreOngoing: Boolean = true,
    val ignoreGroupSummary: Boolean = true,
    val selfTestPackage: String? = null
)

sealed interface ParseOutcome {
    data class Parsed(val messages: List<NormalizedMessage>, val warning: String? = null) : ParseOutcome
    data class Ignored(val reason: String) : ParseOutcome
}

interface NotificationParser {
    fun parse(snapshot: RawNotificationSnapshot, options: ParseOptions = ParseOptions()): ParseOutcome
}
