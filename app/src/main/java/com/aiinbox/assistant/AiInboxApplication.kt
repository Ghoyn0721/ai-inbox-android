package com.aiinbox.assistant

import android.app.Application
import android.content.Context
import com.aiinbox.assistant.analysis.AnalysisCoordinator
import com.aiinbox.assistant.notification.PriorityAlertNotifier
import com.aiinbox.assistant.security.ApiKeyVault
import com.aiinbox.assistant.work.DailyBriefingManager
import com.aiinbox.assistant.work.TodoReminderRunner
import com.aiinbox.assistant.work.WorkflowScheduler
import com.aiinbox.core.ai.OpenAiCompatibleAnalyzer
import com.aiinbox.core.contract.*
import com.aiinbox.core.database.InboxRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex

class AiInboxApplication : Application() {
    val container by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        WorkflowScheduler.scheduleAll(this, container.ai)
        container.submit { container.coordinator.runRetentionCleanupIfNeeded() }
    }
}

class AppContainer(context: Context) {
    val prefs = ListenerPreferences(context)
    val repository = InboxRepository(context)
    val ai = AiPreferences(context)
    val vault = ApiKeyVault(context)
    val analyzer = OpenAiCompatibleAnalyzer()
    val notifier = PriorityAlertNotifier(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Mutex()
    val coordinator = AnalysisCoordinator(repository, ai, vault, analyzer, notifier, scope, gate)
    val briefingManager = DailyBriefingManager(repository, ai, vault, analyzer, notifier, gate)
    val todoReminderRunner = TodoReminderRunner(repository, ai, notifier, gate)

    fun submit(block: suspend InboxRepository.() -> Unit) = scope.launch {
        try {
            repository.block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ListenerRuntimeState.error("本地记录操作失败")
        }
    }
}

data class ListenerSettings(
    val captureWeChat: Boolean = true,
    val captureWeCom: Boolean = true,
    val captureSelfTest: Boolean = false,
    val ignoreOngoing: Boolean = true,
    val ignoreGroupSummary: Boolean = true,
    val includeRawExtrasInDiagnostics: Boolean = false,
    val captureQq: Boolean = true,
    val captureQqMail: Boolean = true,
    val captureGmail: Boolean = true
) {
    fun accepts(pkg: String, self: String) = when (SourceType.fromPackageName(pkg, self)) {
        SourceType.WECHAT -> captureWeChat
        SourceType.WECOM -> captureWeCom
        SourceType.QQ -> captureQq
        SourceType.QQ_MAIL -> captureQqMail
        SourceType.GMAIL -> captureGmail
        SourceType.SELF_TEST -> captureSelfTest
        else -> false
    }
}

class ListenerPreferences(context: Context) {
    private val store = context.getSharedPreferences("listener", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(ListenerSettings(
        store.getBoolean("wechat", true), store.getBoolean("wecom", true),
        store.getBoolean("self", false), store.getBoolean("ongoing", true),
        store.getBoolean("summary", true), store.getBoolean("preview", false),
        captureQq = store.getBoolean("qq", true),
        captureQqMail = store.getBoolean("qq_mail", true),
        captureGmail = store.getBoolean("gmail", true)
    ))
    val settings = current.asStateFlow()

    fun save(value: ListenerSettings) {
        current.value = value
        store.edit().putBoolean("wechat", value.captureWeChat).putBoolean("wecom", value.captureWeCom)
            .putBoolean("qq", value.captureQq).putBoolean("qq_mail", value.captureQqMail)
            .putBoolean("gmail", value.captureGmail)
            .putBoolean("self", value.captureSelfTest).putBoolean("ongoing", value.ignoreOngoing)
            .putBoolean("summary", value.ignoreGroupSummary)
            .putBoolean("preview", value.includeRawExtrasInDiagnostics).apply()
    }
}
