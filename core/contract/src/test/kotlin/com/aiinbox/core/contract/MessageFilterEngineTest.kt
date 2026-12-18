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

    private val blacklist = ChatRule("Class", RuleAction.BLACKLIST)
    private val keywordsOnly = ChatRule("group", RuleAction.KEYWORDS_ONLY, RuleMatchTarget.GROUP)
    private val muted = GroupNoisePolicy(customMuteKeywords = listOf("  ", " 开黑 ", " SpAm "))

    private fun group(text: String, noise: GroupNoisePolicy = GroupNoisePolicy()) =
        engine.evaluate(message.copy(body = text), FilterContext(groupNoise = noise))

    @Test fun collaborationImOnlyBypassesWhitelistForProtectedDirectChats() {
        val context = FilterContext(AiOutboundPolicy.WHITELIST_ONLY)
        for (source in listOf(SourceType.DINGTALK, SourceType.DISCORD, SourceType.GITHUB)) {
            val direct = message.copy(sourceType = source, chatType = ChatType.DIRECT)
            assertEquals(source != SourceType.GITHUB, engine.evaluate(direct, context).sendToAi)
            assertFalse(engine.evaluate(message.copy(sourceType = source), context).sendToAi)
        }
    }

    @Test fun directImProtectionOverridesRulesButStillRequiresUsableText() {
        val context = FilterContext(AiOutboundPolicy.WHITELIST_ONLY, listOf(blacklist, keywordsOnly), groupNoise = muted)
        for (source in listOf(SourceType.WECHAT, SourceType.WECOM, SourceType.QQ)) {
            val direct = message.copy(chatType = ChatType.DIRECT, sourceType = source, body = "收到")
            assertTrue(engine.isDirectImChat(direct))
            for (text in listOf("收到", "开黑", "拼多多砍一刀")) {
                assertEquals(FilterDecision(true, isUrgentFastTrack = true), engine.evaluate(direct.copy(body = text), context))
            }
            assertFalse(engine.evaluate(direct.copy(contentKind = ContentKind.MEDIA_PLACEHOLDER), context).sendToAi)
            val off = context.copy(groupNoise = muted.copy(protectDirectChats = false))
            assertEquals(FilterDecision(false, "命中黑名单"), engine.evaluate(direct, off))
            assertFalse(engine.evaluate(direct, off.copy(chatRules = emptyList())).sendToAi)
            assertTrue(engine.evaluate(direct, FilterContext(chatRules = listOf(keywordsOnly), groupNoise = off.groupNoise)).sendToAi)
        }
    }

    @Test fun mailAndUnknownConversationsAreNotProtectedIm() {
        for (source in listOf(SourceType.QQ_MAIL, SourceType.GMAIL, SourceType.WECHAT)) {
            val type = if (source == SourceType.WECHAT) ChatType.UNKNOWN else ChatType.DIRECT
            val item = message.copy(sourceType = source, chatType = type, body = "开黑")
            assertFalse(engine.isDirectImChat(item))
            val context = FilterContext(AiOutboundPolicy.WHITELIST_ONLY, groupNoise = muted)
            assertFalse(engine.evaluate(item, context).sendToAi)
            assertTrue(engine.evaluate(item, context.copy(chatRules = listOf(blacklist.copy(action = RuleAction.WHITELIST)))).sendToAi)
            assertEquals("命中黑名单", engine.evaluate(item, FilterContext(chatRules = listOf(blacklist))).skipReason)
        }
    }

    @Test fun groupKeywordsOnlyIsIndependentOfTheShieldAndRespectsOtherGates() {
        val context = FilterContext(chatRules = listOf(keywordsOnly), keywordRules = listOf(KeywordRule("ddl"),
            KeywordRule("聊天", enabled = false)), groupNoise = muted.copy(enabled = false))
        val ordinary = message.copy(body = "聊天")
        assertEquals(FilterDecision(false, "该群仅看关键词：未命中重要词", filteredAsGroupNoise = true,
            matchedNoiseCategory = "KEYWORDS_ONLY"), engine.evaluate(ordinary, context))
        assertTrue(engine.evaluate(message, context).isUrgentFastTrack)
        for (mention in listOf("@所有人", "@全体成员", "全体成员", "@ALL", "@All!")) {
            assertTrue(engine.evaluate(message.copy(body = "$mention 收到请回复"), context).isUrgentFastTrack)
        }
        assertFalse(engine.hasMentionAll("@alliance"))
        assertFalse(engine.evaluate(message, context.copy(policy = AiOutboundPolicy.WHITELIST_ONLY)).sendToAi)
        assertTrue(engine.evaluate(ordinary, context.copy(chatRules = listOf(keywordsOnly,
            blacklist.copy(action = RuleAction.WHITELIST)))).matchedWhitelist)
        assertEquals("命中黑名单", engine.evaluate(message, context.copy(chatRules = listOf(blacklist, keywordsOnly))).skipReason)
    }

    @Test fun chatterRequiresTheEntireBody() {
        for (text in listOf("收到", " 已收到！👍🏽 ", "好的。", "OK", "Okay!", "+1", "好嘞", "同问", "谢谢",
            "哈哈哈", "呵呵", "嘻嘻", "23333", "WWW", "666", "[微笑]", "[表情] [动画表情]", "[握手][强]",
            "[玫瑰] [点赞] [捂脸] [抱拳] [偷笑] [破涕为笑]", "😂❤️", "👩‍💻", "！？")) {
            val decision = group(text)
            assertTrue(text, decision.filteredAsGroupNoise)
            assertEquals(text, "SHORT_ACK_AND_CHATTER", decision.matchedNoiseCategory)
        }
        for (text in listOf("明天下午两点在教学楼A302开会", "收到，明天交实验报告 ddl", "好，明天见", "[微笑] 会议改期",
            "可以延期吗？", "谢谢，已提交至教务处", "123", "A", "中", "打卡设备坏了，请联系老师", "[会议通知]", "www.example.com")) {
            assertTrue(text, group(text).sendToAi)
        }
    }

    @Test fun builtInDetectorsHaveIndependentSwitchesAndSpecificReasons() {
        val defaults = GroupNoisePolicy()
        fun check(category: GroupNoiseCategory, off: GroupNoisePolicy, vararg examples: String) {
            for (text in examples) {
                assertEquals(text, FilterDecision(false, "群聊注水：${category.label}", filteredAsGroupNoise = true,
                    matchedNoiseCategory = category.name), group(text))
                assertTrue(text, group(text, off).sendToAi)
                assertTrue(text, group(text, defaults.copy(enabled = false)).sendToAi)
            }
        }
        check(GroupNoiseCategory.SHORT_ACK_AND_CHATTER, defaults.copy(filterShortAckAndChatter = false), "收到", "[微笑]")
        check(GroupNoiseCategory.PROMO_AND_BARGAIN, defaults.copy(filterPromoAndBargain = false),
            "拼多多砍一刀", "拼多多助力", "帮忙助力", "领券", "复制淘口令", "出二手教材", "外卖拼单")
        check(GroupNoiseCategory.REDPACKET_AND_CHECKIN, defaults.copy(filterRedPacketAndCheckin = false),
            "[微信红包]", "每日打卡", "打卡成功！", "步数：9999", "今日步数：8000", "#接龙 1. 小张")
        check(GroupNoiseCategory.SYSTEM_AND_JOIN_LEAVE, defaults.copy(filterSystemAndJoinLeave = false),
            "邀请张三加入了群聊", "张三拍了拍我", "撤回了一条消息", "修改了群聊名称", "李四退出了群聊")
    }

    @Test fun customWordsAreTrimmedCaseInsensitiveAndPrecedeCategories() {
        assertEquals(FilterDecision(false, "群聊屏蔽词：SpAm", filteredAsGroupNoise = true, matchedNoiseCategory = "CUSTOM"),
            group("拼单 SPAM", muted))
        assertEquals("CUSTOM", group("今晚开黑", muted).matchedNoiseCategory)
        assertTrue(group("普通消息", muted).sendToAi)
        assertTrue(group("今晚开黑", muted.copy(enabled = false)).sendToAi)
        assertEquals(4, GroupNoisePresets.packs.map { it.id }.distinct().size)
        GroupNoisePresets.packs.forEach { pack ->
            val policy = muted.copy(customMuteKeywords = pack.keywords)
            pack.keywords.forEach { assertEquals("CUSTOM", group(it, policy).matchedNoiseCategory) }
        }
    }

    @Test fun importantKeywordsAndMentionsExemptCustomAndBuiltInNoiseUnlessDisabled() {
        val policy = muted.copy(customMuteKeywords = listOf("收到"))
        val context = FilterContext(keywordRules = listOf(KeywordRule("DDL")), groupNoise = policy)
        for (text in listOf("收到，明天交实验报告 ddl", "@所有人 收到请回复", "@all 拼单", "拼团 ddl")) {
            val item = message.copy(body = text)
            val result = engine.evaluate(item, context)
            assertTrue(text, result.sendToAi && result.isUrgentFastTrack)
            assertTrue(text, engine.evaluate(item, context.copy(groupNoise =
                policy.copy(exemptImportantKeywordsAndMentionAll = false))).filteredAsGroupNoise)
        }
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
