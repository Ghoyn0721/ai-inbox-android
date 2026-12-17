package com.aiinbox.assistant

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aiinbox.core.ai.OpenAiCompatibleAnalyzer
import com.aiinbox.core.contract.*
import java.time.LocalDate
import com.aiinbox.core.database.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

enum class PriorityFilter(val priority: String? = null) {
    ALL, P0("P0"), P1("P1"), P2("P2"), P3("P3"), PENDING;

    fun count(counts: PriorityCounts) = when (this) {
        ALL -> counts.allCount
        P0 -> counts.p0Count
        P1 -> counts.p1Count
        P2 -> counts.p2Count
        P3 -> counts.p3Count
        PENDING -> counts.pendingOrIncompleteCount
    }
}

enum class SourceFilter {
    ALL, WECHAT, WECOM, QQ, QQ_MAIL, GMAIL, SELF_TEST;

    val source get() = name.takeUnless { this == ALL }
    val label get() = source?.let(::sourceName) ?: "全部来源"
}

sealed interface Feedback {
    data class Notice(val text: String) : Feedback
    data class Share(val intent: Intent) : Feedback
}

@OptIn(ExperimentalCoroutinesApi::class)
class UiViewModel(app: Application) : AndroidViewModel(app) {
    private val container = (app as AiInboxApplication).container
    private val repo = container.repository
    private val started = SharingStarted.WhileSubscribed(5_000)
    private val output = Channel<Feedback>(Channel.BUFFERED)
    val feedback = output.receiveAsFlow()
    val permissions = MutableStateFlow(NotificationAccessHelper.read(app))
    val settings = container.prefs.settings
    val stats = repo.observeStats().stateIn(viewModelScope, started, MessageStats())
    val events = repo.observeEvents().stateIn(viewModelScope, started, emptyList())
    val priorityFilter = MutableStateFlow(PriorityFilter.ALL)
    val sourceFilter = MutableStateFlow(SourceFilter.ALL)
    val groupByPriority = MutableStateFlow(false)
    val priorityCounts = sourceFilter.flatMapLatest { repo.observePriorityCounts(it.source) }
        .stateIn(viewModelScope, started, PriorityCounts())
    val query = MutableStateFlow("")
    val messages = combine(priorityFilter, sourceFilter, query) { priority, source, text ->
        Triple(priority, source, text.trim().ifEmpty { null })
    }.flatMapLatest { (priority, source, text) ->
        repo.observeMessagesWithAnalysis(source.source, priority.priority, priority == PriorityFilter.PENDING, text)
    }.stateIn(viewModelScope, started, emptyList())
    val busy = MutableStateFlow(false)
    val ai = container.ai
    val keyStatus = MutableStateFlow(container.vault.maskedPreview())
    val connection = MutableStateFlow<String?>(null)
    val selected = MutableStateFlow<Long?>(null)
    val detail = selected.flatMapLatest { id ->
        if (id == null) flowOf(null) else repo.observeMessage(id).onEach {
            if (it == null && selected.compareAndSet(id, null)) notice("消息已删除或过期")
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val chats = repo.observeChatRules().stateIn(viewModelScope, started, emptyList())
    val keywords = repo.observeKeywordRules().stateIn(viewModelScope, started, emptyList())
    val recent = repo.observeRecentConversations().stateIn(viewModelScope, started, emptyList())
    val usage = flow {
        while (true) {
            emit(LocalDate.now().toString())
            delay(60_000)
        }
    }.distinctUntilChanged().flatMapLatest { repo.observeUsageStats(it) }
        .stateIn(viewModelScope, started, AiUsageStats())

    fun reanalyze(id: Long) = runAction {
        withContext(Dispatchers.IO) { container.coordinator.reanalyzeMessage(id) }
        notice("分析状态已更新")
    }

    fun delete(id: Long) = runAction {
        selected.value = null
        withContext(Dispatchers.IO) { container.coordinator.delete(id) }
        notice("消息已删除")
    }

    fun addRule(value: String, action: RuleAction, target: RuleMatchTarget, source: String?) = runAction {
        if (value.isBlank()) return@runAction
        repo.upsertChatRule(ChatRuleEntity(value = value.trim(), action = action.name, target = target.name, sourceType = source))
        notice(if (action == RuleAction.BLACKLIST) "已加入黑名单" else "已加入白名单")
    }

    fun removeRule(id: Long) = runAction { repo.deleteChatRule(id) }
    fun addKeyword(word: String) = runAction {
        if (word.isNotBlank()) repo.insertKeywords(listOf(KeywordRuleEntity(keyword = word.trim())))
    }
    fun removeKeyword(id: Long) = runAction { repo.deleteKeywordRule(id) }
    fun resetKeywords() = runAction { repo.resetDefaultKeywords() }

    fun cleanup(days: Int? = null) = runAction {
        if (days != null) ai.setRetention(days)
        val count = withContext(Dispatchers.IO) { container.coordinator.runRetentionCleanupIfNeeded(true) }
        notice("已删除 $count 条过期消息")
    }

    fun saveAi(config: AiConfig, secret: String) = runAction {
        val vault = container.vault
        if (runCatching { OpenAiCompatibleAnalyzer.endpoint(config.baseUrl) }.isFailure ||
            config.model.isBlank() || config.model.any { it.isWhitespace() }) {
            notice("请检查 HTTPS 地址和模型名")
            return@runAction
        }
        val old = ai.config.value
        val saved = withContext(Dispatchers.IO) { vault.getApiKey(old.baseUrl) }
        if (listOfNotNull(saved, secret.takeIf { it.isNotBlank() }).any {
                config.model.contains(it) || config.baseUrl.contains(it)
            }) {
            notice("请勿将密钥填入地址或模型名")
            return@runAction
        }
        if (secret.isBlank() && vault.hasApiKey() && old.baseUrl != config.baseUrl) {
            notice("切换地址时请填写新密钥或先清除旧密钥")
            return@runAction
        }
        if (config.enabled && secret.isBlank() && saved == null) {
            notice("请先保存 API Key")
            return@runAction
        }
        if (secret.isNotBlank()) withContext(Dispatchers.IO) { vault.saveApiKey(secret, config.baseUrl) }
        ai.save(config)
        keyStatus.value = vault.maskedPreview()
        connection.value = null
        notice("AI 设置已保存")
    }

    fun clearKey() = runAction {
        ai.save(ai.config.value.copy(enabled = false))
        withContext(Dispatchers.IO) { container.vault.clearApiKey() }
        keyStatus.value = container.vault.maskedPreview()
        connection.value = null
        notice("密钥已清除，AI 已关闭")
    }

    fun probe() = runAction {
        connection.value = "测试中…"
        val config = ai.config.value
        connection.value = withContext(Dispatchers.IO) {
            val key = container.vault.getApiKey(config.baseUrl) ?: return@withContext "请先保存有效密钥"
            container.analyzer.testConnection(config, key).message
        }
    }

    fun refresh() { permissions.value = NotificationAccessHelper.read(getApplication()) }
    fun save(value: ListenerSettings) = container.prefs.save(value)
    fun notice(text: String) { output.trySend(Feedback.Notice(text)) }

    fun rebind() {
        val requested = ListenerRuntimeState.request(getApplication(), container)
        notice(if (requested) "已请求系统重连" else "请检查通知使用权，重连间隔至少 10 秒")
    }

    private fun runAction(block: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice("操作失败，请检查权限、通知渠道或可用空间")
            } finally {
                busy.value = false
            }
        }
    }

    fun testPopup(priority: PriorityLevel) = runAction {
        if (!NotificationAccessHelper.isPostNotificationsGranted(getApplication())) {
            notice("请先在「状态」授权发送通知")
            return@runAction
        }
        val sent = container.notifier.sendTestAlert(priority, ai.config.value.alertVibrate)
        notice(if (sent) "已提交 $priority 测试通知，请核对横幅、提示音和震动"
            else "请开启应用通知和 $priority 通知渠道，可点「$priority 系统横幅/铃声设置」检查")
    }

    fun openChannel(channelId: String) = runAction {
        container.notifier.ensureChannels(ai.config.value.alertVibrate)
        if (!NotificationAccessHelper.channelSettings(getApplication(), channelId)) {
            notice("无法打开渠道设置，请在系统应用信息中检查通知")
        }
    }

    fun test() = runAction {
        SelfTestNotificationHelper.post(getApplication())
        notice("已发送 5 次，请在消息页筛选自测")
    }

    fun clear() = runAction {
        withContext(Dispatchers.IO) {
            container.coordinator.clearAll()
            container.prefs.save(ListenerSettings())
            DiagnosticExporter.clearCache(getApplication())
        }
        keyStatus.value = container.vault.maskedPreview()
        connection.value = null
        query.value = ""
        priorityFilter.value = PriorityFilter.ALL
        sourceFilter.value = SourceFilter.ALL
        groupByPriority.value = false
        notice("数据与密钥已清空，已恢复默认设置")
    }

    fun export(redacted: Boolean = true) = runAction {
        val chooser = withContext(Dispatchers.IO) {
            val intent = DiagnosticExporter.prepare(getApplication(), repo.exportSnapshot(), redacted)
            repo.recordEvent(ListenerEventType.EXPORT, if (redacted) "已生成脱敏报告" else "已生成完整报告")
            intent
        }
        output.send(Feedback.Share(chooser))
    }
}
