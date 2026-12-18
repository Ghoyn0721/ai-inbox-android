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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.view.WindowCompat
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
            val ai = (application as AiInboxApplication).container.ai
            val preset by ai.themePreset.collectAsStateWithLifecycle()
            val mode by ai.darkMode.collectAsStateWithLifecycle()
            val isDark = when (mode) {
                UiDarkMode.SYSTEM -> isSystemInDarkTheme()
                UiDarkMode.LIGHT -> false
                UiDarkMode.DARK -> true
            }
            val view = LocalView.current
            SideEffect {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !isDark
                    isAppearanceLightNavigationBars = !isDark
                }
            }
            val scheme = remember(preset, isDark) { buildColorScheme(preset, isDark) }
            CompositionLocalProvider(LocalIsDarkTheme provides isDark) {
                MaterialTheme(colorScheme = scheme) {
                    Inbox(pendingMessage, { pendingMessage = null }, preset, mode)
                }
            }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Inbox(
    pending: Long?, consumed: () -> Unit, preset: UiThemePreset, mode: UiDarkMode,
    vm: UiViewModel = viewModel()
) {
    var appearanceOpen by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val query by vm.query.collectAsStateWithLifecycle()
    val searching = searchOpen || query.isNotEmpty()
    fun closeSearch() {
        searchOpen = false
        vm.query.value = ""
    }
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("消息" to Icons.Default.Email, "规则" to Icons.AutoMirrored.Filled.List,
        "设置" to Icons.Default.Settings, "状态" to Icons.Default.Info)
    LaunchedEffect(pending) {
        pending?.let {
            appearanceOpen = false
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
            Column {
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                    tabs.forEachIndexed { index, pair ->
                        NavigationBarItem(selected = tab == index, onClick = { tab = index },
                            icon = { Icon(pair.second, null) }, label = { Text(pair.first) })
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()
            .padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tabs[tab].first, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Row(Modifier.weight(1f).padding(start = 10.dp)) {
                    if (tab == 0) {
                        val enabled by vm.settings.collectAsStateWithLifecycle()
                        val count = listOf(enabled.captureWeChat, enabled.captureWeCom, enabled.captureQq,
                            enabled.captureQqMail, enabled.captureGmail, enabled.captureSelfTest).count { it }
                        ListeningPill(permissions.access, runtime.connectionStatus, count) { tab = 3 }
                    }
                }
                IconButton(onClick = { appearanceOpen = true }) {
                    Box(Modifier.size(20.dp).border(1.dp, MaterialTheme.colorScheme.primary, CircleShape)
                        .padding(3.dp).background(MaterialTheme.colorScheme.primary, CircleShape)
                        .semantics { contentDescription = "切换外观与主题，当前${preset.label}" })
                }
                if (tab == 0) {
                    IconButton(onClick = { if (searching) closeSearch() else searchOpen = true }) {
                        Icon(Icons.Default.Search, if (searching) "关闭搜索" else "搜索消息")
                    }
                }
            }
            when (tab) {
                0 -> Messages(vm, searching, ::closeSearch)
                1 -> RulesScreen(vm)
                2 -> SettingsScreen(vm)
                else -> Status(vm, permissions, runtime)
            }
        }
    }
    if (appearanceOpen) {
        ModalBottomSheet(onDismissRequest = { appearanceOpen = false }, containerColor = MaterialTheme.colorScheme.surface) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("外观与主题", style = MaterialTheme.typography.titleMedium)
                FlatAppearancePicker(preset, mode, vm.ai::setThemePreset, vm.ai::setDarkMode)
            }
        }
    }
}

@Composable
internal fun Panel(block: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp, shadowElevation = 0.dp) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = block)
    }
}

@Composable
internal fun FlatSectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun ExpandHeader(title: String, expanded: Boolean, summary: String? = null, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable(role = Role.Button, onClick = toggle),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            summary?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            if (expanded) "收起" else "展开", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun <T> FlatSegments(options: List<Pair<T, String>>, current: T, select: (T) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().selectableGroup().background(colors.surfaceContainer, RoundedCornerShape(10.dp))
        .padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
        options.forEach { (value, label) ->
            val active = current == value
            Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                .background(if (active) colors.primaryContainer else Color.Transparent)
                .selectable(active, role = Role.RadioButton, onClick = { select(value) })
                .heightIn(min = 36.dp).padding(4.dp), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge,
                    color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
internal fun FlatAppearancePicker(
    preset: UiThemePreset, darkMode: UiDarkMode,
    onPreset: (UiThemePreset) -> Unit, onDarkMode: (UiDarkMode) -> Unit
) {
    FlatSectionLabel("主题色 · ${preset.label}")
    val dark = LocalIsDarkTheme.current
    Row(Modifier.fillMaxWidth().selectableGroup()) {
        UiThemePreset.entries.forEach { option ->
            val selected = option == preset
            val colors = remember(option, dark) { buildColorScheme(option, dark) }
            Box(Modifier.weight(1f).height(48.dp).clip(CircleShape)
                .selectable(selected, role = Role.RadioButton, onClick = { onPreset(option) })
                .semantics { contentDescription = option.label }, contentAlignment = Alignment.Center) {
                val ring = if (selected) Modifier.border(2.dp, colors.primary, CircleShape) else Modifier
                Box(Modifier.size(38.dp).then(ring).padding(5.dp).background(colors.primary, CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (selected) Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = colors.onPrimary)
                }
            }
        }
    }
    FlatSegments(UiDarkMode.entries.map { it to it.label }, darkMode, onDarkMode)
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
