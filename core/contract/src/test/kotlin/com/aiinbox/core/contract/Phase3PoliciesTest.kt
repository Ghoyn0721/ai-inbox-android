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

    @Test fun explicitAndUpcomingIsoWeekdays() {
        for (unit in listOf("周", "星期", "礼拜")) {
            for ((day, date) in listOf("本$unit" + "一" to 14, "这$unit" + "三" to 16,
                unit + "五" to 18, unit + "天" to 20, unit + "二" to 22,
                "下$unit" + "一" to 21, "下$unit" + "日" to 27)) {
                assertEquals(day, at("2026-12-${date}T08:00"), DeadlineParser.parseMillis(day + "八点", anchor, zone))
            }
        }
        assertEquals(at("2027-01-04T08:00"), DeadlineParser.parseMillis("下周一8点", at("2026-12-31T12:00"), zone))
    }

    @Test fun colloquialDaysPeriodsNumbersAndQualifiers() {
        fun check(iso: String, vararg texts: String) = texts.forEach {
            assertEquals(it, at("2026-12-$iso"), DeadlineParser.parseMillis(it, anchor, zone))
        }
        check("18T08:30", "今早八点半前", "今晨 8:30 之前", "今日早上八点三十分", "今天上午8点半")
        check("18T20:00", "今晚八点以前", "今夜20点截止", "今天晚上八点截至", "今天晚间八点")
        check("19T09:15", "明早九点一刻", "明晨9:15", "明日清晨九点十五分", "明天早晨九点一刻")
        check("19T14:45", "明天下午两点三刻", "明天下午十四点四十五分")
        check("19T18:30", "明晚6点半", "明天傍晚18点半")
        check("20T23:59", "后晚十一点五十九分", "后天二十三点五十九分")
        check("18T00:00", "今日零点", "今天〇点")
        check("18T12:00", "今晚12点", "今天中午十二点")
        check("18T16:00", "今天下午四点", "今天下午16点", "今天下午四点 之前")
        check("19T10:00", "明早十点", "明天上午十点")
        check("19T13:00", "明天中午13点")
        check("20T11:00", "后天中午十一点")
        for (text in listOf("明早", "明天截止", "明天24点", "明天24:00", "2026-12-19 24:00", "本周六")) {
            assertEquals(text, at("2026-12-20T00:00") - 1, DeadlineParser.parseMillis(text, anchor, zone))
        }
    }

    @Test fun noApproximationOrSilentClockAdjustment() {
        for (text in listOf(null, "", "下个月", "明天或后天", "尽快", "下周", "20:30", "5/6", "2026-02-29",
            "2月30日", "今天24点半", "今日 12:60", "12月1日 到 3日", "2026/12-19", "今晚5点", "明晚零点",
            "明天中午两点", "明天中午14点", "今天上午15点", "明早晚上八点", "明天二十五点", "25点",
            "今天25点", "明天八点六十分", "今天24:01", "0000-01-01", "2026-02-30", "明天一二点")) {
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
