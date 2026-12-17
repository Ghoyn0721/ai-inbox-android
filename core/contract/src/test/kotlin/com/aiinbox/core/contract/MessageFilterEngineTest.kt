package com.aiinbox.core.contract

import org.junit.Assert.*
import org.junit.Test

class MessageFilterEngineTest {
    private val engine = MessageFilterEngine
    private val message = NormalizedMessage(SourceType.WECHAT, "com.tencent.mm", "n", 1, null, null,
        ChatType.GROUP, " Class ", "Group", "Lee", "明天提交实验报告 ddl", null, null, 1L, null, null,
        CaptureStatus.COMPLETE, ContentKind.TEXT, null, "{}")

    @Test fun defaultsAllowUsableContentButAiStartsOff() {
        assertEquals(AiOutboundPolicy.ALL_EXCEPT_BLACKLIST, FilterContext().policy)
        assertFalse(AiConfig().enabled)
        val decision = engine.evaluate(message, FilterContext())
        assertTrue(decision.sendToAi)
        assertFalse(decision.isUrgentFastTrack)
        assertEquals(20, DefaultCampusKeywords.words.distinct().size)
    }

    @Test fun blacklistTakesPrecedenceOverEveryGate() {
        val rules = listOf(ChatRule("class", RuleAction.WHITELIST), ChatRule(" LEE ", RuleAction.BLACKLIST))
        AiOutboundPolicy.entries.forEach {
            val context = FilterContext(it, rules, listOf(KeywordRule("ddl")))
            for (m in listOf(message, message.copy(body = null))) {
                assertEquals(FilterDecision(false, "命中黑名单"), engine.evaluate(m, context))
            }
        }
    }

    @Test fun exactTargetAndSource() {
        val context = FilterContext(AiOutboundPolicy.WHITELIST_ONLY)
        fun decide(rule: ChatRule) = engine.evaluate(message, context.copy(chatRules = listOf(rule)))
        for ((target, value) in RuleMatchTarget.entries.zip(listOf("CLASS", " lee ", "group", "LeE"))) {
            val rule = ChatRule(value, RuleAction.WHITELIST, target, SourceType.WECHAT)
            assertTrue(decide(rule).isUrgentFastTrack)
            assertTrue(decide(rule).matchedWhitelist)
            assertFalse(decide(rule.copy(sourceType = SourceType.WECOM)).sendToAi)
            assertFalse(decide(rule.copy(enabled = false)).sendToAi)
            assertFalse(decide(rule.copy(value = value.trim().dropLast(1))).sendToAi)
        }
        assertEquals("未命中白名单（仅白名单模式）",
            decide(ChatRule("Group", RuleAction.WHITELIST, RuleMatchTarget.SENDER)).skipReason)
    }

    @Test fun unavailableBeforeWhitelistGate() {
        val cases = listOf(ContentKind.EMPTY, ContentKind.HIDDEN_OR_REDACTED, ContentKind.MEDIA_PLACEHOLDER)
            .map { message.copy(contentKind = it) } + listOf(message.copy(body = null), message.copy(body = "  "))
        for (item in cases) assertEquals(FilterDecision(false, "正文不可用或仅媒体占位"),
            engine.evaluate(item, FilterContext(AiOutboundPolicy.WHITELIST_ONLY)))
    }

    @Test fun keywordAndDirectFastTrack() {
        val rules = listOf(KeywordRule(" DDL "), KeywordRule("报告", false), KeywordRule(""), KeywordRule("ddl"))
        val result = engine.evaluate(message, FilterContext(keywordRules = rules))
        assertEquals(listOf("DDL"), result.matchedKeywords)
        assertTrue(result.isUrgentFastTrack)
        assertTrue(engine.evaluate(message.copy(chatType = ChatType.DIRECT), FilterContext()).isUrgentFastTrack)
    }

    @Test fun conservativeFallback() {
        fun fallback(m: NormalizedMessage, words: List<String> = emptyList()) =
            engine.localFallbackAnalysis(m, words, "离线").also {
                assertTrue(it.isFallback)
                assertNull(it.deadline)
                assertTrue(it.reason.startsWith("离线"))
            }.priority
        assertEquals(PriorityLevel.P1, fallback(message, listOf("DDL")))
        assertEquals(PriorityLevel.P1, fallback(message.copy(chatType = ChatType.DIRECT)))
        assertEquals(PriorityLevel.P2, fallback(message))
        assertEquals(PriorityLevel.P3, fallback(message.copy(body = "嗯")))
    }
}
