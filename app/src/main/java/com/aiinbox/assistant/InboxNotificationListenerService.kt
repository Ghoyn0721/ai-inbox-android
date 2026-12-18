package com.aiinbox.assistant

import android.content.*
import android.os.SystemClock
import android.service.notification.*
import com.aiinbox.assistant.analysis.LivePipelineState
import com.aiinbox.assistant.analysis.LiveStage
import com.aiinbox.core.contract.SourceType
import com.aiinbox.assistant.notification.PriorityAlertNotifier
import com.aiinbox.assistant.work.WorkflowScheduler
import com.aiinbox.core.contract.ListenerEventType.*
import com.aiinbox.core.contract.ParseOptions
import java.lang.ref.WeakReference
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*

enum class ConnectionStatus { UNKNOWN, CONNECTED, DISCONNECTED }

data class RuntimeSnapshot(
    val connectionStatus: ConnectionStatus = ConnectionStatus.UNKNOWN,
    val lastConnectedAtMillis: Long? = null,
    val lastDisconnectedAtMillis: Long? = null,
    val lastEventAtMillis: Long? = null,
    val lastErrorSummary: String? = null
)

object ListenerRuntimeState {
    private val state = MutableStateFlow(RuntimeSnapshot())
    val snapshot = state.asStateFlow()
    private var reference = WeakReference<InboxNotificationListenerService>(null)
    private var lastRequest: Long? = null

    fun connected(service: InboxNotificationListenerService) {
        reference = WeakReference(service)
        val now = System.currentTimeMillis()
        state.update { it.copy(connectionStatus = ConnectionStatus.CONNECTED,
            lastConnectedAtMillis = now, lastEventAtMillis = now) }
    }

    fun disconnected(service: InboxNotificationListenerService): Boolean {
        if (reference.get() != null && reference.get() !== service) return false
        reference.clear()
        val now = System.currentTimeMillis()
        state.update { it.copy(connectionStatus = ConnectionStatus.DISCONNECTED,
            lastDisconnectedAtMillis = now, lastEventAtMillis = now) }
        return true
    }

    fun event() = state.update { it.copy(lastEventAtMillis = System.currentTimeMillis()) }
    fun error(summary: String) = state.update {
        it.copy(lastEventAtMillis = System.currentTimeMillis(), lastErrorSummary = summary)
    }

    @Synchronized fun request(
        context: Context,
        container: AppContainer,
        boot: Boolean = false,
        onEventJob: (Job) -> Unit = {}
    ): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (!NotificationAccessHelper.isNotificationListenerEnabled(context) ||
            lastRequest?.let { now - it < 10_000 } == true) return false
        lastRequest = now
        val success = NotificationAccessHelper.requestRebind(context).isSuccess
        if (!success) error("重连请求失败")
        val eventJob = container.submit {
            if (success) recordEvent(if (boot) BOOT_REBIND else REBIND_REQUESTED, "已向系统请求重连")
            else recordEvent(ERROR, "重连请求失败")
        }
        onEventJob(eventJob)
        return success
    }

    fun sync() = reference.get()?.syncActiveNotifications() ?: false
}

class InboxNotificationListenerService : NotificationListenerService() {
    private val container get() = (application as AiInboxApplication).container
    private val runtime = ListenerRuntimeState

    override fun onListenerConnected() {
        runtime.connected(this)
        container.submit { recordEvent(CONNECTED, "监听服务已连接") }
    }

    override fun onListenerDisconnected() {
        if (!runtime.disconnected(this)) return
        container.submit { recordEvent(DISCONNECTED, "监听服务已断开") }
        runtime.request(this, container)
    }

    override fun onDestroy() {
        runtime.disconnected(this)
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) capture(sbn)
    }

    private fun capture(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName == packageName && PriorityAlertNotifier.isAlertChannel(sbn.notification.channelId)) return false
        val settings = container.prefs.settings.value
        if (!settings.accepts(sbn.packageName, packageName)) return false
        return try {
            val snapshot = SnapshotExtractor.read(sbn, settings.includeRawExtrasInDiagnostics)
            val options = ParseOptions(settings.ignoreOngoing, settings.ignoreGroupSummary,
                packageName.takeIf { settings.captureSelfTest })
            runtime.event()
            val source = SourceType.fromPackageName(snapshot.packageName, packageName).name
            container.submit {
                ingestSnapshot(snapshot, options).insertedMessageIds.forEach { id ->
                    LivePipelineState.show(LiveStage.CAPTURING, source, "新消息已入库")
                    container.submit { container.coordinator.reanalyzeMessage(id, forceBypassCache = false) }
                }
            }
            true
        } catch (_: Exception) {
            failure("通知字段读取失败")
        }
    }

    private fun failure(summary: String): Boolean {
        runtime.error(summary)
        container.submit { recordEvent(ERROR, summary) }
        return false
    }

    fun syncActiveNotifications(): Boolean {
        if (runtime.snapshot.value.connectionStatus != ConnectionStatus.CONNECTED) return false
        return try {
            val count = activeNotifications.orEmpty().count { capture(it) }
            container.submit { recordEvent(ACTIVE_SYNC, "当前通知栏已提交处理", detail = "数量 $count") }
            true
        } catch (_: Exception) {
            failure("当前通知栏读取失败")
        }
    }
}

class BootRebindReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        var eventJob: Job? = null
        try {
            val container = (context.applicationContext as AiInboxApplication).container
            WorkflowScheduler.scheduleAll(context, container.ai)
            ListenerRuntimeState.request(context, container, boot = true) { eventJob = it }
        } finally {
            // 请求失败也可能需要异步写入 ERROR。仅在未启动任务时立即结束广播。
            eventJob?.invokeOnCompletion { pending.finish() } ?: pending.finish()
        }
    }
}
