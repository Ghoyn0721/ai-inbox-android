package com.aiinbox.core.contract

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

enum class TodoStatus { OPEN, SNOOZED, DONE }

data class DndSchedule(
    val enabled: Boolean = false,
    val startMinute: Int = 23 * 60,
    val endMinute: Int = 7 * 60 + 30,
    val allowP0Breakthrough: Boolean = true
) {
    // Equal endpoints represent all day. The end of a quiet window is exclusive.
    fun isQuietAt(minuteOfDay: Int): Boolean = enabled && if (startMinute < endMinute)
        minuteOfDay in startMinute until endMinute else minuteOfDay >= startMinute || minuteOfDay < endMinute

    fun shouldSuppressAlert(priority: PriorityLevel, minuteOfDay: Int) =
        isQuietAt(minuteOfDay) && !(priority == PriorityLevel.P0 && allowP0Breakthrough)

    fun formatWindow() = String.format(Locale.ROOT, "%02d:%02d–%02d:%02d",
        startMinute / 60, startMinute % 60, endMinute / 60, endMinute % 60)
}

data class TodoReminderPolicy(
    val enabled: Boolean = true,
    val leadMinutes: Int = 120,
    val repeatCooldownMinutes: Int = 60,
    val maxRemindCount: Int = 3
) {
    fun isSnoozeExpired(snoozedUntilMillis: Long?, nowMillis: Long) =
        snoozedUntilMillis != null && snoozedUntilMillis <= nowMillis

    fun shouldRemind(status: TodoStatus, deadlineAtMillis: Long?, lastRemindedAtMillis: Long?,
        remindCount: Int, nowMillis: Long, snoozedUntilMillis: Long? = null): Boolean {
        if (!enabled || deadlineAtMillis == null || remindCount >= maxRemindCount || status == TodoStatus.DONE) return false
        if (status == TodoStatus.SNOOZED && !isSnoozeExpired(snoozedUntilMillis, nowMillis)) return false
        if (deadlineAtMillis > nowMillis + leadMinutes * 60_000L) return false
        return lastRemindedAtMillis == null || nowMillis >= lastRemindedAtMillis + repeatCooldownMinutes * 60_000L
    }
}

object DeadlineParser {
    private val suffix = Regex("""(?:之前|以前|前|截止|截至)$""")
    private val numeric = Regex("""(?:(\d{4})([-/]))?(\d{1,2})([-/])(\d{1,2})(?:\s+(.+))?""")
    private val calendar = Regex("""(?:(\d{4})年)?(\d{1,2})月(\d{1,2})日""")
    private val weekday = Regex("""([这本下]?)(?:周|星期|礼拜)([一二三四五六日天])""")
    private val relative = Regex("""今[天日早晨晚夜]|明[天日早晨晚]|后[天晚]""")
    private const val NUM = """(?:\d{1,2}|[零〇一二两三四五六七八九十]{1,3})"""
    private val clock = Regex("""(早上|早晨|清晨|上午|中午|下午|傍晚|晚上|晚间)?\s*($NUM)(?::(\d{2})|点(?:(半|一刻|三刻)|($NUM)分)?)""")
    private val numerals = buildMap {
        val digits = "零一二三四五六七八九"
        digits.forEachIndexed { n, c -> put(c.toString(), n) }
        put("两", 2)
        put("〇", 0)
        for (n in 10..59) {
            val tens = if (n < 20) "" else digits[n / 10].toString()
            val units = if (n % 10 == 0) "" else digits[n % 10].toString()
            put(tens + "十" + units, n)
        }
    }

    private fun number(text: String) = text.toIntOrNull() ?: numerals.getValue(text)

    private fun parseClock(text: String, day: String): LocalTime? {
        if (text.isEmpty()) return LocalTime.MAX
        val parts = clock.matchEntire(text)?.groupValues ?: return null
        val implicit = when (day.lastOrNull()) {
            '早', '晨' -> "早上"
            '晚', '夜' -> "晚上"
            else -> ""
        }
        if (implicit.isNotEmpty() && parts[1].isNotEmpty()) return null
        val period = parts[1].ifEmpty { implicit }
        var hour = number(parts[2])
        val minute = when (parts[4]) {
            "半" -> 30
            "一刻" -> 15
            "三刻" -> 45
            else -> number((parts[3] + parts[5]).ifEmpty { "0" })
        }
        if (hour == 24) return LocalTime.MAX.takeIf {
            parts[2] == "24" && minute == 0 && period in listOf("", "晚上", "晚间")
        }
        when (period) {
            "早上", "早晨", "清晨", "上午" -> if (hour !in 0..11) return null
            "中午" -> if (hour !in 11..13) return null
            "下午", "傍晚", "晚上", "晚间" -> {
                if (hour == 0 || (implicit == "晚上" && hour < 6)) return null
                if (hour < 12) hour += 12
            }
        }
        return LocalTime.of(hour, minute)
    }

    // A date alone uses the day's upper bound for scheduling. Never roll past dates into a new year.
    fun parseMillis(deadlineText: String?, anchorMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val text = deadlineText?.trim()?.replace(suffix, "")?.trimEnd() ?: return null
        return runCatching {
            val anchor = Instant.ofEpochMilli(anchorMillis).atZone(zone).toLocalDate()
            val digits = numeric.matchEntire(text)?.groupValues
            val date: LocalDate
            val time: LocalTime
            if (digits != null) {
                if (digits[1].isEmpty()) {
                    if (digits[6].isEmpty()) return null
                } else if (digits[2] != digits[4] || digits[1] == "0000") return null
                date = LocalDate.of(digits[1].toIntOrNull() ?: anchor.year, digits[3].toInt(), digits[5].toInt())
                time = parseClock(digits[6], "") ?: return null
            } else {
                val explicit = calendar.matchAt(text, 0)
                val week = weekday.matchAt(text, 0)
                val day = relative.matchAt(text, 0)
                val prefix = explicit ?: week ?: day ?: return null
                date = when {
                    explicit != null -> {
                        val parts = explicit.groupValues
                        if (parts[1] == "0000") return null
                        LocalDate.of(parts[1].toIntOrNull() ?: anchor.year, parts[2].toInt(), parts[3].toInt())
                    }
                    week != null -> {
                        val target = "一二三四五六日天".indexOf(week.groupValues[2]).coerceAtMost(6) + 1
                        val delta = (target - anchor.dayOfWeek.value).toLong()
                        when (week.groupValues[1]) {
                            "下" -> anchor.plusDays(delta + 7)
                            "" -> anchor.plusDays((delta + 7) % 7)
                            else -> anchor.plusDays(delta)
                        }
                    }
                    else -> anchor.plusDays("今明后".indexOf(text.first()).toLong())
                }
                time = parseClock(text.drop(prefix.value.length).trim(), day?.value.orEmpty()) ?: return null
            }
            val local = date.atTime(time)
            val offset = zone.rules.getValidOffsets(local).singleOrNull() ?: return null
            local.toInstant(offset).toEpochMilli()
        }.getOrNull()
    }
}

object DailyBriefingGenerator {
    private val course = Regex("考试|补考|课程|上课|作业|实验|论文|教务|签到|考勤")
    private val opportunity = Regex("奖学金|竞赛|比赛|实习|招聘|面试|求职|报名")

    fun buildLocal(dateKey: String, messages: List<BriefingInputItem>, todos: List<BriefingTodoItem>,
        stats: BriefingStats, nowMillis: Long): DailyBriefingContent {
        val entries = messages.distinctBy { it.messageId }.map {
            BriefingEntry(it.messageId, null, it.summary, it.priority, it.deadline, it.deadlineAtMillis)
        }
        val active = todos.distinctBy { it.todoId }.map {
            BriefingEntry(it.sourceMessageId, it.todoId, it.title, it.priority, it.deadline, it.deadlineAtMillis)
        }
        val upcoming = (active + entries).filter { it.deadlineAtMillis != null && it.deadlineAtMillis >= nowMillis }
            .distinctBy { entry -> entry.messageId to entry.todoId.takeIf { entry.messageId == null } }
            .sortedBy { it.deadlineAtMillis }
        return DailyBriefingContent(dateKey, "今日简报 · 紧急 " + stats.urgentCount + " · 待办 " + stats.openTodoCount,
            entries.filter { it.priority == PriorityLevel.P0 }, active, upcoming,
            entries.filter { course.containsMatchIn(it.title) },
            entries.filter { opportunity.containsMatchIn(it.title) },
            entries.filter { (it.priority == PriorityLevel.P1 || it.priority == PriorityLevel.P2) &&
                !course.containsMatchIn(it.title) && !opportunity.containsMatchIn(it.title) }
                .sortedBy { it.priority }.take(15), stats)
    }

    fun renderPlainText(content: DailyBriefingContent): String = with(content) {
        buildString {
            appendLine("$dateKey  $headline")
            fun section(name: String, items: List<BriefingEntry>) {
                appendLine(name)
                if (items.isEmpty()) appendLine("暂无")
                for (item in items) {
                    append("• ").append(item.title)
                    item.deadline?.let { append("（截止 $it）") }
                    item.summaryNote?.let { append(" · $it") }
                    appendLine()
                }
            }
            section("紧急消息", urgentItems)
            section("未完成待办", openTodos)
            section("即将截止", upcomingDeadlines)
            section("考试与课程", examAndCourseItems)
            section("机会与活动", opportunityItems)
            section("其他重要与参考", otherImportantItems)
            append("今日统计 · 消息 ").append(stats.totalMessages).append(" · 紧急 ").append(stats.urgentCount)
                .append(" · 重要 ").append(stats.importantCount).append(" · 待办 ").append(stats.openTodoCount)
        }
    }
}
