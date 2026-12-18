package com.aiinbox.core.ai

import com.aiinbox.core.contract.*
import org.junit.Assert.*
import org.junit.Test

class SettingsBackupCodecTest {
    private val codec = SettingsBackupCodec
    private val data = SettingsBackupData(outboundPolicy = AiOutboundPolicy.WHITELIST_ONLY,
        groupNoisePolicy = GroupNoisePolicy(false, false, false, true, false, true, false, listOf("拼单")),
        keywords = listOf(KeywordRule("报名", false)), chatRules = listOf(
            ChatRule("实验室", RuleAction.KEYWORDS_ONLY, RuleMatchTarget.GROUP, SourceType.DISCORD, false),
            ChatRule("营销", RuleAction.BLACKLIST)),
        dndSchedule = DndSchedule(true, 1110, 370, false), dailyBriefingEnabled = false,
        dailyBriefingHour = 9, dailyBriefingMinute = 45, dailyBriefingNotify = false,
        todoReminderPolicy = TodoReminderPolicy(false, 30, 120, 5), retentionDays = 90,
        userStatusProfile = "研究生", useProfileInAi = false, themePreset = "PLUM", darkMode = "DARK",
        enabledSources = mapOf("GITHUB" to true, "DINGTALK" to false))

    @Test fun portableRulesRoundTripWithoutProviderOrMessageFields() {
        val json = codec.encode(data)
        assertEquals(data, codec.decode(json))
        for (key in listOf("apiKey", "password", "token", "body", "messages", "baseUrl")) {
            assertFalse(json.contains(key, ignoreCase = true))
        }
        val extra = json.dropLast(1) + ""","apiKey":"ignored","body":"private"}"""
        assertEquals(json, codec.encode(codec.decode(extra)))
        assertThrows(IllegalArgumentException::class.java) { codec.encode(data.copy(userStatusProfile = "token=secret")) }
    }

    @Test fun malformedOrUnsupportedBackupsAreRejected() {
        val json = codec.encode(data)
        for (input in listOf("{", "{}", """{"schemaVersion":1}""", json.replace("WHITELIST_ONLY", "UNKNOWN"),
            json.replace("\"schemaVersion\":1", "\"schemaVersion\":2"), json.replace("BLACKLIST", "INVALID"))) {
            assertThrows(IllegalArgumentException::class.java) { codec.decode(input) }
        }
    }

    @Test fun validatesAndBoundsImportedSettings() {
        val json = codec.encode(data).replace("\"dailyBriefingHour\":9", "\"dailyBriefingHour\":77")
            .replace("\"startMinute\":1110", "\"startMinute\":-1").replace("\"maxRemindCount\":5", "\"maxRemindCount\":999")
            .replace("研究生", " 文 ".repeat(200)).replace("GITHUB", "UNKNOWN").replace("PLUM", "unknown")
        val restored = codec.decode(json)
        assertEquals(23, restored.dailyBriefingHour)
        assertEquals(0, restored.dndSchedule.startMinute)
        assertEquals(5, restored.todoReminderPolicy.maxRemindCount)
        assertEquals(300, restored.userStatusProfile.length)
        assertEquals(mapOf("DINGTALK" to false), restored.enabledSources)
        assertEquals("SLATE", restored.themePreset)
    }
}
