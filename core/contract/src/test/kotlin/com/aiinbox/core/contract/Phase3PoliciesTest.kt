package com.aiinbox.core.contract

import com.aiinbox.core.contract.PriorityLevel.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class Phase3PoliciesTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private fun at(iso: String) = LocalDateTime.parse(iso).atZone(zone).toInstant().toEpochMilli()
    private val anchor = at("2026-12-18T10:15")

    @Test fun quietHoursAndBreakthrough() {
        val dnd = DndSchedule(enabled = true)
        assertFalse(DndSchedule().isQuietAt(0))
        assertEquals("23:00–07:30", dnd.formatWindow())
        for (minute in listOf(1380, 1439, 0, 449)) {
            assertTrue(dnd.shouldSuppressAlert(P1, minute))
            assertFalse(dnd.shouldSuppressAlert(P0, minute))
            assertTrue(dnd.copy(allowP0Breakthrough = false).shouldSuppressAlert(P0, minute))
        }
        for (minute in listOf(450, 1379)) assertFalse(dnd.isQuietAt(minute))
        val day = dnd.copy(startMinute = 720, endMinute = 780)
        for (minute in 0..1439) assertEquals(minute in 720..779, day.isQuietAt(minute))
        assertTrue(day.copy(endMinute = 720).isQuietAt(0))
    }

    @Test fun remindersRespectEveryBoundary() {
        val policy = TodoReminderPolicy()
        fun check(status: TodoStatus = TodoStatus.OPEN, due: Long? = anchor, last: Long? = null, count: Int = 0,
            until: Long? = null) = policy.shouldRemind(status, due, last, count, anchor, until)
        assertTrue(check(due = anchor + 7_200_000))
        assertFalse(check(due = anchor + 7_200_001))
        assertTrue(check(last = anchor - 3_600_000, count = 2))
        assertFalse(check(last = anchor - 3_599_999))
        assertFalse(check(count = 3))
        assertFalse(check(TodoStatus.DONE))
        assertFalse(check(due = null))
        assertFalse(check(TodoStatus.SNOOZED))
        assertFalse(check(TodoStatus.SNOOZED, until = anchor + 1))
        assertTrue(check(TodoStatus.SNOOZED, until = anchor))
        assertFalse(policy.copy(enabled = false).shouldRemind(TodoStatus.OPEN, anchor, null, 0, anchor))
    }

    @Test fun explicitDatesAndRelativeDays() {
        for (text in listOf("2026-12-19 08:30", "2026/12/19 08:30", "2026年12月19日8点30分",
            "12月19日 08:30", "12-19 08:30", "12/19 8:30", "明天8点30分", "明日 08:30")) {
            assertEquals(text, at("2026-12-19T08:30"), DeadlineParser.parseMillis(text, anchor, zone))
        }
        for (text in listOf("2026-12-18", "2026/12/18", "今天", "今日", "今晚", "12月18日")) {
            assertEquals(at("2026-12-19T00:00") - 1, DeadlineParser.parseMillis(text, anchor, zone))
        }
        assertEquals(at("2026-12-18T20:00"), DeadlineParser.parseMillis("今晚8点", anchor, zone))
        assertEquals(at("2026-12-20T09:00"), DeadlineParser.parseMillis("后天9点", anchor, zone))
        assertEquals(at("2027-01-01T09:00"), DeadlineParser.parseMillis("明天9点", at("2026-12-31T21:00"), zone))
    }

    @Test fun noApproximationOrSilentClockAdjustment() {
        for (text in listOf(null, "", "明早", "明天或后天", "尽快", "下周五", "20:30", "5/6", "2026-02-29",
            "2月30日", "今天24点", "今日 12:60", "12月1日 到 3日", "2026/12-19", "今晚12点", "明天截止")) {
            assertNull(text, DeadlineParser.parseMillis(text, anchor, zone))
        }
        for (text in listOf("2026-03-08 02:30", "2026-11-01 01:30")) {
            assertNull(DeadlineParser.parseMillis(text, anchor, ZoneId.of("America/New_York")))
        }
    }

    @Test fun localSectionsAndRendering() {
        val messages = listOf(BriefingInputItem(1, "急件", P0, "明天", anchor + 1),
            BriefingInputItem(2, "期末考试", P1), BriefingInputItem(3, "实习", P2),
            BriefingInputItem(4, "通知", P1), BriefingInputItem(5, "闲聊", P3))
        val todos = listOf(BriefingTodoItem(1, "确认", P0, 1, "明天", anchor + 1),
            BriefingTodoItem(2, "已过期", P1, deadlineAtMillis = anchor - 1))
        val stats = BriefingStats(5, 1, 2, 2)
        val content = DailyBriefingGenerator.buildLocal("2026-12-18", messages, todos, stats, anchor)
        with(content) {
            assertEquals("急件", urgentItems.single().title)
            assertEquals(2, openTodos.size)
            assertEquals("明天", upcomingDeadlines.single().deadline)
            assertEquals("期末考试", examAndCourseItems.single().title)
            assertEquals("实习", opportunityItems.single().title)
            assertEquals("通知", otherImportantItems.single().title)
        }
        assertEquals(stats, content.stats)
        val text = DailyBriefingGenerator.renderPlainText(content)
        for (word in listOf("急件", "确认", "截止 明天", "考试", "实习", "通知", "消息 5")) assertTrue(text.contains(word))
        assertFalse(text.contains("闲聊"))
    }

    @Test fun referencesFollowImportantItemsBeforeTheLimit() {
        val messages = (1L..16L).map { BriefingInputItem(it, "参考 $it", P2) } +
            BriefingInputItem(17, "重要通知", P1)
        val content = DailyBriefingGenerator.buildLocal("2026-12-18", messages, emptyList(),
            BriefingStats(17, 0, 1, 0), anchor)
        assertEquals(listOf(17L) + (1L..14L), content.otherImportantItems.map { it.messageId })
        assertTrue(DailyBriefingGenerator.renderPlainText(content).contains("参考 14"))
    }

    @Test fun mostRecentSameConversationAndSourceWinsLocally() {
        val snapshot = RawNotificationSnapshot("com.tencent.mm", "k", 1, postTimeMillis = 1, title = "班级", text = "通知")
        val message = (WeChatWeComNotificationParser().parse(snapshot) as ParseOutcome.Parsed).messages.single()
            .copy(conversationLabel = "班级")
        val hints = listOf(UserCorrectionHint("班级", P0, sourceType = SourceType.QQ),
            UserCorrectionHint("其他", P0), UserCorrectionHint("班级", P3), UserCorrectionHint("班级", P1))
        val result = MessageFilterEngine.localFallbackAnalysis(message, listOf("通知"), "本地", hints)
        assertEquals(P3, result.priority)
        assertNull(result.deadline)
    }
}
