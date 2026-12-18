package com.aiinbox.core.contract

import com.aiinbox.core.contract.CaptureStatus.*
import org.junit.Assert.*
import org.junit.Test

class ParserTest {
    private val parser = WeChatWeComNotificationParser()
    private val base = RawNotificationSnapshot("com.tencent.mm", "key", 7, tag = "tag", groupKey = "g",
        postTimeMillis = 30, whenMillis = 20, title = " 课程群 ", text = "收到", diagnosticMetaJson = """{"flags":1}""")

    private fun parse(s: RawNotificationSnapshot, options: ParseOptions = ParseOptions()) =
        (parser.parse(s, options) as ParseOutcome.Parsed).messages

    private fun one(text: String?, group: Boolean? = null) =
        parse(base.copy(text = text, isGroupConversation = group)).single()

    @Test fun sourcesAreAllowListed() {
        assertEquals(SourceType.UNKNOWN, SourceType.fromPackageName(null))
        assertEquals(SourceType.QQ, SourceType.fromPackageName("com.tencent.mobileqq"))
        assertEquals(SourceType.WECHAT, parse(base).single().sourceType)
        assertEquals(SourceType.WECOM, parse(base.copy(packageName = "com.tencent.wework")).single().sourceType)
        for (pkg in listOf("", "com.tencent.mm.other", "com.tencent.mobileqq.other", "com.aiinbox.assistant", "test.app")) {
            assertEquals(ParseOutcome.Ignored("unsupported_package"), parser.parse(base.copy(packageName = pkg)))
        }
        assertEquals(SourceType.SELF_TEST, parse(base.copy(packageName = "test.app"),
            ParseOptions(selfTestPackage = "test.app")).single().sourceType)
    }

    @Test fun collaborationSourcesUseImRules() {
        for ((pkg, source) in listOf("com.alibaba.android.rimet" to SourceType.DINGTALK, "com.discord" to SourceType.DISCORD)) {
            val snapshot = base.copy(packageName = pkg, isGroupConversation = true, text = "甲：提交报告")
            with(parse(snapshot).single()) {
                assertEquals(source, sourceType)
                assertEquals("甲", sender)
                assertEquals("提交报告", body)
                assertEquals(ChatType.GROUP, chatType)
            }
            assertEquals(ChatType.DIRECT, parse(snapshot.copy(isGroupConversation = false)).single().chatType)
        }
    }

    @Test fun githubPreservesIssueTitleAndMultilineBody() {
        val issue = base.copy(packageName = "com.github.android", title = " repo/app #42 ", text = "PR: review")
        with(parse(issue.copy(bigText = "PR: review requested", isGroupConversation = false)).single()) {
            assertEquals(SourceType.GITHUB, sourceType)
            assertEquals(ChatType.UNKNOWN, chatType)
            assertEquals("repo/app #42", sender)
            assertEquals(sender, conversationLabel)
            assertEquals(COMPLETE, captureStatus)
            assertEquals("PR: review requested", body)
        }
        val expanded = issue.copy(title = "GitHub", titleBig = "repo/app #42")
        assertEquals("repo/app #42", parse(expanded).single().sender)
        val lines = issue.copy(text = null, textLines = listOf("A", "", "B"), isGroupConversation = true)
        assertEquals("A\nB", parse(lines).single().body)
        assertEquals(ChatType.GROUP, parse(lines).single().chatType)
        assertEquals(PARTIAL, parse(issue.copy(title = null)).single().captureStatus)
        assertEquals(BODY_HIDDEN, parse(issue.copy(text = null)).single().captureStatus)
        assertNull(parse(issue.copy(text = "敏感通知内容已隐藏")).single().body)
    }

    @Test fun qqDirectAndTimGroup() {
        val qq = base.copy(packageName = "com.tencent.mobileqq", title = "小林", text = "时间：10:00",
            isGroupConversation = false)
        with(parse(qq).single()) {
            assertEquals(SourceType.QQ, sourceType)
            assertEquals(ChatType.DIRECT, chatType)
            assertEquals("小林", sender)
            assertEquals("时间：10:00", body)
        }
        with(parse(qq.copy(packageName = "com.tencent.tim", conversationTitle = "班级群",
            isGroupConversation = true, messages = listOf(RawMessagingItem("助教", "签到", 123)))).single()) {
            assertEquals(SourceType.QQ, sourceType)
            assertEquals("班级群", groupName)
            assertEquals("助教", sender)
            assertEquals("签到", body)
        }
    }

    @Test fun qqFoldedAndMedia() {
        val qq = base.copy(packageName = "com.tencent.minihd.qq")
        val items = parse(qq.copy(textLines = listOf("[2条] 甲：收到", "[3条] https://example.org")))
        assertEquals(SourceType.QQ, items.first().sourceType)
        assertEquals("甲", items.first().sender)
        assertEquals(2, items.first().foldedCount)
        assertNull(items.last().sender)
        for (notice in listOf("有2个联系人发来3条消息", "QQ收到5条新消息", "QQ收到2条消息")) {
            val item = parse(qq.copy(text = notice)).single()
            assertEquals(BODY_HIDDEN, item.captureStatus)
            assertNull(item.body)
        }
        for (type in listOf("合并转发", "分享", "戳一戳", "图文消息")) {
            val item = parse(qq.copy(text = "乙: [$type]", isGroupConversation = true)).single()
            assertEquals("乙", item.sender)
            assertEquals(MEDIA_PLACEHOLDER, item.captureStatus)
        }
    }

    @Test fun qqMailCombinesSubjectAndSnippet() {
        val mail = base.copy(packageName = "com.tencent.androidqqmail", title = "QQ邮箱", titleBig = " 教务处 ",
            text = "考试安排", bigText = "时间：周五")
        with(parse(mail).single()) {
            assertEquals(SourceType.QQ_MAIL, sourceType)
            assertEquals("教务处", sender)
            assertEquals(ChatType.DIRECT, chatType)
            assertEquals("考试安排\n时间：周五", body)
            assertEquals(COMPLETE, captureStatus)
        }
    }

    @Test fun gmailSingleAndInboxLines() {
        val mail = base.copy(packageName = "com.google.android.gm", title = "学院", text = "通知",
            bigText = "通知\n申请奖学金", textLines = listOf("甲: 主题", " ", "乙: 面试"))
        with(parse(mail).single()) {
            assertEquals(SourceType.GMAIL, sourceType)
            assertEquals("学院", sender)
            assertEquals("通知\n申请奖学金", body)
        }
        val inbox = mail.copy(title = "Gmail", subText = " 收件箱 ", bigText = "", isGroupSummary = true)
        val items = parse(inbox, ParseOptions(ignoreGroupSummary = false))
        assertEquals(listOf("甲: 主题", "乙: 面试"), items.map { it.body })
        items.forEach {
            assertEquals("email_inbox_line", it.parseNotes)
            assertEquals("收件箱", it.conversationLabel)
            assertEquals(ChatType.UNKNOWN, it.chatType)
            assertNull(it.sender)
        }
    }

    @Test fun hiddenEmailIsNeverSentToAi() {
        val mail = base.copy(packageName = "com.tencent.androidqqmail", title = "收到3封新邮件", text = null)
        val hidden = parse(mail).single()
        assertNull(hidden.sender)
        assertEquals(ContentKind.HIDDEN_OR_REDACTED, hidden.contentKind)
        val redacted = parse(mail.copy(title = "敏感通知内容已隐藏", text = "预览")).single()
        assertNull(redacted.body)
        assertEquals(SENSITIVE_REDACTED, redacted.captureStatus)
        for (notice in listOf("你收到了一封新邮件", "收到2封新邮件", "1 new message", "4 NEW MESSAGES")) {
            val item = parse(base.copy(packageName = "com.google.android.gm", title = "新邮件", text = notice)).single()
            assertEquals(BODY_HIDDEN, item.captureStatus)
            assertEquals(ContentKind.HIDDEN_OR_REDACTED, item.contentKind)
            assertNull(item.body)
            assertNull(item.sender)
            assertFalse(MessageFilterEngine.evaluate(item, FilterContext()).sendToAi)
        }
    }

    @Test fun filtersAndSummaryPrecedence() {
        val s = base.copy(isOngoing = true, isGroupSummary = true, text = "[图片]")
        assertEquals(ParseOutcome.Ignored("ongoing_notification"), parser.parse(s))
        assertEquals(ParseOutcome.Ignored("group_summary"), parser.parse(s, ParseOptions(ignoreOngoing = false)))
        val summary = parse(s, ParseOptions(false, false)).single()
        assertEquals(GROUP_SUMMARY, summary.captureStatus)
        assertEquals(ContentKind.SUMMARY, summary.contentKind)
        assertEquals(GROUP_SUMMARY, parse(s.copy(messages = listOf(RawMessagingItem("A", "", null))),
            ParseOptions(false, false)).single().captureStatus)
    }

    @Test fun messagingStylePreservesItemsAndDoesNotFillBlankBodies() {
        val s = base.copy(conversationTitle = "实验室", bigText = "不要回填", textLines = listOf("忽略"),
            messages = listOf(RawMessagingItem("甲", "乙: 好", 11), RawMessagingItem(null, null, 12),
                RawMessagingItem(" ", "", null)), isGroupConversation = true)
        val items = parse(s)
        assertEquals(3, items.size)
        with(items.first()) {
            assertEquals(ChatType.GROUP, chatType)
            assertEquals("实验室", groupName)
            assertEquals("甲", sender)
            assertEquals("乙: 好", body)
            assertEquals(11L, sourceMessageTimeMillis)
            assertEquals(COMPLETE, captureStatus)
        }
        items.drop(1).forEach {
            assertNull(it.body)
            assertNull(it.sender)
            assertEquals(BODY_HIDDEN, it.captureStatus)
            assertEquals(ContentKind.EMPTY, it.contentKind)
            assertTrue(it.parseNotes!!.contains("sender_unavailable"))
        }
    }

    @Test fun messagingConversationEvidenceAndDirectFallback() {
        val s = base.copy(messages = listOf(RawMessagingItem("甲", "好", null)), conversationTitle = "乙")
        assertEquals(ChatType.GROUP, parse(s.copy(isGroupConversation = null)).single().chatType)
        with(parse(s.copy(isGroupConversation = false)).single()) {
            assertEquals(ChatType.DIRECT, chatType)
            assertNull(groupName)
            assertEquals("甲", sender)
        }
        val group = s.copy(isGroupConversation = true, conversationTitle = null, title = "课程群")
        assertEquals("课程群", parse(group).single().groupName)
        assertEquals(ChatType.UNKNOWN, parse(s.copy(conversationTitle = "甲")).single().chatType)
        val blank = s.copy(messages = listOf(RawMessagingItem(" ", "甲: 好", null)))
        assertNull(parse(blank).single().sender)
        val direct = blank.copy(isGroupConversation = false)
        assertEquals("课程群", parse(direct).single().sender)
        assertNull(parse(direct.copy(title = "", titleBig = "未知")).single().sender)
    }

    @Test fun uriPrefixesNeverBecomeSenders() {
        for (uri in listOf("https://example.com", "http://a.cn/1", "mailto:test@example.com",
            "weixin://dl", "TEL:10086", "ftp:readme", "custom://path")) {
            for (message in listOf(one(uri, true), one("[2条] $uri"))) {
                assertNull(uri, message.sender)
                assertEquals(uri, message.body)
                assertEquals(PARTIAL, message.captureStatus)
            }
        }
        assertEquals("张三", one("张三: https://example.com", true).sender)
    }

    @Test fun inboxLinesAndLongTextPriority() {
        val s = base.copy(textLines = listOf("a", "", "  ", "b"), bigText = " ")
        assertEquals(listOf("a", "b"), parse(s).map { it.body })
        assertTrue(parse(s).all { it.parseNotes!!.startsWith("inbox_style_line; ") })
        assertEquals("收到", parse(s.copy(bigText = "短")).single().body)
        assertEquals("更长的内容", parse(s.copy(bigText = "更长的内容")).single().body)
        assertEquals("收到", parse(s.copy(textLines = listOf(" "))).single().body)
    }

    @Test fun fallbacksAndRawFields() {
        with(parse(base.copy(title = " ", titleBig = " 甲 ", text = "", tickerText = " hi ",
            isGroupConversation = false)).single()) {
            assertEquals("甲", sender)
            assertEquals(" 甲 ", rawTitle)
            assertEquals(" hi ", rawText)
            assertEquals("hi", body)
            assertEquals("ticker_text_fallback", parseNotes)
            assertEquals(30L, receivedAtMillis)
            assertNull(sourceMessageTimeMillis)
            assertEquals("tag", notificationTag)
            assertEquals("g", groupKey)
            assertEquals(7, notificationId)
            assertEquals(base.diagnosticMetaJson, diagnosticMetaJson)
        }
        assertEquals(PARTIAL, parse(base.copy(title = null, isGroupConversation = false)).single().captureStatus)
    }

    @Test fun noUnsafeColonSplits() {
        for (text in listOf("10:30 开会", "会议时间：明天下午3点", "张三: 收到", "时间: 12点")) {
            with(one(text)) {
                assertNull(sender)
                assertNull(groupName)
                assertEquals("课程群", conversationLabel)
                assertEquals(ChatType.UNKNOWN, chatType)
                assertEquals(PARTIAL, captureStatus)
                assertEquals("chat_type_and_sender_unconfirmed", parseNotes)
                assertEquals(text, body)
            }
            with(one(text, false)) {
                assertEquals(ChatType.DIRECT, chatType)
                assertEquals("课程群", sender)
                assertEquals(text, body)
                assertEquals(COMPLETE, captureStatus)
                assertNull(groupName)
            }
        }
    }

    @Test fun groupSplitOnlyForSafePrefix() {
        for (text in listOf("张三 : 收到", "张三：收到")) {
            with(one(text, true)) {
                assertEquals("课程群", groupName)
                assertEquals("张三", sender)
                assertEquals("收到", body)
                assertEquals(COMPLETE, captureStatus)
            }
        }
        for (text in listOf("12:30 开会", "下午3:30", "123:好", "A B:hi", "好", "a".repeat(25) + ": hi")) {
            assertNull(one(text, true).sender)
            assertEquals(PARTIAL, one(text, true).captureStatus)
        }
    }

    @Test fun foldedInferenceAndGenericLabels() {
        with(one("[2条] 张三: 收到")) {
            assertEquals("张三", sender)
            assertEquals("收到", body)
            assertNull(groupName)
            assertEquals(PARTIAL, captureStatus)
            assertEquals(2, foldedCount)
            assertEquals("earlier_folded_messages_may_be_missing; sender_inferred_from_folded_prefix", parseNotes)
        }
        for (token in listOf("时间", "会议时间", "地点", "提示", "通知", "主题", "标题", "10", "a".repeat(21))) {
            assertNull(one("[2 messages] $token:30").sender)
        }
        assertEquals("A B", one("[1 message] A B：hi").sender)
        assertEquals(COMPLETE, one("[1条] hi", false).captureStatus)
        assertEquals(PARTIAL, one("[2 messages] hi", false).captureStatus)
        assertNull(one("[999999999999条] hello").foldedCount)
    }

    @Test fun hiddenPreviewAndBlank() {
        for (text in listOf(null, " ", "")) {
            assertEquals(ContentKind.EMPTY, one(text).contentKind)
            assertEquals(BODY_HIDDEN, one(text).captureStatus)
            assertNull(one(text).body)
        }
        for (text in listOf("你收到了一条消息", "你收到了1条消息", "微信收到23条消息", "企业微信收到2条消息",
            "收到2条新消息", "You have a new message", "1 new message", "23 NEW MESSAGES", "[2条] 张三: 你收到了一条消息")) {
            with(one(text)) {
                assertNull(body)
                assertEquals(text, rawText)
                assertEquals(BODY_HIDDEN, captureStatus)
                assertEquals(ContentKind.HIDDEN_OR_REDACTED, contentKind)
            }
        }
        assertEquals("微信收到3条消息后", one("微信收到3条消息后").body)
    }

    @Test fun redactionHasPriorityOverPartial() {
        for (text in listOf("x SeNsitive notification content HIDDEN!", "[3条] 敏感通知内容已隐藏")) {
            with(one(text)) {
                assertNull(body)
                assertEquals(text, rawText)
                assertEquals(SENSITIVE_REDACTED, captureStatus)
                assertEquals(ContentKind.HIDDEN_OR_REDACTED, contentKind)
                assertNotNull(parseNotes)
            }
        }
    }

    @Test fun mediaExactAndPrefix() {
        for (type in "图片 语音 视频 文件 动画表情 表情 链接 聊天记录 小程序 位置 名片 红包 转账 Photo Voice Video File Sticker Link Location".split(" ")) {
            for (text in listOf("[$type]", "[$type] 文件名")) {
                with(one("[2条] 张三: $text")) {
                    assertEquals(text, body)
                    assertEquals(MEDIA_PLACEHOLDER, captureStatus)
                    assertEquals(ContentKind.MEDIA_PLACEHOLDER, contentKind)
                    assertTrue(parseNotes!!.contains("; binary_content_unavailable"))
                }
            }
        }
        assertEquals(ContentKind.TEXT, one("看[图片]").contentKind)
    }
}
