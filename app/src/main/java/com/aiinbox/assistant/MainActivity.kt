package com.aiinbox.assistant

import android.os.Bundle
import android.content.Intent
import com.aiinbox.assistant.notification.PriorityAlertNotifier.Companion.EXTRA_OPEN_MESSAGE_ID
import com.aiinbox.assistant.notification.PriorityAlertNotifier.Companion.EXTRA_OPEN_TAB
import com.aiinbox.assistant.notification.PriorityAlertNotifier.Companion.EXTRA_OPEN_TODO_ID
import com.aiinbox.assistant.notification.PriorityAlertNotifier.Companion.TAB_BRIEFING
import com.aiinbox.assistant.notification.PriorityAlertNotifier.Companion.TAB_TODO
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class NotificationDestination(val tab: Int, val messageId: Long? = null, val todoId: Long? = null) {
    companion object {
        fun fromExtras(messageId: Long, tab: String?, todoId: Long) = when {
            messageId > 0 -> NotificationDestination(1, messageId = messageId)
            tab == TAB_BRIEFING -> NotificationDestination(0)
            tab == TAB_TODO -> NotificationDestination(2, todoId = todoId.takeIf { it > 0 })
            else -> null
        }
    }
}

class MainActivity : ComponentActivity() {
    private var pending by mutableStateOf<NotificationDestination?>(null)

    private fun handleIntent(intent: Intent) {
        pending = NotificationDestination.fromExtras(intent.getLongExtra(EXTRA_OPEN_MESSAGE_ID, -1L),
            intent.getStringExtra(EXTRA_OPEN_TAB), intent.getLongExtra(EXTRA_OPEN_TODO_ID, -1L))
        intent.removeExtra(EXTRA_OPEN_MESSAGE_ID)
        intent.removeExtra(EXTRA_OPEN_TAB)
        intent.removeExtra(EXTRA_OPEN_TODO_ID)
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
                    Inbox(pending, { pending = null })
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

@Composable
private fun Inbox(pending: NotificationDestination?, consumed: () -> Unit, vm: UiViewModel = viewModel()) {
    val completed by vm.ai.onboardingCompleted.collectAsStateWithLifecycle()
    // Latch the initial permission state so returning from Settings does not dismiss step one.
    var showSetup by rememberSaveable { mutableStateOf(!completed && !vm.permissions.value.access) }
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var routeKey by rememberSaveable { mutableStateOf(ManageRoute.Root.key) }
    val route = ManageRoute.fromKey(routeKey)
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    fun manage(destination: ManageRoute) {
        routeKey = destination.key
        tab = 3
        scope.launch { drawerState.close() }
    }
    fun openMessage(id: Long) {
        vm.selectedTodoId.value = null
        vm.selected.value = id
        tab = 1
    }
    val tabs = listOf("简报" to Icons.Default.Home, "消息" to Icons.Default.Email,
        "待办" to Icons.Default.CheckCircle, "管理" to Icons.Default.Settings)
    var briefingVisit by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(pending) {
        pending?.let {
            tab = it.tab
            if (tab == 0) briefingVisit++
            routeKey = route.reset().key
            vm.selected.value = it.messageId
            vm.selectedTodoId.value = it.todoId
            drawerState.snapTo(DrawerValue.Closed)
            consumed()
        }
    }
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
    if (showSetup && !completed) {
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                OnboardingScreen(vm) {
                    showSetup = false
                    vm.ai.setOnboardingCompleted(true)
                }
            }
        }
        return
    }
    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = tab == 1,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.width(304.dp), drawerContainerColor = MaterialTheme.colorScheme.surface) {
                MessageFolders(vm, close = { scope.launch { drawerState.close() } }, manage = ::manage)
            }
        }
    ) {
        BackHandler(enabled = drawerState.isOpen || (tab == 3 && route != ManageRoute.Root)) {
            if (drawerState.isOpen) scope.launch { drawerState.close() }
            else routeKey = route.pop().key
        }
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (tab != 3 || route == ManageRoute.Root) {
                    Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                            tabs.forEachIndexed { index, (label, icon) ->
                                NavigationBarItem(selected = tab == index, onClick = {
                                    if (index == 3) routeKey = route.reset().key
                                    tab = index
                                }, icon = { Icon(icon, null) }, label = { Text(label) })
                            }
                        }
                    }
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                when (tab) {
                    0 -> key(briefingVisit) {
                        BriefingScreen(vm, openMessage = ::openMessage, openTodos = { tab = 2 },
                            openStatus = { manage(ManageRoute.StatusOverview) })
                    }
                    1 -> Messages(vm, openDrawer = { scope.launch { drawerState.open() } },
                        openStatus = { manage(ManageRoute.StatusOverview) })
                    2 -> TodosScreen(vm, openMessage = ::openMessage)
                    3 -> ManageHost(vm, route, onBack = { routeKey = route.pop().key },
                        open = { routeKey = route.push(it).key })
                }
            }
        }
    }
}

@Composable
private fun ManageHost(vm: UiViewModel, route: ManageRoute, onBack: () -> Unit, open: (ManageRoute) -> Unit) {
    val rootScroll = rememberScrollState()
    val statusScroll = rememberScrollState()
    val alertsScroll = rememberScrollState()
    AnimatedContent(route, transitionSpec = {
        val forward = targetState.parent == initialState
        (fadeIn(tween(180)) + slideInHorizontally(tween(180)) { if (forward) it / 10 else -it / 10 })
            .togetherWith(fadeOut(tween(100)))
    }, label = "管理目录") { page ->
        Column(Modifier.fillMaxSize()) {
            if (page != ManageRoute.Root && page != ManageRoute.SetupGuide) SubPageHeader(page, onBack)
            when (page) {
                ManageRoute.SetupGuide -> OnboardingScreen(vm) {
                    vm.ai.setOnboardingCompleted(true)
                    onBack()
                }
                ManageRoute.Root -> ManageRootScreen(vm, rootScroll, open)
                ManageRoute.EventLogs -> EventLogs(vm)
                ManageRoute.Corrections -> Corrections(vm)
                else -> Column(Modifier.fillMaxWidth().verticalScroll(when (page) {
                    ManageRoute.StatusOverview -> statusScroll
                    ManageRoute.AlertsHub -> alertsScroll
                    else -> rememberScrollState()
                })
                    .padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    when (page) {
                        ManageRoute.AccountSync -> AccountSyncScreen(vm)
                        ManageRoute.AiModel -> AiModel(vm)
                        ManageRoute.AiBudget -> AiBudget(vm)
                        ManageRoute.BatchAndEscalation -> BatchAndEscalation(vm)
                        ManageRoute.BriefingAndDnd -> BriefingAndDnd(vm)
                        ManageRoute.TodoReminderSettings -> TodoReminderSettings(vm)
                        ManageRoute.ProfileAndKeywords -> ProfileAndKeywords(vm, open)
                        ManageRoute.ProfileEditor -> ProfileEditor(vm)
                        ManageRoute.KeywordList -> KeywordList(vm)
                        ManageRoute.Sources -> Sources(vm)
                        ManageRoute.RulesHub -> RulesHub(vm, open)
                        ManageRoute.ChatRulesList -> ChatRulesList(vm)
                        ManageRoute.GroupNoiseFilter -> GroupNoiseFilter(vm)
                        ManageRoute.RecentChats -> RecentChats(vm)
                        ManageRoute.AlertsHub -> AlertsHub(vm, open)
                        is ManageRoute.AlertChannelDetail -> AlertChannelDetail(vm, page.priority)
                        ManageRoute.Appearance -> Appearance(vm)
                        ManageRoute.StatusOverview -> StatusOverview(vm, open)
                        ManageRoute.DiagnosticsExport -> DiagnosticsExport(vm)
                        ManageRoute.Storage -> Storage(vm)
                        ManageRoute.Root, ManageRoute.SetupGuide, ManageRoute.EventLogs, ManageRoute.Corrections -> Unit
                    }
                }
            }
        }
    }
}

@Composable
internal fun Panel(block: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 0.dp, shadowElevation = 0.dp) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = block)
    }
}

@Composable
internal fun FlatSectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun <T> FlatSegments(options: List<Pair<T, String>>, current: T?, select: (T) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().selectableGroup().background(colors.surfaceContainerLow, RoundedCornerShape(10.dp))
        .padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
        options.forEach { (value, label) ->
            val active = current == value
            Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                .background(if (active) colors.primaryContainer else Color.Transparent)
                .selectable(active, role = Role.RadioButton, onClick = { select(value) })
                .heightIn(min = 56.dp).padding(4.dp), contentAlignment = Alignment.Center) {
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
