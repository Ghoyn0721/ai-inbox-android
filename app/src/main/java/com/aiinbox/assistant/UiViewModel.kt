package com.aiinbox.assistant

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aiinbox.core.contract.ListenerEventType
import com.aiinbox.core.database.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

enum class Filter(val label: String, val source: String? = null) {
    ALL("全部"), WECHAT("微信", "WECHAT"), WECOM("企业微信", "WECOM"),
    SELF("自测", "SELF_TEST"), INCOMPLETE("不完整/异常")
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
    val filter = MutableStateFlow(Filter.ALL)
    val query = MutableStateFlow("")
    val messages = combine(filter, query) { f, q -> f to q }.flatMapLatest { (f, q) ->
        repo.observeMessages(f.source, f == Filter.INCOMPLETE, q)
    }.stateIn(viewModelScope, started, emptyList())
    val busy = MutableStateFlow(false)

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

    fun test() = runAction {
        SelfTestNotificationHelper.post(getApplication())
        notice("已发送 5 次，请在消息页筛选自测")
    }

    fun clear() = runAction {
        withContext(Dispatchers.IO) {
            repo.clearAll()
            DiagnosticExporter.clearCache(getApplication())
        }
        query.value = ""
        notice("消息、历史日志和报告缓存已清空")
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
