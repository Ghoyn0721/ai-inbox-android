package com.aiinbox.assistant.analysis

import com.aiinbox.assistant.*
import com.aiinbox.assistant.notification.PriorityAlertNotifier
import com.aiinbox.assistant.security.ApiKeyVault
import com.aiinbox.core.contract.*
import com.aiinbox.core.contract.AnalysisStatus.*
import com.aiinbox.core.contract.ListenerEventType.*
import com.aiinbox.core.database.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

class AnalysisCoordinator(
    private val repo: InboxRepository,
    private val prefs: AiPreferences,
    private val vault: ApiKeyVault,
    private val analyzer: AiAnalyzer,
    private val notifier: PriorityAlertNotifier
) {
    // Serialize quota checks, requests and alert decisions, never hold a Room transaction over HTTP.
    private val gate = Mutex()
    private val day = 86_400_000L

    private suspend fun seed() {
        if (!prefs.keywordsSeeded) {
            repo.ensureDefaultKeywordsSeeded()
            prefs.keywordsSeeded = true
        }
    }

    suspend fun runRetentionCleanupIfNeeded(force: Boolean = false): Int = gate.withLock {
        seed()
        val now = System.currentTimeMillis()
        val days = prefs.retentionDays.value
        if (days == 0 || (!force && now - prefs.lastRetentionCleanupMillis in 0 until day)) return@withLock 0
        val count = repo.deleteMessagesOlderThan(now - days * day)
        prefs.lastRetentionCleanupMillis = now
        repo.recordEvent(RETENTION_CLEANUP, "过期消息已清理", detail = "数量 $count")
        count
    }

    suspend fun clearAll() = gate.withLock {
        synchronized(notifier) {
            val old = prefs.alertSounds.value
            val changed = old != AlertSoundSettings() || !prefs.config.value.alertVibrate
            prefs.reset()
            if (changed) {
                // Android can restore deleted channel settings when an ID is reused.
                val fresh = AlertSoundSettings(p0ChannelVersion = old.p0ChannelVersion + 1,
                    p1ChannelVersion = old.p1ChannelVersion + 1)
                prefs.saveSounds(fresh, true)
                for (level in listOf(PriorityLevel.P0, PriorityLevel.P1)) {
                    runCatching { notifier.recreateChannel(level, old.version(level), fresh.version(level), null, true) }
                }
            }
        }
        LivePipelineState.dismiss()
        vault.clearApiKey()
        repo.clearAll()
        prefs.keywordsSeeded = true
        notifier.cancelAll()
    }

    suspend fun delete(messageId: Long) = gate.withLock {
        repo.deleteMessage(messageId)
        notifier.cancel(messageId)
    }

    suspend fun reanalyzeMessage(messageId: Long, forceBypassCache: Boolean = true) {
        if (!forceBypassCache) {
            runRetentionCleanupIfNeeded()
            val item = repo.findMessageWithAnalysis(messageId) ?: return
            val initial = MessageFilterEngine.evaluate(item.message.normalized(), repo.filterContext(prefs.policy.value))
            if (initial.sendToAi && !initial.isUrgentFastTrack) delay(1500)
        }
        gate.withLock {
            val item = repo.findMessageWithAnalysis(messageId) ?: return
            if (!forceBypassCache && item.analysis != null) return
            analyze(item, forceBypassCache)
        }
    }

    private suspend fun analyze(item: MessageWithAnalysis, force: Boolean) {
        val message = item.message.normalized()
        LivePipelineState.show(LiveStage.ANALYZING, message.sourceType.name, "判断优先级")
        val fingerprint = item.message.dedupeFingerprint
        val id = item.message.id
        val now = System.currentTimeMillis()
        val base = MessageAnalysisEntity(id, fingerprint, PENDING.name, now,
            alertNotifiedAtMillis = item.analysis?.alertNotifiedAtMillis)
        val decision = MessageFilterEngine.evaluate(message, repo.filterContext(prefs.policy.value))
        if (!decision.sendToAi) {
            repo.upsertAnalysis(base.copy(status = SKIPPED.name, reason = decision.skipReason))
            LivePipelineState.show(LiveStage.DONE, message.sourceType.name, "已跳过")
            repo.recordEvent(AI_SKIPPED, "已跳过分析", detail = decision.skipReason)
            return
        }
        val today = LocalDate.now().toString()
        if (!force) {
            val hit = repo.findCachedAnalysis(fingerprint, now - day)
            if (hit != null) {
                persist(item, hit.copy(messageId = id, status = CACHE_HIT.name, fromCache = true,
                    createdAtMillis = now, promptTokens = 0, completionTokens = 0, estimatedCostUsd = 0.0,
                    alertNotifiedAtMillis = base.alertNotifiedAtMillis), today, false, false)
                return
            }
        }
        val config = prefs.config.value
        val key = if (config.enabled) vault.getApiKey(config.baseUrl) else null
        val usage = repo.getTodayUsage(today)
        val blocked = when {
            !config.enabled -> "AI 未启用"
            key == null -> "密钥不可用"
            usage.todayCalls >= config.dailyCallLimit -> "已达每日调用上限"
            usage.todayCostUsd >= config.dailyBudgetUsd -> "已达每日预算"
            else -> null
        }
        var error: String? = null
        val remote = if (blocked == null && key != null) {
            try {
                analyzer.analyze(config, key, AiAnalysisRequest(message, decision.matchedKeywords,
                    userProfile = prefs.userStatusProfile.value.takeIf { prefs.useProfileInAi.value && it.isNotBlank() }))
            } catch (e: AiException) {
                error = e.error.name
                repo.recordEvent(AI_ERROR, "AI 请求失败", detail = error)
                null
            }
        } else null
        val reason = blocked ?: error.orEmpty()
        val result = remote ?: if (config.fallbackToLocalOnLimitOrError) {
            MessageFilterEngine.localFallbackAnalysis(message, decision.matchedKeywords, reason)
        } else null
        val entity = if (result == null) {
            base.copy(status = if (error == null) SKIPPED.name else FAILED.name, reason = reason, errorMessage = error)
        } else with(result) {
            base.copy(status = if (isFallback) LOCAL_FALLBACK.name else ANALYZED.name,
                priority = priority.name, summary = summary, reason = this.reason, actionRequired = actionRequired,
                suggestedAction = suggestedAction, deadline = deadline, originalQuote = originalQuote,
                confidence = confidence, modelName = config.model.takeUnless { isFallback },
                promptTokens = promptTokens, completionTokens = completionTokens, estimatedCostUsd = estimatedCostUsd,
                isFallback = isFallback, errorMessage = error)
        }
        persist(item, entity, today, blocked == null, error != null)
    }

    private suspend fun persist(
        item: MessageWithAnalysis, entity: MessageAnalysisEntity, today: String, called: Boolean, error: Boolean
    ) {
        repo.insertUsageLog(AiUsageLogEntity(createdAtMillis = entity.createdAtMillis, dayKey = today,
            status = entity.status, called = called, error = error, promptTokens = entity.promptTokens,
            completionTokens = entity.completionTokens, estimatedCostUsd = entity.estimatedCostUsd))
        repo.upsertAnalysis(entity)
        val verdict = entity.priority ?: if (entity.status == FAILED.name) "分析失败" else "已跳过"
        LivePipelineState.show(LiveStage.DONE, item.message.sourceType, verdict)
        when (entity.status) {
            ANALYZED.name -> repo.recordEvent(AI_ANALYZED, "AI 分析完成", detail = entity.priority)
            CACHE_HIT.name -> repo.recordEvent(AI_CACHE_HIT, "复用最近分析")
            LOCAL_FALLBACK.name -> repo.recordEvent(AI_FALLBACK, "已使用本地规则")
            SKIPPED.name -> repo.recordEvent(AI_SKIPPED, "已跳过分析")
        }
        val config = prefs.config.value
        val event = entity.alertEvent(config) ?: return
        val now = System.currentTimeMillis()
        if (repo.hasRecentAlertForFingerprint(entity.contentFingerprint, now - 1_800_000L)) return
        val sent = runCatching {
            synchronized(notifier) {
                notifier.send(item.copy(analysis = entity), prefs.config.value.alertVibrate, prefs.alertSounds.value)
            }
        }.getOrDefault(false)
        if (sent) {
            repo.markAlertNotified(entity.messageId, now)
            repo.recordEvent(event, "已发送 ${entity.priority} 提醒")
        } else repo.recordEvent(ERROR, "无法发送 ${entity.priority} 提醒，请检查通知权限与渠道")
    }
}

internal fun MessageAnalysisEntity.alertEvent(config: AiConfig): ListenerEventType? {
    if (!config.enabled || alertNotifiedAtMillis != null || (status != ANALYZED.name && status != CACHE_HIT.name)) {
        return null
    }
    return when (priority) {
        PriorityLevel.P0.name -> P0_ALERT_SENT.takeIf { config.notifyOnP0 }
        PriorityLevel.P1.name -> P1_ALERT_SENT.takeIf { config.notifyOnP1 }
        else -> null
    }
}
