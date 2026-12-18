package com.aiinbox.assistant

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiinbox.assistant.notification.PriorityAlertNotifier
import com.aiinbox.core.contract.*

private val compactPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)

internal val ListenerSettings.enabledSourceCount: Int
    get() = SourceType.entries.count(::enabled)

@Composable
internal fun ManageRootScreen(vm: UiViewModel, scroll: ScrollState, open: (ManageRoute) -> Unit) {
    val preset by vm.ai.themePreset.collectAsStateWithLifecycle()
    val mode by vm.ai.darkMode.collectAsStateWithLifecycle()
    val saved by vm.ai.config.collectAsStateWithLifecycle()
    val noise by vm.ai.groupNoise.collectAsStateWithLifecycle()
    val days by vm.ai.retentionDays.collectAsStateWithLifecycle()
    val keyStatus by vm.keyStatus.collectAsStateWithLifecycle()
    val profile by vm.ai.userStatusProfile.collectAsStateWithLifecycle()
    val keywords by vm.keywords.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val rules by vm.chats.collectAsStateWithLifecycle()
    val sync by vm.syncSettings.collectAsStateWithLifecycle()
    val corrections by vm.corrections.collectAsStateWithLifecycle()
    val daily by vm.ai.dailyBriefing.collectAsStateWithLifecycle()
    val dnd by vm.ai.dnd.collectAsStateWithLifecycle()
    val reminder by vm.ai.todoReminder.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val runtime by ListenerRuntimeState.snapshot.collectAsStateWithLifecycle()
    val statusColor = when {
        !permissions.access || runtime.connectionStatus == ConnectionStatus.DISCONNECTED -> priorityDisplay("P0").accent
        runtime.connectionStatus == ConnectionStatus.CONNECTED -> sourceDisplay("WECHAT").foreground
        else -> priorityDisplay("P1").accent
    }
    val protection = "私聊保护${if (noise.protectDirectChats) "开" else "关"} · 群滤噪${if (noise.enabled) "开" else "关"}"
    Column(Modifier.verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text("管理", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        FolderGroup {
            FolderRow("监听${runtime.label()} · AI ${if (saved.enabled) "运行中" else "已关闭"}",
                "今日 AI ${usage.todayCalls} 次 · 通知权限${if (permissions.access) "已授权" else "未授权"}",
                leadingDot = statusColor) { open(ManageRoute.StatusOverview) }
            FolderDivider()
            FolderRow(ManageRoute.AccountSync.title, when {
                !sync.loggedIn -> "登录自托管服务器，连接 Windows 小组件"
                sync.syncEnabled -> "${sync.username} · 自动同步已开启"
                else -> "${sync.username} · 手动同步"
            }, Icons.Default.Person) { open(ManageRoute.AccountSync) }
        }
        FolderGroup("AI 与智能") {
            FolderRow(ManageRoute.AiModel.title, "${saved.model.ifBlank { "未配置模型" }} · $keyStatus",
                Icons.Default.Star) { open(ManageRoute.AiModel) }
            FolderDivider()
            FolderRow(ManageRoute.AiBudget.title, "每日上限 ${saved.dailyCallLimit} 次 · \$${saved.dailyBudgetUsd}",
                Icons.Default.Info) { open(ManageRoute.AiBudget) }
            FolderDivider()
            FolderRow(ManageRoute.ProfileAndKeywords.title,
                "${if (profile.isBlank()) "未填写状态" else "已配置状态"} · ${keywords.size} 个关键词",
                Icons.Default.Person) { open(ManageRoute.ProfileAndKeywords) }
            FolderDivider()
            FolderRow(ManageRoute.BatchAndEscalation.title,
                "批量${if (saved.batchAnalysisEnabled) "开" else "关"} · ${saved.batchWindowSeconds}秒",
                Icons.Default.Build) { open(ManageRoute.BatchAndEscalation) }
            FolderDivider()
            FolderRow(ManageRoute.Corrections.title, "已记录 ${corrections.size}${if (corrections.size == 100) "+" else ""} 条偏好",
                Icons.Default.Edit) { open(ManageRoute.Corrections) }
        }
        FolderGroup("消息与提醒") {
            FolderRow(ManageRoute.Sources.title, "已开启 ${settings.enabledSourceCount} 项消息来源",
                Icons.Default.Email) { open(ManageRoute.Sources) }
            FolderDivider()
            FolderRow(ManageRoute.RulesHub.title, "$protection · ${rules.size} 条规则",
                Icons.Default.Lock) { open(ManageRoute.RulesHub) }
            FolderDivider()
            FolderRow(ManageRoute.AlertsHub.title,
                "P0 ${if (saved.notifyOnP0) "开" else "关"} · P1 ${if (saved.notifyOnP1) "开" else "关"}",
                Icons.Default.Notifications) { open(ManageRoute.AlertsHub) }
            FolderDivider()
            val schedule = if (daily.enabled) clockText(daily.hour * 60 + daily.minute) else "自动简报关"
            FolderRow(ManageRoute.BriefingAndDnd.title, "$schedule · 勿扰${if (dnd.enabled) dnd.formatWindow() else "关"}",
                Icons.Default.DateRange) { open(ManageRoute.BriefingAndDnd) }
            FolderDivider()
            FolderRow(ManageRoute.TodoReminderSettings.title, if (reminder.enabled)
                "提前 ${durationText(reminder.leadMinutes)} · 最多 ${reminder.maxRemindCount} 次" else "提醒已关闭",
                Icons.Default.CheckCircle) { open(ManageRoute.TodoReminderSettings) }
        }
        FolderGroup("外观与系统") {
            FolderRow(ManageRoute.SetupGuide.title, "4 步完成权限、滤噪与 AI 快速配置", Icons.Default.Info) {
                open(ManageRoute.SetupGuide)
            }
            FolderDivider()
            FolderRow(ManageRoute.Appearance.title, "${preset.label} · ${mode.label}",
                leadingDot = Color(preset.swatchHex)) { open(ManageRoute.Appearance) }
            FolderDivider()
            FolderRow(ManageRoute.StatusOverview.title, "权限、自测、事件日志与报告导出",
                Icons.Default.Build) { open(ManageRoute.StatusOverview) }
            FolderDivider()
            FolderRow(ManageRoute.Storage.title, if (days == 0) "永久保留" else "保留 $days 天",
                Icons.Default.Delete) { open(ManageRoute.Storage) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiModel(vm: UiViewModel, setup: Boolean = false) {
    val saved by vm.ai.config.collectAsStateWithLifecycle()
    val policy by vm.ai.policy.collectAsStateWithLifecycle()
    val keyStatus by vm.keyStatus.collectAsStateWithLifecycle()
    val connection by vm.connection.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var draft by remember(saved) { mutableStateOf(saved) }
    // Never write an API key draft to saved instance state.
    var secret by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    fun readClipboard(): String {
        val manager = context.getSystemService(ClipboardManager::class.java) ?: return ""
        val clip = manager.primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        return clip.getItemAt(0).coerceToText(context)?.toString()?.trim().orEmpty()
    }
    fun save() {
        vm.saveAi(draft.copy(enabled = setup || draft.enabled, baseUrl = draft.baseUrl.trim().trimEnd('/'),
            model = draft.model.trim()), secret.trim(), testAfterSave = setup)
        secret = ""
        showSecret = false
    }

    if (!setup) Panel {
        Text("AI 分析 · ${if (saved.enabled) "运行中" else "已关闭"}", style = MaterialTheme.typography.titleMedium)
        Caption(if (policy == AiOutboundPolicy.ALL_EXCEPT_BLACKLIST) "黑名单外全部允许" else "仅允许白名单")
        Caption("分析时会附带同一会话近 5 分钟内符合外发规则的最多 3 条前文，每条最多 120 字。")
        Toggle("启用 AI 分析", draft.enabled) { draft = draft.copy(enabled = it) }
        Toggle("异常或超限时回退本地规则", draft.fallbackToLocalOnLimitOrError) {
            draft = draft.copy(fallbackToLocalOnLimitOrError = it)
        }
    }
    Panel {
        Choices(AiProviderPreset.entries.map { it.id to it.label }, draft.presetId) { id ->
            val provider = AiProviderPreset.entries.first { it.id == id }
            draft = draft.copy(presetId = id, baseUrl = provider.baseUrl, model = provider.model)
            secret = ""
            showSecret = false
        }
        OutlinedTextField(draft.baseUrl, { draft = draft.copy(baseUrl = it) }, Modifier.fillMaxWidth(),
            singleLine = true, shape = RoundedCornerShape(10.dp), label = { Text("Base URL") },
            trailingIcon = {
                TextButton(onClick = {
                    val pasted = readClipboard()
                    if (pasted.isEmpty()) vm.notice("剪贴板为空")
                    else {
                        draft = draft.copy(baseUrl = pasted)
                        vm.notice("已粘贴 Base URL")
                    }
                }) { Text("粘贴") }
            })
        OutlinedTextField(draft.model, { draft = draft.copy(model = it) }, Modifier.fillMaxWidth(),
            singleLine = true, shape = RoundedCornerShape(10.dp), label = { Text("Model") })
        Caption("密钥状态：$keyStatus · AES-256-GCM 加密存储")
        OutlinedTextField(secret, { secret = it }, Modifier.fillMaxWidth(),
            singleLine = true, shape = RoundedCornerShape(10.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
            label = { Text("新 API Key（留空保留）") })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalButton(enabled = !busy, contentPadding = compactPadding, onClick = {
                val raw = readClipboard()
                val pasted = raw.removePrefix("Bearer ").removePrefix("bearer ").trim()
                if (pasted.isEmpty()) {
                    vm.notice("剪贴板为空，请先复制 API Key")
                } else {
                    secret = pasted
                    vm.notice("已从剪贴板粘贴（${pasted.length} 字符），请点击下方保存")
                }
            }) { Text("从剪贴板粘贴") }
            TextButton(contentPadding = compactPadding, onClick = { showSecret = !showSecret }) {
                Text(if (showSecret) "隐藏密钥" else "显示密钥")
            }
            TextButton(enabled = !busy, contentPadding = compactPadding, onClick = {
                secret = ""
                showSecret = false
                vm.clearKey()
            }) {
                Text("清除密钥", color = MaterialTheme.colorScheme.error)
            }
        }
        Caption("更改地址时需重新填写密钥。清除密钥会停用 AI。")
        if (setup) {
            Button(onClick = ::save, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("保存并测试连接") }
        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = ::save, enabled = !busy, modifier = Modifier.weight(1f)) { Text("保存 AI 设置") }
            OutlinedButton(onClick = vm::probe, enabled = !busy, modifier = Modifier.weight(1f)) { Text("测试连接") }
        }
        Caption("测试使用已保存的配置，不占分析额度，可能计费。")
        connection?.let {
            Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Text("连接测试 · $it", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun AiBudget(vm: UiViewModel) {
    val saved by vm.ai.config.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var calls by remember(saved) { mutableStateOf(saved.dailyCallLimit.toString()) }
    var budget by remember(saved) { mutableStateOf(saved.dailyBudgetUsd.toString()) }
    var input by remember(saved) { mutableStateOf(saved.inputPricePerMillionUsd.toString()) }
    var output by remember(saved) { mutableStateOf(saved.outputPricePerMillionUsd.toString()) }
    var timeout by remember(saved) { mutableStateOf(saved.timeoutSeconds.toString()) }

    fun save() {
        val limit = calls.toIntOrNull()
        val seconds = timeout.toIntOrNull()
        fun price(text: String) = text.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
        val usd = price(budget)
        val inRate = price(input)
        val outRate = price(output)
        if (limit == null || limit < 0 || seconds == null || seconds !in 1..120 ||
            usd == null || inRate == null || outRate == null) {
            vm.notice("请检查次数、预算、单价与超时范围")
            return
        }
        vm.saveAi(saved.copy(dailyCallLimit = limit, dailyBudgetUsd = usd,
            inputPricePerMillionUsd = inRate, outputPricePerMillionUsd = outRate, timeoutSeconds = seconds), "")
    }

    Panel {
        Caption("达到次数或估算费用上限后自动停止请求")
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            NumericField("调用次数", calls, Modifier.weight(1f)) { calls = it }
            NumericField("预算(USD)", budget, Modifier.weight(1f)) { budget = it }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            NumericField("输入单价", input, Modifier.weight(1f)) { input = it }
            NumericField("输出单价", output, Modifier.weight(1f)) { output = it }
        }
        Caption("单价单位为 USD / 百万 tokens，超时范围为 1–120 秒。")
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            NumericField("超时(秒)", timeout, Modifier.weight(1f)) { timeout = it }
            Spacer(Modifier.weight(1f))
        }
        Button(onClick = ::save, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("保存用量与单价") }
    }
}

@Composable
internal fun AlertsHub(vm: UiViewModel, open: (ManageRoute) -> Unit) {
    val saved by vm.ai.config.collectAsStateWithLifecycle()
    val sounds by vm.ai.alertSounds.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    NotificationPermission(vm)
    Panel {
        Caption("开关即时生效")
        Toggle("P0 紧急弹窗与提示音", saved.notifyOnP0, enabled = !busy) { vm.ai.save(saved.copy(notifyOnP0 = it)) }
        Toggle("P1 重要消息弹窗与提示音", saved.notifyOnP1, enabled = !busy) { vm.ai.save(saved.copy(notifyOnP1 = it)) }
        Toggle("提醒震动", saved.alertVibrate, enabled = !busy, change = vm::updateAlertVibrate)
    }
    FolderGroup("分级铃声与渠道") {
        FolderRow("P0 紧急提醒", sounds.p0Title, leadingDot = priorityDisplay("P0").accent) {
            open(ManageRoute.AlertChannelDetail(PriorityLevel.P0))
        }
        FolderDivider()
        FolderRow("P1 重要提醒", sounds.p1Title, leadingDot = priorityDisplay("P1").accent) {
            open(ManageRoute.AlertChannelDetail(PriorityLevel.P1))
        }
    }
    Caption("更改铃声或震动会重建对应的通知渠道。")
}

@Composable
private fun NotificationPermission(vm: UiViewModel) {
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    if (Build.VERSION.SDK_INT < 33 || permissions.post) return
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.refresh()
        if (!granted) vm.notice("通知权限未开启，可在系统应用信息中允许通知")
    }
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("未授权发送通知，重要提醒和测试弹窗无法显示。", style = MaterialTheme.typography.bodySmall)
            Button(onClick = { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                Text("授权发送通知")
            }
        }
    }
}

@Composable
internal fun AlertChannelDetail(vm: UiViewModel, level: PriorityLevel) {
    val sounds by vm.ai.alertSounds.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val p0 = level == PriorityLevel.P0
    val label = if (p0) "P0 紧急" else "P1 重要"
    val channel = PriorityAlertNotifier.channelId(level, sounds.version(level))
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            // The system picker returns a null URI for an explicit silent selection.
            val uri = IntentCompat.getParcelableExtra(data, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            vm.updateRingtone(level, uri)
        }
    }
    Panel {
        FlatSectionLabel("当前铃声")
        Text(if (p0) sounds.p0Title else sounds.p1Title, style = MaterialTheme.typography.titleLarge)
        FilledTonalButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
            val existing = when (val value = sounds.uri(level)) {
                null -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                "" -> null
                else -> Uri.parse(value)
            }
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, label)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existing)
            runCatching { picker.launch(intent) }
                .onFailure { vm.notice("无法打开系统铃声选择器，请检查系统渠道设置") }
        }) { Text("选择系统铃声") }
        OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { vm.previewRingtone(level) }) { Text("试听铃声") }
        OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { vm.testPopup(level) }) { Text("发送测试弹窗") }
        TextButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { vm.openChannel(channel) }) { Text("打开系统渠道设置") }
    }
    Caption("部分系统需单独开启横幅或悬浮通知。若测试时没有弹窗，请检查应用通知权限和渠道设置。")
}

@Composable
internal fun Appearance(vm: UiViewModel) {
    val preset by vm.ai.themePreset.collectAsStateWithLifecycle()
    val mode by vm.ai.darkMode.collectAsStateWithLifecycle()
    Panel {
        FlatAppearancePicker(preset, mode, vm.ai::setThemePreset, vm.ai::setDarkMode)
    }
    Panel {
        Text("消息预览", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        for ((level, title) in listOf("P0" to "今天 18:00 前提交报名表", "P1" to "明天的讨论调整到下午")) {
            val style = priorityDisplay(level)
            Column(Modifier.fillMaxWidth().background(style.background, RoundedCornerShape(14.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(style.label, color = style.foreground, style = MaterialTheme.typography.labelLarge)
                Text(title, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun Storage(vm: UiViewModel) {
    val days by vm.ai.retentionDays.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    var importUri by remember { mutableStateOf<Uri?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        it?.let(vm::exportSettings)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { importUri = it }
    Panel {
        Text("规则与设置备份", style = MaterialTheme.typography.titleMedium)
        Caption("仅包含规则、关键词、滤噪与提醒偏好，不包含 API 密钥与聊天记录。")
        Caption("配置还包含会话规则名称、个人状态、来源、主题及保留天数，请妥善保管。")
        OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
            runCatching { create.launch("ai-inbox-settings.json") }.onFailure { vm.notice("无法打开文件选择器") }
        }) { Text("导出配置 (JSON)") }
        OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
            runCatching { open.launch(arrayOf("application/json", "text/plain")) }.onFailure { vm.notice("无法打开文件选择器") }
        }) { Text("导入配置 (JSON)") }
    }
    importUri?.let { uri ->
        AlertDialog(onDismissRequest = { importUri = null }, title = { Text("恢复规则与设置？") },
            text = { Text("将替换本机规则、关键词和偏好，包括 AI 外发范围和消息保留天数。仅导入可信备份。") },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                importUri = null
                vm.importSettings(uri)
            }) { Text("确认恢复") } },
            dismissButton = { TextButton(onClick = { importUri = null }) { Text("取消") } })
    }
    Panel {
        Text("本地消息保留", style = MaterialTheme.typography.titleMedium)
        Caption("选择后立即清理过期消息及分析，无法恢复。")
        FlatSegments(listOf(7 to "7天", 30 to "30天", 90 to "90天", 0 to "永久"), days) { vm.cleanup(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.cleanup() }, enabled = !busy) { Text("立即清理") }
            TextButton(onClick = { confirm = true }, enabled = !busy) {
                Text("清空所有数据", color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("清空所有数据？") },
        text = { Text("将删除消息、分析、待办、简报、纠错记录、用量、历史日志、导出缓存和密钥，重置规则与设置。系统授权及外部副本不受影响。") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            vm.clear()
        }) { Text("确认清空") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
}

@Composable
private fun NumericField(label: String, value: String, modifier: Modifier, update: (String) -> Unit) {
    OutlinedTextField(value, update, modifier, singleLine = true, shape = RoundedCornerShape(10.dp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), label = { Text(label) })
}
