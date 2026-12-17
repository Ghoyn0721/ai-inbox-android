package com.aiinbox.assistant

import android.os.Bundle
import android.content.Intent
import com.aiinbox.assistant.notification.PriorityAlertNotifier.Companion.EXTRA_OPEN_MESSAGE_ID
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    private var pendingMessage by mutableStateOf<Long?>(null)

    private fun handleIntent(intent: Intent) {
        pendingMessage = intent.getLongExtra(EXTRA_OPEN_MESSAGE_ID, -1L).takeIf { it > 0 }
        intent.removeExtra(EXTRA_OPEN_MESSAGE_ID)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent {
            val scheme = if (isSystemInDarkTheme()) darkColorScheme(
                primary = Color(0xFFACCEE3), onPrimary = Color(0xFF112F42),
                secondaryContainer = Color(0xFF364B59), onSecondaryContainer = Color(0xFFDBEBF5),
                background = Color(0xFF101418), surface = Color(0xFF151A1F),
                surfaceContainer = Color(0xFF1D242A), surfaceVariant = Color(0xFF25303A),
                onSurfaceVariant = Color(0xFFBCC7D0)
            ) else lightColorScheme(
                primary = Color(0xFF355C72), onPrimary = Color.White,
                secondaryContainer = Color(0xFFDCEAF2), onSecondaryContainer = Color(0xFF223B49),
                background = Color(0xFFF4F6F8), surface = Color.White,
                surfaceContainer = Color(0xFFEDF1F4), surfaceVariant = Color(0xFFE9EFF3),
                onSurfaceVariant = Color(0xFF4A5A65)
            )
            MaterialTheme(colorScheme = scheme) { Inbox(pendingMessage, { pendingMessage = null }) }
        }
    }
}

private val formatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
internal fun time(ms: Long?) = ms?.let {
    formatter.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
} ?: "暂无"

internal fun RuntimeSnapshot.label() = when (connectionStatus) {
    ConnectionStatus.CONNECTED -> "已连接"
    ConnectionStatus.DISCONNECTED -> "已断开"
    ConnectionStatus.UNKNOWN -> "等待连接"
}

@Composable
private fun Inbox(pending: Long?, consumed: () -> Unit, vm: UiViewModel = viewModel()) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("消息" to Icons.Default.Email, "规则" to Icons.AutoMirrored.Filled.List,
        "设置" to Icons.Default.Settings, "状态" to Icons.Default.Info)
    LaunchedEffect(pending) {
        pending?.let {
            tab = 0
            vm.selected.value = it
            consumed()
        }
    }
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val runtime by ListenerRuntimeState.snapshot.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }
    LaunchedEffect(vm) {
        vm.feedback.collect { event ->
            when (event) {
                is Feedback.Notice -> snackbar.showSnackbar(event.text)
                is Feedback.Share -> if (runCatching { context.startActivity(event.intent) }.isFailure) {
                    snackbar.showSnackbar("无法打开分享面板")
                }
            }
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, pair ->
                    NavigationBarItem(selected = tab == index, onClick = { tab = index },
                        icon = { Icon(pair.second, null) }, label = { Text(pair.first) })
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(tabs[tab].first, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (tab == 0) {
                    val ok = permissions.access && runtime.connectionStatus == ConnectionStatus.CONNECTED
                    Surface(onClick = { tab = 3 }, shape = MaterialTheme.shapes.large,
                        color = if (ok) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer) {
                        Text(if (permissions.access) "已授权 · ${runtime.label()}" else "未授权 · 前往状态",
                            Modifier.padding(horizontal = 12.dp, vertical = 7.dp), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            when (tab) {
                0 -> Messages(vm)
                1 -> RulesScreen(vm)
                2 -> SettingsScreen(vm)
                else -> Status(vm, permissions, runtime)
            }
        }
    }
}

@Composable
internal fun Panel(block: @Composable ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = block)
    }
}

@Composable
internal fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun Logs(vm: UiViewModel) {
    val stats by vm.stats.collectAsStateWithLifecycle()
    val events by vm.events.collectAsStateWithLifecycle()
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Panel {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    listOf("已捕获" to stats.totalCount, "已去重" to stats.totalDuplicates,
                        "不完整" to stats.incompleteCount).forEach { (name, value) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(value.toString(), style = MaterialTheme.typography.titleLarge)
                            Caption(name)
                        }
                    }
                }
            }
        }
        if (events.isEmpty()) item { Caption("暂无监听事件") }
        items(events, key = { it.id }) { e ->
            Panel {
                Caption("${time(e.createdAtMillis)}  ·  ${e.eventType}")
                Text(e.summary)
                e.packageName?.let { Caption(it) }
                e.detail?.let { Caption(it) }
            }
        }
    }
}
