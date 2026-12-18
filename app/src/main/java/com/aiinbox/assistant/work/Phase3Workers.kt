package com.aiinbox.assistant.work

import android.content.Context
import androidx.work.*
import com.aiinbox.assistant.AiInboxApplication
import com.aiinbox.assistant.AiPreferences
import com.aiinbox.assistant.DailyBriefingSettings
import com.aiinbox.core.contract.TodoReminderPolicy
import kotlinx.coroutines.CancellationException
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

class AnalysisRecoveryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        // KEEP coalesces requests made while this worker runs. Retry this work on a continuing outage.
        var transientFailure = false
        (applicationContext as AiInboxApplication).container.coordinator.recoverPendingMessages {
            transientFailure = true
        }
        if (transientFailure && runAttemptCount < 3) Result.retry() else Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        if (runAttemptCount < 3) Result.retry() else Result.failure()
    }
}

class TodoReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        (applicationContext as AiInboxApplication).container.todoReminderRunner.runOnce()
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Result.retry()
    }
}

class DailyBriefingWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as AiInboxApplication).container
        val settings = container.ai.dailyBriefing.value
        if (!settings.enabled) return Result.success()
        return try {
            // Recompute local wall time each day, even if Android deferred yesterday's work.
            val now = ZonedDateTime.now()
            if (now.hour * 60 + now.minute >= settings.hour * 60 + settings.minute) {
                container.briefingManager.generateToday(force = false)
            }
            WorkflowScheduler.scheduleNext(applicationContext, container.ai.dailyBriefing.value)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val manager = (applicationContext as AiInboxApplication).container.syncManager
        return try {
            manager.syncNow(background = true)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}

object WorkflowScheduler {
    private const val SYNC = "hub_sync"
    private const val IMMEDIATE_SYNC = "hub_sync_now"
    private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun scheduleSync(context: Context, enabled: Boolean) {
        val manager = WorkManager.getInstance(context)
        if (enabled) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(connected).build()
            manager.enqueueUniquePeriodicWork(SYNC, ExistingPeriodicWorkPolicy.KEEP, request)
        } else {
            manager.cancelUniqueWork(SYNC)
            manager.cancelUniqueWork(IMMEDIATE_SYNC)
        }
    }

    fun enqueueImmediateSync(context: Context) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(connected).build()
        WorkManager.getInstance(context).enqueueUniqueWork(IMMEDIATE_SYNC, ExistingWorkPolicy.KEEP, request)
    }

    private const val RECOVERY = "analysis_recovery"
    private const val REMINDERS = "todo_reminders"
    private const val BRIEFING = "daily_briefing"

    fun scheduleRecovery(context: Context) {
        val request = OneTimeWorkRequestBuilder<AnalysisRecoveryWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(RECOVERY, ExistingWorkPolicy.KEEP, request)
    }

    fun scheduleAll(context: Context, prefs: AiPreferences) {
        scheduleTodoReminders(context, prefs.todoReminder.value)
        scheduleNext(context, prefs.dailyBriefing.value)
    }

    fun scheduleTodoReminders(context: Context, policy: TodoReminderPolicy) {
        val manager = WorkManager.getInstance(context)
        if (!policy.enabled) {
            manager.cancelUniqueWork(REMINDERS)
            return
        }
        val request = PeriodicWorkRequestBuilder<TodoReminderWorker>(15, TimeUnit.MINUTES).build()
        manager.enqueueUniquePeriodicWork(REMINDERS, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun scheduleBriefing(context: Context, settings: DailyBriefingSettings) {
        WorkManager.getInstance(context).cancelAllWorkByTag(BRIEFING)
        scheduleNext(context, settings)
    }

    internal fun nextBriefingAt(now: ZonedDateTime, settings: DailyBriefingSettings): ZonedDateTime {
        val target = now.toLocalDate().atTime(settings.hour, settings.minute)
        val today = target.atZone(now.zone)
        return if (today.isAfter(now)) today else target.plusDays(1).atZone(now.zone)
    }

    internal fun scheduleNext(context: Context, settings: DailyBriefingSettings) {
        if (!settings.enabled) return
        val now = ZonedDateTime.now()
        val next = nextBriefingAt(now, settings)
        val request = OneTimeWorkRequestBuilder<DailyBriefingWorker>()
            .setInitialDelay(Duration.between(now, next).toMillis() + 1, TimeUnit.MILLISECONDS)
            .addTag(BRIEFING).build()
        WorkManager.getInstance(context).enqueueUniqueWork("${BRIEFING}_${next.toEpochSecond()}",
            ExistingWorkPolicy.KEEP, request)
    }

    fun cancelAll(context: Context) {
        scheduleSync(context, false)
        val manager = WorkManager.getInstance(context)
        manager.cancelUniqueWork(REMINDERS)
        manager.cancelUniqueWork(RECOVERY)
        manager.cancelAllWorkByTag(BRIEFING)
    }
}
