package com.aiinbox.assistant

import android.content.Context
import com.aiinbox.core.contract.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class AiPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("ai_settings", Context.MODE_PRIVATE)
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
        alertVibrate = prefs.getBoolean("alertVibrate", true)
    ))
    private val policyState = MutableStateFlow(AiOutboundPolicy.valueOf(
        prefs.getString("policy", null) ?: AiOutboundPolicy.ALL_EXCEPT_BLACKLIST.name))
    private val retentionState = MutableStateFlow(prefs.getInt("days", 30))
    val config = configState.asStateFlow()
    val policy = policyState.asStateFlow()
    val retentionDays = retentionState.asStateFlow()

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
                .putBoolean("fallback", fallbackToLocalOnLimitOrError).putBoolean("notify", notifyOnP0)
                .putBoolean("notifyP1", notifyOnP1).putBoolean("alertVibrate", alertVibrate).apply()
        }
        configState.value = value
    }

    fun reset() {
        prefs.edit().clear().apply()
        configState.value = defaults
        retentionState.value = 30
        policyState.value = AiOutboundPolicy.ALL_EXCEPT_BLACKLIST
    }
}
