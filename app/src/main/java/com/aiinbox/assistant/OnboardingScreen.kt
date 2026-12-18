package com.aiinbox.assistant

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiinbox.core.contract.StatusKeywordPresets

private val steps = listOf("开启核心权限", "来源与生活防打扰", "AI 智能分级（可选）", "后台保活与完成")

@Composable
internal fun OnboardingScreen(vm: UiViewModel, finish: () -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val busy by vm.busy.collectAsStateWithLifecycle()
    BackHandler(enabled = step > 0) { step-- }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Caption("新手配置向导   ${step + 1} / 4")
                    Text(steps[step], style = MaterialTheme.typography.titleLarge)
                }
                TextButton(onClick = finish) { Text("跳过") }
            }
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(progress = { (step + 1) / 4f }, modifier = Modifier.fillMaxWidth())
        }
        key(step) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                when (step) {
                    0 -> PermissionStep(vm)
                    1 -> SourceStep(vm)
                    2 -> IntelligenceStep(vm)
                    3 -> BackgroundStep(vm)
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) TextButton(onClick = { step-- }) { Text("上一步") }
            Button(enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                onClick = { if (step == steps.lastIndex) finish() else step++ }) {
                Text(if (step == steps.lastIndex) "完成并开始使用" else "下一步")
            }
        }
    }
}

@Composable
private fun PermissionStep(vm: UiViewModel) {
    val context = LocalContext.current
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val manager = remember(context) { NotificationManagerCompat.from(context) }
    var enabled by remember { mutableStateOf(manager.areNotificationsEnabled()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { enabled = manager.areNotificationsEnabled() }
    var requested by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.refresh()
        enabled = manager.areNotificationsEnabled()
        requested = true
    }
    Text("仅读取系统通知，不碰微信数据库，不索要账号密码。", style = MaterialTheme.typography.bodyLarge)
    PermissionPanel("通知使用权", permissions.access, "在系统列表中找到本应用并打开开关，才能收取新消息。") {
        NotificationAccessHelper.listener(context)
    }
    PermissionPanel("允许发送通知", permissions.post && enabled, "用于重要消息弹窗、待办提醒和每日简报。") {
        if (Build.VERSION.SDK_INT >= 33 && !permissions.post && !requested) {
            request.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else NotificationAccessHelper.details(context)
    }
    Caption("可以稍后在「管理」中再次打开向导。未开启通知使用权时，应用无法收取新消息。")
}

@Composable
private fun PermissionPanel(title: String, granted: Boolean, detail: String, open: () -> Unit) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Surface(shape = RoundedCornerShape(8.dp), color = if (granted) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainer) {
                Text(if (granted) "已开启" else "未开启", Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelMedium)
            }
        }
        Caption(detail)
        OutlinedButton(onClick = open, modifier = Modifier.fillMaxWidth()) {
            Text(if (granted) "查看设置" else "去开启")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceStep(vm: UiViewModel) {
    val noise by vm.ai.groupNoise.collectAsStateWithLifecycle()
    val profile by vm.ai.userStatusProfile.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    Panel {
        Text("哪些消息对你重要？", style = MaterialTheme.typography.titleMedium)
        Caption("点选身份会更新个人状态并追加本地关键词，保留已有关键词。")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusKeywordPresets.presets.forEach { preset ->
                FilterChip(selected = preset.description == profile, enabled = !busy, onClick = {
                    vm.ai.saveUserProfile(preset.description, vm.ai.useProfileInAi.value)
                    val words = StatusKeywordPresets.generateOffline(preset.description).groups.flatMap { it.keywords }
                    vm.applyGeneratedKeywords(words, replace = false)
                }, label = { Text(preset.label) })
            }
        }
    }
    Panel {
        Toggle("私聊免屏蔽保护", noise.protectDirectChats) { vm.saveGroupNoise(noise.copy(protectDirectChats = it)) }
        Caption("开启后，即时通讯私聊也会绕过黑名单和仅白名单限制。")
        Toggle("群聊注水屏蔽", noise.enabled) { vm.saveGroupNoise(noise.copy(enabled = it)) }
        Caption("重要群请保持系统通知开启，群聊滤噪会帮你自动过滤水群。")
    }
    Sources(vm, includeDebug = false)
}

@Composable
private fun IntelligenceStep(vm: UiViewModel) {
    val config by vm.ai.config.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var configure by rememberSaveable { mutableStateOf(config.enabled) }
    Panel {
        Text("选择分级方式", style = MaterialTheme.typography.titleMedium)
        FlatSegments(listOf(false to "先免费用本地规则", true to "现在配置 AI 密钥"), configure) {
            if (!busy) {
                configure = it
                if (!it && config.enabled) vm.ai.save(config.copy(enabled = false))
            }
        }
        if (configure) {
            Caption("保存即启用 AI。符合外发规则的正文、最多 3 条同会话前文和已允许的个人状态会发送给所选服务商，可能产生费用。")
        } else {
            Caption("本地规则会用关键词和私聊标记重要消息，不向 AI 服务商发送消息。之后可在「管理」中配置 AI。")
        }
    }
    if (configure) AiModel(vm, setup = true)
}

@Composable
private fun BackgroundStep(vm: UiViewModel) {
    val context = LocalContext.current
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    Panel {
        Text("让提醒在后台继续工作", style = MaterialTheme.typography.titleMedium)
        Caption("不同品牌的设置名称略有不同。可按下列顺序检查，完成一项就勾选一项。")
        listOf("允许自启动", "电池无限制", "近期任务加锁").forEachIndexed { index, title ->
            var checked by rememberSaveable { mutableStateOf(false) }
            val detected = index == 1 && permissions.unrestricted
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = checked || detected, onCheckedChange = { checked = it }, enabled = !detected)
                Text(title)
            }
        }
        OutlinedButton(onClick = { NotificationAccessHelper.battery(context) }, modifier = Modifier.fillMaxWidth()) {
            Text("去电池优化设置")
        }
    }
    Caption(if (permissions.access) "配置已保存。收到新通知后，可在「消息」查看分级结果。"
        else "通知使用权仍未开启。你可以返回第一步，或稍后在「管理」中开启。")
}
