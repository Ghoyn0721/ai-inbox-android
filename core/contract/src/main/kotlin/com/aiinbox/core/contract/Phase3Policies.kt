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
    private val numeric = Regex("""(?:(\d{4})([-/]))?(\d{1,2})([-/])(\d{1,2})(?:\s+(\d{1,2}):(\d{2}))?""")
    private val chinese = Regex("""(?:(?:(\d{4})年)?(\d{1,2})月(\d{1,2})日|(今天|今日|今晚|明天|明日|后天))(?:\s*(\d{1,2})(?::(\d{2})|点(?:(\d{1,2})分)?))?""")

    // A date without a clock uses the day's upper bound for scheduling only.
    // Always display the original text. Never roll a past date into the next year.
    fun parseMillis(deadlineText: String?, anchorMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val text = deadlineText?.trim() ?: return null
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
                time = if (digits[6].isEmpty()) LocalTime.MAX else LocalTime.of(digits[6].toInt(), digits[7].toInt())
            } else {
                val parts = chinese.matchEntire(text)?.groupValues ?: return null
                if (parts[1] == "0000") return null
                date = when (parts[4]) {
                    "今天", "今日", "今晚" -> anchor
                    "明天", "明日" -> anchor.plusDays(1)
                    "后天" -> anchor.plusDays(2)
                    else -> LocalDate.of(parts[1].toIntOrNull() ?: anchor.year, parts[2].toInt(), parts[3].toInt())
                }
                time = if (parts[5].isEmpty()) LocalTime.MAX else {
                    var hour = parts[5].toInt()
                    if (parts[4] == "今晚" && hour < 18) {
                        if (hour !in 6..11) return null
                        hour += 12
                    }
                    LocalTime.of(hour, (parts[6] + parts[7]).toIntOrNull() ?: 0)
                }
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
