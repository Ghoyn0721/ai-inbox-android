package com.aiinbox.core.contract

/** Portable preferences only. Credentials, provider settings and captured data stay on the device. */
data class SettingsBackupData(
    val schemaVersion: Int = 1,
    val outboundPolicy: AiOutboundPolicy = AiOutboundPolicy.ALL_EXCEPT_BLACKLIST,
    val groupNoisePolicy: GroupNoisePolicy = GroupNoisePolicy(),
    val keywords: List<KeywordRule> = emptyList(),
    val chatRules: List<ChatRule> = emptyList(),
    val dndSchedule: DndSchedule = DndSchedule(),
    val dailyBriefingEnabled: Boolean = true,
    val dailyBriefingHour: Int = 20,
    val dailyBriefingMinute: Int = 30,
    val dailyBriefingNotify: Boolean = true,
    val todoReminderPolicy: TodoReminderPolicy = TodoReminderPolicy(),
    val retentionDays: Int = 30,
    val userStatusProfile: String = "",
    val useProfileInAi: Boolean = true,
    val themePreset: String = "SLATE",
    val darkMode: String = "SYSTEM",
    val enabledSources: Map<String, Boolean> = emptyMap()
)
