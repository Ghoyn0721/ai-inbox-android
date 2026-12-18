package com.aiinbox.assistant.work

import com.aiinbox.assistant.AiPreferences
import com.aiinbox.assistant.analysis.minuteNow
import com.aiinbox.assistant.notification.PriorityAlertNotifier
import com.aiinbox.core.contract.ListenerEventType.*
import com.aiinbox.core.contract.PriorityLevel
import com.aiinbox.core.contract.TodoStatus
import com.aiinbox.core.database.InboxRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class TodoReminderRunner(
    private val repo: InboxRepository,
    private val prefs: AiPreferences,
    private val notifier: PriorityAlertNotifier,
    private val gate: Mutex
) {
    suspend fun runOnce(): Int = gate.withLock {
        val now = System.currentTimeMillis()
        repo.wakeSnoozed(now)
        val policy = prefs.todoReminder.value
        if (!policy.enabled) return@withLock 0
        var sent = 0
        for (todo in repo.getOpenOrSnoozedSnapshot()) {
            if (!policy.shouldRemind(TodoStatus.valueOf(todo.status), todo.deadlineAtMillis,
                    todo.lastRemindedAtMillis, todo.remindCount, now, todo.snoozedUntilMillis)) continue
            if (prefs.dnd.value.shouldSuppressAlert(PriorityLevel.valueOf(todo.priority), minuteNow())) {
                repo.recordEvent(ALERT_SUPPRESSED_DND, "勿扰时段已静音待办提醒")
                continue
            }
            if (runCatching { notifier.sendTodoReminder(todo, prefs.config.value.alertVibrate) }.getOrDefault(false)) {
                repo.markReminded(todo.id, now)
                repo.recordEvent(TODO_REMINDER_SENT, "已发送待办提醒")
                sent++
            }
        }
        sent
    }
}
