package com.aiinbox.assistant.work

import com.aiinbox.assistant.AiPreferences
import com.aiinbox.assistant.analysis.blockReason
import com.aiinbox.assistant.analysis.logCall
import com.aiinbox.assistant.analysis.logFailedCall
import com.aiinbox.assistant.analysis.minuteNow
import com.aiinbox.assistant.notification.PriorityAlertNotifier
import com.aiinbox.assistant.security.ApiKeyVault
import com.aiinbox.core.ai.BriefingCodec
import com.aiinbox.core.contract.*
import com.aiinbox.core.contract.ListenerEventType.*
import com.aiinbox.core.database.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.ZonedDateTime

class DailyBriefingManager(
    private val repo: InboxRepository,
    private val prefs: AiPreferences,
    private val vault: ApiKeyVault,
    private val analyzer: AiAnalyzer,
    private val notifier: PriorityAlertNotifier,
    private val gate: Mutex
) {
    suspend fun generateToday(force: Boolean = true): DailyBriefingEntity = gate.withLock {
        val now = ZonedDateTime.now()
        val millis = now.toInstant().toEpochMilli()
        val day = now.toLocalDate().toString()
        if (!force) repo.findBriefingByDate(day)?.let { return@withLock it }
        val start = now.toLocalDate().atStartOfDay(now.zone).toInstant().toEpochMilli()
        val rows = repo.findMessagesSinceWithAnalysis(start).filter { it.message.receivedAtMillis <= millis }
        val rules = repo.filterContext(prefs.policy.value, prefs.groupNoise.value)
        fun eligible(row: MessageWithAnalysis) = MessageFilterEngine.evaluate(row.message.normalized(), rules).sendToAi
        val allowed = rows.associate { it.message.id to eligible(it) }
        val messages = rows.mapNotNull { (m, a) ->
            if (m.body.isNullOrBlank()) return@mapNotNull null
            val deadline = a?.deadline?.takeIf { m.body.orEmpty().contains(it) }
            BriefingInputItem(m.id, a?.summary ?: m.body.orEmpty().take(160), a?.priority?.let(PriorityLevel::valueOf),
                deadline, DeadlineParser.parseMillis(deadline, m.sourceMessageTimeMillis ?: m.receivedAtMillis),
                allowAi = allowed[m.id] == true)
        }
        val todos = repo.getOpenOrSnoozedSnapshot().map { todo ->
            // A detached auto-todo must not bypass the original conversation's outbound rules.
            val source = todo.sourceMessageId
            val allowAi = if (source == null) todo.isManual else allowed[source]
                ?: (repo.findMessageWithAnalysis(source)?.let(::eligible) == true)
            BriefingTodoItem(todo.id, todo.title, PriorityLevel.valueOf(todo.priority), source,
                todo.deadlineText, todo.deadlineAtMillis, allowAi)
        }
        val stats = BriefingStats(rows.size, rows.count { it.analysis?.priority == "P0" },
            rows.count { it.analysis?.priority == "P1" }, todos.size)
        val config = prefs.config.value
        val key = if (config.enabled) vault.getApiKey(config.baseUrl) else null
        val remote = if (key != null && (messages.any { it.allowAi } || todos.any { it.allowAi }) &&
            repo.blockReason(config, key, day) == null) {
            try {
                analyzer.generateBriefing(config, key, day, messages, todos, stats, millis).also {
                    repo.logCall(day, BRIEFING_GENERATED.name, false, it.promptTokens, it.completionTokens, it.estimatedCostUsd)
                }
            } catch (e: AiException) {
                repo.logFailedCall(day, e)
                repo.recordEvent(AI_ERROR, "简报生成失败，使用本地简报", detail = e.error.name)
                null
            }
        } else null
        val content = remote?.content ?: DailyBriefingGenerator.buildLocal(day, messages, todos, stats, millis)
        val row = DailyBriefingEntity(briefingDate = day, generatedAtMillis = millis, headline = content.headline,
            contentJson = BriefingCodec.encode(content), fromAi = remote?.fromAi == true)
        val saved = row.copy(id = repo.upsertBriefing(row))
        repo.recordEvent(BRIEFING_GENERATED, "每日简报已生成", detail = if (row.fromAi) "AI" else "本地")
        if (prefs.dailyBriefing.value.notifyOnGenerate) {
            if (prefs.dnd.value.shouldSuppressAlert(PriorityLevel.P2, minuteNow())) {
                repo.recordEvent(ALERT_SUPPRESSED_DND, "勿扰时段已静音简报提醒")
            } else if (!runCatching { notifier.sendDailyBriefing(saved) }.getOrDefault(false)) {
                repo.recordEvent(ERROR, "无法发送简报提醒，请检查通知权限与渠道")
            }
        }
        saved
    }
}
