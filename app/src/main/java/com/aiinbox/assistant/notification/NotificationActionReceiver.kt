package com.aiinbox.assistant.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aiinbox.assistant.AiInboxApplication
import com.aiinbox.assistant.ListenerRuntimeState
import kotlinx.coroutines.*

class NotificationActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_TODO_DONE = "com.aiinbox.assistant.TODO_DONE"
        const val ACTION_TODO_SNOOZE_1H = "com.aiinbox.assistant.TODO_SNOOZE_1H"
        const val ACTION_ALERT_CREATE_TODO = "com.aiinbox.assistant.ALERT_CREATE_TODO"
        const val EXTRA_TODO_ID = "extra_todo_id"
        const val EXTRA_MESSAGE_ID = "extra_message_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val id = when (action) {
            ACTION_TODO_DONE, ACTION_TODO_SNOOZE_1H -> intent.getLongExtra(EXTRA_TODO_ID, -1L)
            ACTION_ALERT_CREATE_TODO -> intent.getLongExtra(EXTRA_MESSAGE_ID, -1L)
            else -> return
        }
        if (id <= 0) return
        val app = context.applicationContext as AiInboxApplication
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repo = app.container.repository
                val notifier = app.container.notifier
                val now = System.currentTimeMillis()
                if (action == ACTION_ALERT_CREATE_TODO) {
                    repo.createTodoFromMessage(id)
                    notifier.cancel(id)
                } else {
                    if (action == ACTION_TODO_DONE) repo.markDone(id, now)
                    else repo.snooze(id, now + 3_600_000L, now)
                    notifier.cancelTodo(id)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ListenerRuntimeState.error("通知操作失败，请在应用中重试")
            } finally {
                pendingResult.finish()
            }
        }
    }
}
