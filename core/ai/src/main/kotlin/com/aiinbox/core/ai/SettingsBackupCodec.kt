package com.aiinbox.core.ai

import com.aiinbox.core.contract.*
import kotlinx.serialization.json.*

object SettingsBackupCodec {
    const val MAX_BYTES = 1_048_576
    private val sourceNames = SourceType.entries.filter { it.packageName != null }.map { it.name }.toSet()
    private val credentials = Regex(
        """(?i)(?:\b(?:sk-|gh[pousr]_|github_pat_|AIza)[a-z\d_-]{10,}|\bbearer\s+\S+|(?:api[_ -]?key|password|token|密码|密钥)\s*[:=：]\s*\S+)"""
    )

    private fun clean(value: String, max: Int = 256): String {
        val text = value.trim().filterNot { it.isISOControl() && it != '\n' && it != '\t' }
        require(!credentials.containsMatchIn(text))
        return text.take(max)
    }

    private fun SettingsBackupData.sanitized(): SettingsBackupData {
        require(schemaVersion == 1)
        return copy(
            groupNoisePolicy = groupNoisePolicy.copy(customMuteKeywords = groupNoisePolicy.customMuteKeywords
                .map { clean(it) }.filter(String::isNotBlank).distinctBy { it.lowercase() }),
            keywords = keywords.map { it.copy(keyword = clean(it.keyword)) }
                .filter { it.keyword.isNotBlank() }.distinctBy { it.keyword },
            chatRules = chatRules.map {
                // Truncating an exact-match blacklist could accidentally permit outbound messages.
                val name = it.value.trim()
                require(name.isNotEmpty() && name == clean(name, 4096))
                it.copy(value = name)
            },
            dndSchedule = dndSchedule.copy(startMinute = dndSchedule.startMinute.coerceIn(0, 1439),
                endMinute = dndSchedule.endMinute.coerceIn(0, 1439)),
            dailyBriefingHour = dailyBriefingHour.coerceIn(0, 23),
            dailyBriefingMinute = dailyBriefingMinute.coerceIn(0, 59),
            todoReminderPolicy = todoReminderPolicy.copy(leadMinutes = todoReminderPolicy.leadMinutes.coerceIn(0, 1440),
                repeatCooldownMinutes = todoReminderPolicy.repeatCooldownMinutes.coerceIn(0, 1440),
                maxRemindCount = todoReminderPolicy.maxRemindCount.coerceIn(1, 5)),
            retentionDays = retentionDays.takeIf { it in setOf(0, 7, 30, 90) } ?: 30,
            userStatusProfile = clean(userStatusProfile, 300),
            themePreset = themePreset.takeIf { it in setOf("SLATE", "INK", "FOREST", "INDIGO", "TERRACOTTA", "PLUM") } ?: "SLATE",
            darkMode = darkMode.takeIf { it in setOf("SYSTEM", "LIGHT", "DARK") } ?: "SYSTEM",
            enabledSources = enabledSources.filterKeys { it in sourceNames }
        )
    }

    fun encode(data: SettingsBackupData): String = with(data.sanitized()) {
        buildJsonObject {
            put("schemaVersion", schemaVersion)
            put("outboundPolicy", outboundPolicy.name)
            putJsonObject("groupNoisePolicy") {
                with(groupNoisePolicy) {
                    put("protectDirectChats", protectDirectChats)
                    put("enabled", enabled)
                    put("filterShortAckAndChatter", filterShortAckAndChatter)
                    put("filterPromoAndBargain", filterPromoAndBargain)
                    put("filterRedPacketAndCheckin", filterRedPacketAndCheckin)
                    put("filterSystemAndJoinLeave", filterSystemAndJoinLeave)
                    put("exemptImportantKeywordsAndMentionAll", exemptImportantKeywordsAndMentionAll)
                    putJsonArray("customMuteKeywords") { customMuteKeywords.forEach { add(it) } }
                }
            }
            putJsonArray("keywords") {
                keywords.forEach { addJsonObject { put("keyword", it.keyword); put("enabled", it.enabled) } }
            }
            putJsonArray("chatRules") {
                chatRules.forEach { rule ->
                    addJsonObject {
                        put("value", rule.value)
                        put("action", rule.action.name)
                        put("target", rule.target.name)
                        put("sourceType", rule.sourceType?.name)
                        put("enabled", rule.enabled)
                    }
                }
            }
            putJsonObject("dndSchedule") {
                put("enabled", dndSchedule.enabled)
                put("startMinute", dndSchedule.startMinute)
                put("endMinute", dndSchedule.endMinute)
                put("allowP0Breakthrough", dndSchedule.allowP0Breakthrough)
            }
            put("dailyBriefingEnabled", dailyBriefingEnabled)
            put("dailyBriefingHour", dailyBriefingHour)
            put("dailyBriefingMinute", dailyBriefingMinute)
            put("dailyBriefingNotify", dailyBriefingNotify)
            putJsonObject("todoReminderPolicy") {
                put("enabled", todoReminderPolicy.enabled)
                put("leadMinutes", todoReminderPolicy.leadMinutes)
                put("repeatCooldownMinutes", todoReminderPolicy.repeatCooldownMinutes)
                put("maxRemindCount", todoReminderPolicy.maxRemindCount)
            }
            put("retentionDays", retentionDays)
            put("userStatusProfile", userStatusProfile)
            put("useProfileInAi", useProfileInAi)
            put("themePreset", themePreset)
            put("darkMode", darkMode)
            putJsonObject("enabledSources") { enabledSources.forEach { (source, enabled) -> put(source, enabled) } }
        }.toString().also { require(it.toByteArray().size <= MAX_BYTES) }
    }

    private fun JsonElement.text() = jsonPrimitive.also { require(it.isString) }.content
    private fun JsonObject.string(key: String) = getValue(key).text()
    private fun JsonObject.flag(key: String) = getValue(key).jsonPrimitive.also { require(!it.isString) }.boolean
    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.also { require(!it.isString) }.int

    // Require the complete v1 document before replacing any local data.
    fun decode(json: String): SettingsBackupData {
        require(json.toByteArray().size <= MAX_BYTES)
        return try {
            with(Json.parseToJsonElement(json).jsonObject) {
                require(number("schemaVersion") == 1)
                SettingsBackupData(
                    outboundPolicy = AiOutboundPolicy.valueOf(string("outboundPolicy")),
                    groupNoisePolicy = with(getValue("groupNoisePolicy").jsonObject) {
                        GroupNoisePolicy(flag("protectDirectChats"), flag("enabled"), flag("filterShortAckAndChatter"),
                            flag("filterPromoAndBargain"), flag("filterRedPacketAndCheckin"), flag("filterSystemAndJoinLeave"),
                            flag("exemptImportantKeywordsAndMentionAll"), getValue("customMuteKeywords").jsonArray.map { it.text() })
                    },
                    keywords = getValue("keywords").jsonArray.map {
                        KeywordRule(it.jsonObject.string("keyword"), it.jsonObject.flag("enabled"))
                    },
                    chatRules = getValue("chatRules").jsonArray.map {
                        with(it.jsonObject) {
                            ChatRule(string("value"), RuleAction.valueOf(string("action")),
                                RuleMatchTarget.valueOf(string("target")),
                                getValue("sourceType").takeUnless { source -> source == JsonNull }?.text()?.let(SourceType::valueOf),
                                flag("enabled"))
                        }
                    },
                    dndSchedule = with(getValue("dndSchedule").jsonObject) {
                        DndSchedule(flag("enabled"), number("startMinute"), number("endMinute"), flag("allowP0Breakthrough"))
                    },
                    dailyBriefingEnabled = flag("dailyBriefingEnabled"),
                    dailyBriefingHour = number("dailyBriefingHour"),
                    dailyBriefingMinute = number("dailyBriefingMinute"),
                    dailyBriefingNotify = flag("dailyBriefingNotify"),
                    todoReminderPolicy = with(getValue("todoReminderPolicy").jsonObject) {
                        TodoReminderPolicy(flag("enabled"), number("leadMinutes"), number("repeatCooldownMinutes"),
                            number("maxRemindCount"))
                    },
                    retentionDays = number("retentionDays"),
                    userStatusProfile = string("userStatusProfile"),
                    useProfileInAi = flag("useProfileInAi"),
                    themePreset = string("themePreset"),
                    darkMode = string("darkMode"),
                    enabledSources = with(getValue("enabledSources").jsonObject) { keys.associateWith { flag(it) } }
                ).sanitized()
            }
        } catch (_: Exception) {
            throw IllegalArgumentException("无效的配置或不支持的备份版本")
        }
    }
}
