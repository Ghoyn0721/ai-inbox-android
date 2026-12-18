package com.aiinbox.assistant

import android.content.Context
import com.aiinbox.assistant.work.WorkflowScheduler
import com.aiinbox.core.contract.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AlertSoundSettings(
    val p0Uri: String? = null,
    val p0Title: String = "系统默认提示音",
    val p0ChannelVersion: Int = 2,
    val p1Uri: String? = null,
    val p1Title: String = "系统默认提示音",
    val p1ChannelVersion: Int = 1
) {
    fun uri(level: PriorityLevel) = if (level == PriorityLevel.P0) p0Uri else p1Uri
    fun version(level: PriorityLevel) = if (level == PriorityLevel.P0) p0ChannelVersion else p1ChannelVersion
}

data class DailyBriefingSettings(
    val enabled: Boolean = true,
    val hour: Int = 20,
    val minute: Int = 30,
    val notifyOnGenerate: Boolean = true
)

class AiPreferences(context: Context) {
    private val app = context.applicationContext
    private val prefs = context.getSharedPreferences("ai_settings", Context.MODE_PRIVATE)
    private val onboardingState = MutableStateFlow(prefs.getBoolean("onboardingCompleted", false))
    val onboardingCompleted = onboardingState.asStateFlow()

    fun setOnboardingCompleted(value: Boolean) {
        prefs.edit().putBoolean("onboardingCompleted", value).apply()
        onboardingState.value = value
    }

    private val defaults = AiConfig()
    private fun number(key: String, default: Double) = prefs.getString(key, null)?.toDoubleOrNull() ?: default
    private val configState = MutableStateFlow(AiConfig(
        enabled = prefs.getBoolean("enabled", false),
        presetId = prefs.getString("preset", null) ?: defaults.presetId,
        baseUrl = prefs.getString("url", null) ?: defaults.baseUrl,
        model = prefs.getString("model", null) ?: defaults.model,
        timeoutSeconds = prefs.getInt("timeout", defaults.timeoutSeconds),
        dailyCallLimit = prefs.getInt("limit", defaults.dailyCallLimit),
        dailyBudgetUsd = number("budget", defaults.dailyBudgetUsd),
        inputPricePerMillionUsd = number("input", defaults.inputPricePerMillionUsd),
        outputPricePerMillionUsd = number("output", defaults.outputPricePerMillionUsd),
        fallbackToLocalOnLimitOrError = prefs.getBoolean("fallback", true),
        notifyOnP0 = prefs.getBoolean("notify", true),
        notifyOnP1 = prefs.getBoolean("notifyP1", true),
        alertVibrate = prefs.getBoolean("alertVibrate", true),
        batchAnalysisEnabled = prefs.getBoolean("batch", true),
        batchWindowSeconds = prefs.getInt("batchWindow", defaults.batchWindowSeconds),
        escalationModel = prefs.getString("escalation", "").orEmpty(),
        escalationConfidenceThreshold = number("threshold", defaults.escalationConfidenceThreshold)
    ))
    private val policyState = MutableStateFlow(AiOutboundPolicy.valueOf(
        prefs.getString("policy", null) ?: AiOutboundPolicy.ALL_EXCEPT_BLACKLIST.name))
    private fun muteWords(text: String) = text.lineSequence().map(String::trim)
        .filter(String::isNotEmpty).distinctBy { it.lowercase() }.toList()

    private val groupNoiseState = MutableStateFlow(GroupNoisePolicy(
        protectDirectChats = prefs.getBoolean("protectDirectChats", true),
        enabled = prefs.getBoolean("groupNoiseEnabled", true),
        filterShortAckAndChatter = prefs.getBoolean("filterShortAck", true),
        filterPromoAndBargain = prefs.getBoolean("filterPromo", true),
        filterRedPacketAndCheckin = prefs.getBoolean("filterRedPacket", true),
        filterSystemAndJoinLeave = prefs.getBoolean("filterSystem", true),
        exemptImportantKeywordsAndMentionAll = prefs.getBoolean("exemptKeywords", true),
        customMuteKeywords = muteWords(prefs.getString("customGroupMuteKeywords", null).orEmpty())
    ))
    val groupNoise = groupNoiseState.asStateFlow()

    fun saveGroupNoise(value: GroupNoisePolicy) {
        val words = muteWords(value.customMuteKeywords.joinToString("\n"))
        prefs.edit().putBoolean("protectDirectChats", value.protectDirectChats)
            .putBoolean("groupNoiseEnabled", value.enabled)
            .putBoolean("filterShortAck", value.filterShortAckAndChatter)
            .putBoolean("filterPromo", value.filterPromoAndBargain)
            .putBoolean("filterRedPacket", value.filterRedPacketAndCheckin)
            .putBoolean("filterSystem", value.filterSystemAndJoinLeave)
            .putBoolean("exemptKeywords", value.exemptImportantKeywordsAndMentionAll)
            .putString("customGroupMuteKeywords", words.joinToString("\n")).apply()
        groupNoiseState.value = value.copy(customMuteKeywords = words)
    }

    private val retentionState = MutableStateFlow(prefs.getInt("days", 30))
    val config = configState.asStateFlow()
    val policy = policyState.asStateFlow()
    val retentionDays = retentionState.asStateFlow()

    private val dndState = MutableStateFlow(DndSchedule(
        prefs.getBoolean("dnd", false), prefs.getInt("startMinute", 1380),
        prefs.getInt("endMinute", 450), prefs.getBoolean("allowP0", true)))
    private val briefingState = MutableStateFlow(DailyBriefingSettings(
        prefs.getBoolean("briefing", true), prefs.getInt("briefingHour", 20),
        prefs.getInt("briefingMinute", 30), prefs.getBoolean("notifyBriefing", true)))
    private val reminderState = MutableStateFlow(TodoReminderPolicy(
        prefs.getBoolean("reminders", true), prefs.getInt("lead", 120),
        prefs.getInt("cooldown", 60), prefs.getInt("maxReminders", 3)))
    val dnd = dndState.asStateFlow()
    val dailyBriefing = briefingState.asStateFlow()
    val todoReminder = reminderState.asStateFlow()

    fun saveDnd(value: DndSchedule) {
        require(value.startMinute in 0..1439 && value.endMinute in 0..1439)
        prefs.edit().putBoolean("dnd", value.enabled).putInt("startMinute", value.startMinute)
            .putInt("endMinute", value.endMinute).putBoolean("allowP0", value.allowP0Breakthrough).apply()
        dndState.value = value
    }

    fun saveDailyBriefing(value: DailyBriefingSettings) {
        require(value.hour in 0..23 && value.minute in 0..59)
        prefs.edit().putBoolean("briefing", value.enabled).putInt("briefingHour", value.hour)
            .putInt("briefingMinute", value.minute).putBoolean("notifyBriefing", value.notifyOnGenerate).apply()
        briefingState.value = value
        WorkflowScheduler.scheduleBriefing(app, value)
    }

    fun saveTodoReminder(value: TodoReminderPolicy) {
        require(value.leadMinutes >= 0 && value.repeatCooldownMinutes >= 0 && value.maxRemindCount >= 0)
        prefs.edit().putBoolean("reminders", value.enabled).putInt("lead", value.leadMinutes)
            .putInt("cooldown", value.repeatCooldownMinutes).putInt("maxReminders", value.maxRemindCount).apply()
        reminderState.value = value
        WorkflowScheduler.scheduleTodoReminders(app, value)
    }

    private val themeState = MutableStateFlow(UiThemePreset.fromName(prefs.getString("uiThemePreset", null)))
    private val darkState = MutableStateFlow(UiDarkMode.fromName(prefs.getString("uiDarkMode", null)))
    val themePreset = themeState.asStateFlow()
    val darkMode = darkState.asStateFlow()

    fun setThemePreset(value: UiThemePreset) {
        prefs.edit().putString("uiThemePreset", value.name).apply()
        themeState.value = value
    }

    fun setDarkMode(value: UiDarkMode) {
        prefs.edit().putString("uiDarkMode", value.name).apply()
        darkState.value = value
    }

    private val soundState = MutableStateFlow(AlertSoundSettings(
        prefs.getString("p0RingtoneUri", null),
        prefs.getString("p0RingtoneTitle", null) ?: "系统默认提示音",
        prefs.getInt("p0RingtoneVersion", 2),
        prefs.getString("p1RingtoneUri", null),
        prefs.getString("p1RingtoneTitle", null) ?: "系统默认提示音",
        prefs.getInt("p1RingtoneVersion", 1)
    ))
    private val profileState = MutableStateFlow(prefs.getString("userStatusProfile", "").orEmpty())
    private val useProfileState = MutableStateFlow(prefs.getBoolean("useProfileInAi", true))
    val alertSounds = soundState.asStateFlow()
    val userStatusProfile = profileState.asStateFlow()
    val useProfileInAi = useProfileState.asStateFlow()

    fun saveUserProfile(text: String, useInAi: Boolean) {
        val profile = text.trim().take(300)
        prefs.edit().putString("userStatusProfile", profile).putBoolean("useProfileInAi", useInAi).apply()
        useProfileState.value = useInAi
        profileState.value = profile
    }

    fun saveSounds(value: AlertSoundSettings, vibrate: Boolean) {
        prefs.edit().putString("p0RingtoneUri", value.p0Uri).putString("p0RingtoneTitle", value.p0Title)
            .putInt("p0RingtoneVersion", value.p0ChannelVersion)
            .putString("p1RingtoneUri", value.p1Uri).putString("p1RingtoneTitle", value.p1Title)
            .putInt("p1RingtoneVersion", value.p1ChannelVersion).putBoolean("alertVibrate", vibrate).apply()
        soundState.value = value
        configState.value = configState.value.copy(alertVibrate = vibrate)
    }

    var keywordsSeeded: Boolean
        get() = prefs.getBoolean("seeded", false)
        set(value) { prefs.edit().putBoolean("seeded", value).apply() }
    var lastRetentionCleanupMillis: Long
        get() = prefs.getLong("cleanup", 0)
        set(value) { prefs.edit().putLong("cleanup", value).apply() }

    fun setPolicy(value: AiOutboundPolicy) {
        prefs.edit().putString("policy", value.name).apply()
        policyState.value = value
    }

    fun setRetention(days: Int) {
        require(days in listOf(7, 30, 90, 0))
        prefs.edit().putInt("days", days).apply()
        retentionState.value = days
    }

    fun save(value: AiConfig) {
        with(value) {
            prefs.edit().putBoolean("enabled", enabled).putString("preset", presetId)
                .putString("url", baseUrl).putString("model", model).putInt("timeout", timeoutSeconds)
                .putInt("limit", dailyCallLimit).putString("budget", dailyBudgetUsd.toString())
                .putString("input", inputPricePerMillionUsd.toString())
                .putString("output", outputPricePerMillionUsd.toString())
                .putBoolean("batch", batchAnalysisEnabled).putInt("batchWindow", batchWindowSeconds)
                .putString("escalation", escalationModel.trim())
                .putString("threshold", escalationConfidenceThreshold.toString())
                .putBoolean("fallback", fallbackToLocalOnLimitOrError).putBoolean("notify", notifyOnP0)
                .putBoolean("notifyP1", notifyOnP1).putBoolean("alertVibrate", alertVibrate).apply()
        }
        configState.value = value.copy(escalationModel = value.escalationModel.trim())
    }

    fun reset() {
        prefs.edit().clear().apply()
        onboardingState.value = false
        themeState.value = UiThemePreset.SLATE
        darkState.value = UiDarkMode.SYSTEM
        profileState.value = ""
        useProfileState.value = true
        soundState.value = AlertSoundSettings()
        configState.value = defaults
        dndState.value = DndSchedule()
        briefingState.value = DailyBriefingSettings()
        reminderState.value = TodoReminderPolicy()
        WorkflowScheduler.scheduleBriefing(app, dailyBriefing.value)
        WorkflowScheduler.scheduleTodoReminders(app, todoReminder.value)
        retentionState.value = 30
        groupNoiseState.value = GroupNoisePolicy()
        policyState.value = AiOutboundPolicy.ALL_EXCEPT_BLACKLIST
    }
}
