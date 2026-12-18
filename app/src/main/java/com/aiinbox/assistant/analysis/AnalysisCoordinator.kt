package com.aiinbox.assistant.analysis

import com.aiinbox.assistant.*
import com.aiinbox.assistant.notification.PriorityAlertNotifier
import com.aiinbox.assistant.security.ApiKeyVault
import com.aiinbox.core.contract.*
import com.aiinbox.core.contract.AnalysisStatus.*
import com.aiinbox.core.contract.ListenerEventType.*
import com.aiinbox.core.database.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalTime

class AnalysisCoordinator(
    private val repo: InboxRepository,
    private val prefs: AiPreferences,
    private val vault: ApiKeyVault,
    private val analyzer: AiAnalyzer,
    private val notifier: PriorityAlertNotifier,
    private val scope: CoroutineScope,
    private val gate: Mutex,
    private val onScheduleRecovery: () -> Unit = {}
) {
    // Serialize quota checks, requests and alert decisions, never hold a Room transaction over HTTP.
    private val pending = linkedSetOf<Long>()
    private var timer: Job? = null
    private val transientErrors = setOf(AiError.NETWORK_ERROR, AiError.TIMEOUT, AiError.SERVER_ERROR,
        AiError.RATE_LIMITED).mapTo(mutableSetOf()) { it.name }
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
        timer?.cancel()
        timer = null
        pending.clear()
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
        pending.remove(messageId)
        repo.deleteMessage(messageId)
        notifier.cancel(messageId)
    }

    suspend fun applyUserCorrection(messageId: Long, newPriority: PriorityLevel, note: String? = null) = gate.withLock {
        val item = repo.findMessageWithAnalysis(messageId) ?: return@withLock
        pending.remove(messageId)
        repo.saveCorrection(item, newPriority, note)
    }

    suspend fun reanalyzeMessage(messageId: Long, forceBypassCache: Boolean = true) {
        if (!forceBypassCache) runRetentionCleanupIfNeeded()
        gate.withLock {
            val work = prepare(messageId, forceBypassCache) ?: return
            val config = prefs.config.value
            if (!forceBypassCache && config.enabled && config.batchAnalysisEnabled && !work.decision.isUrgentFastTrack) {
                pending.add(messageId)
                if (pending.size == 5) {
                    timer?.cancel()
                    flush()
                } else if (timer == null) {
                    timer = scope.launch {
                        delay(config.batchWindowSeconds.coerceIn(3, 60) * 1000L)
                        try {
                            gate.withLock { flush() }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            ListenerRuntimeState.error("批量分析失败")
                        }
                    }
                }
            } else {
                pending.remove(messageId)
                process(listOf(work), batch = false)
            }
        }
    }

    // Only IDs wait in memory. Re-read messages, cache and outbound rules under the gate at dispatch.
    private suspend fun flush() {
        timer = null
        val ids = pending.toList()
        pending.clear()
        val normal = mutableListOf<Work>()
        for (id in ids) {
            val work = prepare(id, false) ?: continue
            if (work.decision.isUrgentFastTrack || !prefs.config.value.batchAnalysisEnabled) {
                process(listOf(work), batch = false)
            } else normal.add(work)
        }
        if (normal.isNotEmpty()) process(normal, batch = true)
    }

    private data class Work(val item: MessageWithAnalysis, val decision: FilterDecision, val base: MessageAnalysisEntity)

    suspend fun recoverPendingMessages(maxItems: Int = 20): Int = recoverPendingMessages(maxItems) {}

    internal suspend fun recoverPendingMessages(maxItems: Int = 20, retryLater: () -> Unit): Int = gate.withLock {
        suspend fun available(): Boolean {
            val config = prefs.config.value
            if (!config.enabled) return false
            return repo.blockReason(config, vault.getApiKey(config.baseUrl), LocalDate.now().toString()) == null
        }
        if (maxItems <= 0 || !available()) return@withLock 0
        seed()
        val ids = repo.findRecoverableMessageIds(System.currentTimeMillis() - 2 * day, maxItems)
        val normal = mutableListOf<Work>()
        var recovered = 0
        suspend fun dispatch(items: List<Work>): Boolean {
            if (!available()) return false
            if (process(items, batch = items.size > 1)) {
                retryLater()
                return false
            }
            recovered += items.size
            return true
        }
        var continuing = true
        for (id in ids) {
            if (id in pending) continue
            val work = prepare(id, force = false, allowRetryRecoverable = true) ?: continue
            if (work.decision.isUrgentFastTrack || !prefs.config.value.batchAnalysisEnabled) {
                continuing = dispatch(listOf(work))
            } else {
                normal.add(work)
                if (normal.size == 5) {
                    continuing = dispatch(normal)
                    normal.clear()
                }
            }
            if (!continuing) break
        }
        if (continuing && normal.isNotEmpty()) dispatch(normal)
        if (recovered > 0) repo.recordEvent(AI_RECOVERY_RETRY, "已重试消息分析", detail = "数量 $recovered")
        recovered
    }

    private suspend fun prepare(id: Long, force: Boolean, allowRetryRecoverable: Boolean = false): Work? {
        val item = repo.findMessageWithAnalysis(id) ?: return null
        val previous = item.analysis
        if (!force && previous != null) {
            val recoverable = previous.status == PENDING.name || previous.status == FAILED.name ||
                (previous.status == LOCAL_FALLBACK.name && previous.errorMessage in transientErrors)
            if (!allowRetryRecoverable || !recoverable) return null
        }
        val message = item.message.normalized()
        val now = System.currentTimeMillis()
        val fingerprint = item.message.dedupeFingerprint
        val base = MessageAnalysisEntity(id, fingerprint, PENDING.name, now,
            alertNotifiedAtMillis = item.analysis?.alertNotifiedAtMillis)
        val noise = prefs.groupNoise.value
        val context = repo.filterContext(prefs.policy.value, if (force) noise.copy(enabled = false) else noise)
        val decision = MessageFilterEngine.evaluate(message, context)
        if (!decision.sendToAi && decision.filteredAsGroupNoise) {
            persist(item, base.copy(status = LOCAL_FILTERED.name, priority = PriorityLevel.P3.name,
                reason = decision.skipReason, isFallback = true))
            return null
        }
        if (!decision.sendToAi) {
            repo.upsertAnalysis(base.copy(status = SKIPPED.name, reason = decision.skipReason))
            LivePipelineState.show(LiveStage.DONE, message.sourceType.name, "已跳过")
            repo.recordEvent(AI_SKIPPED, "已跳过分析", detail = decision.skipReason)
            return null
        }
        if (!force) {
            val hit = repo.findCachedAnalysis(fingerprint, now - day)
            if (hit != null) {
                persist(item, hit.copy(messageId = id, status = CACHE_HIT.name, fromCache = true,
                    createdAtMillis = now, promptTokens = 0, completionTokens = 0, estimatedCostUsd = 0.0,
                    deadline = hit.deadline?.takeIf { message.body.orEmpty().contains(it) },
                    alertNotifiedAtMillis = base.alertNotifiedAtMillis))
                return null
            }
        }
        return Work(item, decision, base)
    }

    private suspend fun recentContext(message: CapturedMessageEntity, rules: FilterContext): List<ConversationContextItem> {
        val label = message.conversationLabel?.takeIf { it.isNotBlank() } ?: return emptyList()
        return repo.findRecentConversationMessages(message.sourceType, label, message.id,
            message.receivedAtMillis - 300_000L).asReversed().mapNotNull { prior ->
            if (prior.chatType != message.chatType || prior.packageName != message.packageName ||
                !MessageFilterEngine.evaluate(prior.normalized(), rules).sendToAi) return@mapNotNull null
            ConversationContextItem(prior.body?.take(120) ?: return@mapNotNull null,
                !prior.sender.isNullOrBlank() && prior.sender == message.sender)
        }
    }

    // True when a transient outage interrupted this dispatch.
    private suspend fun process(work: List<Work>, batch: Boolean): Boolean {
        val config = prefs.config.value
        val hints = repo.recentCorrectionHints(8)
        val profile = prefs.userStatusProfile.value.takeIf { prefs.useProfileInAi.value && it.isNotBlank() }
        val rules = if (config.enabled) repo.filterContext(prefs.policy.value, prefs.groupNoise.value) else null
        val requests = work.map {
            BatchAnalysisItem(it.base.messageId, AiAnalysisRequest(it.item.message.normalized(),
                it.decision.matchedKeywords, profile, hints,
                if (rules != null) recentContext(it.item.message, rules) else emptyList()))
        }
        LivePipelineState.show(LiveStage.ANALYZING, work.first().item.message.sourceType, "判断优先级")
        val key = if (config.enabled) vault.getApiKey(config.baseUrl) else null
        val today = LocalDate.now().toString()
        val blocked = repo.blockReason(config, key, today)
        var error: String? = null
        val remote = if (blocked == null && key != null) {
            try {
                val result = if (batch) analyzer.analyzeBatch(config, key, requests) else {
                    val single = requests.single()
                    val analysis = analyzer.analyze(config, key, single.request)
                    BatchAnalysisResult(mapOf(single.messageId to analysis), analysis.promptTokens,
                        analysis.completionTokens, analysis.estimatedCostUsd)
                }
                // Charge the complete request before considering any escalation, including partial batches.
                val partial = result.results.size != requests.size
                repo.logCall(today, if (batch) AI_BATCH_ANALYZED.name else ANALYZED.name, partial,
                    result.promptTokens, result.completionTokens, result.estimatedCostUsd)
                if (batch) repo.recordEvent(AI_BATCH_ANALYZED, "批量分析完成",
                    detail = "${result.results.size}/${requests.size}")
                result.results
            } catch (e: AiException) {
                error = e.error.name
                repo.logFailedCall(today, e)
                repo.recordEvent(AI_ERROR, "AI 请求失败", detail = error)
                emptyMap()
            }
        } else emptyMap()

        for ((index, job) in work.withIndex()) {
            val request = requests[index].request
            val primary = remote[job.base.messageId]
            val extra = if (primary != null && key != null && config.shouldEscalate(primary, request.matchedKeywords)) {
                escalate(config, key, request, job.item.message)
            } else null
            val failure = if (primary == null && blocked == null) error ?: AiError.INVALID_RESPONSE.name else null
            val reason = blocked ?: failure.orEmpty()
            val result = extra ?: primary ?: if (config.fallbackToLocalOnLimitOrError) {
                MessageFilterEngine.localFallbackAnalysis(request.message, request.matchedKeywords, reason, hints)
            } else null
            val model = if (extra == null) config.model else config.escalationModel
            val entity = if (result == null) {
                job.base.copy(status = if (failure == null) SKIPPED.name else FAILED.name,
                    reason = reason, errorMessage = failure)
            } else with(result) {
                job.base.copy(status = if (isFallback) LOCAL_FALLBACK.name else ANALYZED.name,
                    priority = priority.name, summary = summary, reason = this.reason, actionRequired = actionRequired,
                    suggestedAction = suggestedAction, deadline = deadline, originalQuote = originalQuote,
                    confidence = confidence, modelName = model.takeUnless { isFallback },
                    promptTokens = promptTokens, completionTokens = completionTokens, estimatedCostUsd = estimatedCostUsd,
                    isFallback = isFallback, errorMessage = failure)
            }
            persist(job.item, entity)
        }
        if (error !in transientErrors) return false
        onScheduleRecovery()
        return true
    }

    private suspend fun escalate(config: AiConfig, key: String, request: AiAnalysisRequest,
        message: CapturedMessageEntity): AiAnalysisResult? {
        val today = LocalDate.now().toString()
        if (prefs.config.value != config || repo.blockReason(config, key, today) != null) return null
        val rules = repo.filterContext(prefs.policy.value, prefs.groupNoise.value)
        val decision = MessageFilterEngine.evaluate(request.message, rules)
        if (!decision.sendToAi) return null
        // A sender may have been blocked while the first provider request was in flight.
        val checked = request.copy(recentContext = recentContext(message, rules), matchedKeywords = decision.matchedKeywords,
            userProfile = prefs.userStatusProfile.value.takeIf { prefs.useProfileInAi.value && it.isNotBlank() })
        return try {
            val result = analyzer.analyze(config.copy(model = config.escalationModel), key, checked)
            repo.logCall(today, AI_ESCALATED.name, false, result.promptTokens, result.completionTokens, result.estimatedCostUsd)
            repo.recordEvent(AI_ESCALATED, "已使用进阶模型复核", detail = result.priority.name)
            result
        } catch (e: AiException) {
            repo.logFailedCall(today, e)
            if (e.error.name in transientErrors) onScheduleRecovery()
            repo.recordEvent(AI_ERROR, "进阶模型复核失败，保留原结果", detail = e.error.name)
            null
        }
    }

    private suspend fun persist(item: MessageWithAnalysis, entity: MessageAnalysisEntity) {
        if (entity.status != ANALYZED.name) {
            repo.insertUsageLog(AiUsageLogEntity(createdAtMillis = entity.createdAtMillis,
                dayKey = LocalDate.now().toString(), status = entity.status, called = false, error = false))
        }
        repo.upsertAnalysis(entity)
        if (entity.status == LOCAL_FILTERED.name) {
            LivePipelineState.show(LiveStage.DONE, item.message.sourceType, "已滤噪")
            repo.recordEvent(AI_SKIPPED, "已过滤群聊注水", detail = entity.reason)
            return
        }
        repo.syncTodoAndLog(item, entity)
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
        if (prefs.dnd.value.shouldSuppressAlert(PriorityLevel.valueOf(requireNotNull(entity.priority)), minuteNow())) {
            repo.recordEvent(ALERT_SUPPRESSED_DND, "勿扰时段已静音消息提醒", detail = entity.priority)
            return
        }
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

internal fun minuteNow(): Int = LocalTime.now().toSecondOfDay() / 60

internal fun AiConfig.shouldEscalate(result: AiAnalysisResult, keywords: List<String>) =
    escalationModel.isNotBlank() && escalationModel != model && !result.isFallback &&
        result.confidence < escalationConfidenceThreshold &&
        (result.priority == PriorityLevel.P0 || result.priority == PriorityLevel.P1 || keywords.isNotEmpty())

internal suspend fun InboxRepository.blockReason(config: AiConfig, key: String?, day: String): String? {
    if (!config.enabled) return "AI 未启用"
    if (key.isNullOrBlank() || key.any { it.code !in 33..126 }) return "密钥不可用"
    val usage = getTodayUsage(day)
    return when {
        usage.todayCalls >= config.dailyCallLimit -> "已达每日调用上限"
        usage.todayCostUsd >= config.dailyBudgetUsd -> "已达每日预算"
        else -> null
    }
}

internal suspend fun InboxRepository.logFailedCall(day: String, failure: AiException) =
    logCall(day, FAILED.name, true, failure.promptTokens, failure.completionTokens, failure.estimatedCostUsd)

internal suspend fun InboxRepository.logCall(day: String, status: String, error: Boolean,
    input: Long = 0, output: Long = 0, cost: Double = 0.0) =
    insertUsageLog(AiUsageLogEntity(createdAtMillis = System.currentTimeMillis(), dayKey = day, status = status,
        called = true, error = error, promptTokens = input, completionTokens = output, estimatedCostUsd = cost))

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
