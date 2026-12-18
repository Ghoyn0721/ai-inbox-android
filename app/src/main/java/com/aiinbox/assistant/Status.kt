package com.aiinbox.assistant

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private enum class Confirmation(val title: String, val warning: String) {
    EXPORT("导出完整记录", "文件包含联系人、正文、原始通知字段及已保存的诊断预览。仅分享给可信接收方。"),
}

@Composable
internal fun Toggle(name: String, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp)
        .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun RowScope.StatusTile(label: String, value: String, tint: Color = MaterialTheme.colorScheme.onSurface) {
    Surface(modifier = Modifier.weight(1f).fillMaxHeight(), shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Caption(label)
            Text(value, style = MaterialTheme.typography.titleSmall, color = tint)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StatusOverview(vm: UiViewModel, open: (ManageRoute) -> Unit) {
    val context = LocalContext.current
    val p by vm.permissions.collectAsStateWithLifecycle()
    val runtime by ListenerRuntimeState.snapshot.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    var selfTest by rememberSaveable { mutableStateOf(false) }
    val s by vm.settings.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.refresh()
        if (granted && selfTest) vm.test() else if (!granted) vm.notice("未获得发送权限，无法发送自测或重要提醒")
    }
    val connected = runtime.connectionStatus == ConnectionStatus.CONNECTED
    val helper = NotificationAccessHelper
    fun opened(ok: Boolean) { if (!ok) vm.notice("无法打开设置，请从系统设置手动进入") }

    val positive = sourceDisplay("WECHAT").foreground
    val urgent = priorityDisplay("P0").foreground
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        StatusTile("通知使用权", if (p.access) "已授权" else "未授权", if (p.access) positive else urgent)
        StatusTile("监听服务", runtime.label(), when (runtime.connectionStatus) {
            ConnectionStatus.CONNECTED -> positive
            ConnectionStatus.DISCONNECTED -> urgent
            ConnectionStatus.UNKNOWN -> priorityDisplay("P1").foreground
        })
    }
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        StatusTile("今日 AI", "${usage.todayCalls} 次 · \$${"%.4f".format(usage.todayCostUsd)}")
        StatusTile("电池优化", if (p.unrestricted) "已忽略" else "未忽略")
    }
    Panel {
        Text("权限与连接操作", style = MaterialTheme.typography.titleMedium)
        Caption("最近连接  ${time(runtime.lastConnectedAtMillis)}")
        if (runtime.connectionStatus == ConnectionStatus.DISCONNECTED) {
            Caption("最近断开  ${time(runtime.lastDisconnectedAtMillis)}")
        }
        Caption("最近事件  ${time(runtime.lastEventAtMillis)}")
        runtime.lastErrorSummary?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val padding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalButton(onClick = { opened(helper.listener(context)) }, contentPadding = padding) {
                Text("通知授权")
            }
            TextButton(onClick = { opened(helper.details(context)) }, contentPadding = padding) { Text("应用信息") }
            TextButton(onClick = vm::rebind, enabled = p.access, contentPadding = padding) { Text("请求重连") }
            TextButton(onClick = {
                vm.notice(if (ListenerRuntimeState.sync()) "已提交同步，请查看日志" else "无法同步，请检查连接")
            }, enabled = connected && p.access, contentPadding = padding) { Text("同步通知栏") }
            TextButton(onClick = { opened(helper.battery(context)) }, contentPadding = padding) { Text("电池设置") }
        }
    }
    Panel {
        Text("AI 用量详情", style = MaterialTheme.typography.titleMedium)
        with(usage) {
            Text("今日  $todayCalls 次 · $todayTokens tokens · USD ${"%.6f".format(todayCostUsd)}",
                style = MaterialTheme.typography.bodyMedium)
            Text("累计  $totalCalls 次 · $totalTokens tokens · USD ${"%.6f".format(totalCostUsd)}",
                style = MaterialTheme.typography.bodyMedium)
            Caption("缓存 $cacheHits · 本地回退 $fallbacks · 错误 $errors")
        }
    }
    Panel {
        Text("自测与通知发送", style = MaterialTheme.typography.titleMedium)
        FlatSectionLabel("通知发送权限 · " + if (p.post) "可用" else "未授权")
        Caption("自测前请在「管理 / 采集来源」开启自测捕获并连接监听服务。")
        if (Build.VERSION.SDK_INT >= 33 && !p.post) {
            TextButton(onClick = { selfTest = false; launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                Text("授权发送通知")
            }
        }
        Button(enabled = !busy, onClick = {
            selfTest = true
            when {
                !s.captureSelfTest -> vm.notice("请先开启「捕获自测通知」")
                Build.VERSION.SDK_INT >= 33 && !p.post -> launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                else -> vm.test()
            }
        }) { Text("发送自测通知") }
    }
    FolderGroup("日志与诊断") {
        FolderRow(ManageRoute.EventLogs.title, "采集统计与最近事件") { open(ManageRoute.EventLogs) }
        FolderDivider()
        FolderRow(ManageRoute.DiagnosticsExport.title, "通知过滤、原始预览与诊断报告") {
            open(ManageRoute.DiagnosticsExport)
        }
    }
}

@Composable
internal fun EventLogs(vm: UiViewModel) {
    val stats by vm.stats.collectAsStateWithLifecycle()
    val events by vm.events.collectAsStateWithLifecycle()
    LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)) {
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

@Composable
internal fun DiagnosticsExport(vm: UiViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var confirmation by remember { mutableStateOf<Confirmation?>(null) }
    Panel {
        FlatSectionLabel("采集选项")
        Toggle("忽略常驻通知", s.ignoreOngoing) { vm.save(s.copy(ignoreOngoing = it)) }
        Toggle("忽略分组摘要", s.ignoreGroupSummary) { vm.save(s.copy(ignoreGroupSummary = it)) }
        Toggle("保存原始字段预览", s.includeRawExtrasInDiagnostics) {
            vm.save(s.copy(includeRawExtrasInDiagnostics = it))
        }
        Caption("预览可能包含私人内容，关闭后仅影响新记录。")
    }
    Panel {
        FlatSectionLabel("诊断报告")
        Caption("脱敏报告会移除预览，保留设备型号、时间和短哈希。")
        OutlinedButton(onClick = { vm.export() }, enabled = !busy) { Text("导出脱敏报告") }
        TextButton(onClick = { confirmation = Confirmation.EXPORT }, enabled = !busy) {
            Text("导出完整记录")
        }
    }
    confirmation?.let { action ->
        AlertDialog(onDismissRequest = { confirmation = null },
            title = { Text(action.title) }, text = { Text(action.warning) },
            confirmButton = {
                TextButton(onClick = {
                    confirmation = null
                    vm.export(redacted = false)
                }) { Text("确认") }
            },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } })
    }
}
