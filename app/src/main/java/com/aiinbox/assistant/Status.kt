package com.aiinbox.assistant

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp)
        .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun RowScope.StatusTile(label: String, value: String, tint: Color = MaterialTheme.colorScheme.onSurface) {
    Surface(modifier = Modifier.weight(1f).fillMaxHeight(), shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Caption(label)
            Text(value, style = MaterialTheme.typography.titleSmall, color = tint)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Status(vm: UiViewModel, p: Permissions, runtime: RuntimeSnapshot) {
    val context = LocalContext.current
    var logs by remember { mutableStateOf(false) }
    FlatSegments(listOf(false to "运行概览", true to "事件日志"), logs) { logs = it }
    Spacer(Modifier.height(10.dp))
    if (logs) {
        Logs(vm)
        return
    }
    val usage by vm.usage.collectAsStateWithLifecycle()
    var diagExpanded by remember { mutableStateOf(false) }
    var selfTest by remember { mutableStateOf(false) }
    val s by vm.settings.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var confirmation by remember { mutableStateOf<Confirmation?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.refresh()
        if (granted && selfTest) vm.test() else if (!granted) vm.notice("未获得发送权限，无法发送自测或重要提醒")
    }
    val connected = runtime.connectionStatus == ConnectionStatus.CONNECTED
    val helper = NotificationAccessHelper
    fun opened(ok: Boolean) { if (!ok) vm.notice("无法打开设置，请从系统设置手动进入") }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            val positive = sourceDisplay("WECHAT").foreground
            val urgent = priorityDisplay("P0").foreground
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatusTile("通知使用权", if (p.access) "已授权" else "未授权", if (p.access) positive else urgent)
                StatusTile("监听服务", runtime.label(), when (runtime.connectionStatus) {
                    ConnectionStatus.CONNECTED -> positive
                    ConnectionStatus.DISCONNECTED -> urgent
                    ConnectionStatus.UNKNOWN -> priorityDisplay("P1").foreground
                })
            }
        }
        item {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatusTile("今日 AI", "${usage.todayCalls} 次 · \$${"%.4f".format(usage.todayCostUsd)}")
                StatusTile("电池优化", if (p.unrestricted) "已忽略" else "未忽略")
            }
        }
        item {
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
        }
        item {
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
        }
        item {
            Panel {
                Text("自测与通知发送", style = MaterialTheme.typography.titleMedium)
                FlatSectionLabel("通知发送权限 · " + if (p.post) "可用" else "未授权")
                Caption("自测前请在「规则」开启自测捕获并连接监听服务。")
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
        }
        item {
            Panel {
                ExpandHeader("采集与诊断", diagExpanded, summary = "常驻过滤、摘要过滤与数据导出") {
                    diagExpanded = !diagExpanded
                }
                AnimatedVisibility(diagExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Toggle("忽略常驻通知", s.ignoreOngoing) { vm.save(s.copy(ignoreOngoing = it)) }
                        Toggle("忽略分组摘要", s.ignoreGroupSummary) { vm.save(s.copy(ignoreGroupSummary = it)) }
                        Toggle("保存原始字段预览", s.includeRawExtrasInDiagnostics) {
                            vm.save(s.copy(includeRawExtrasInDiagnostics = it))
                        }
                        Caption("预览可能包含私人内容，关闭后仅影响新记录。")
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Caption("脱敏报告会移除预览，保留设备型号、时间和短哈希。")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { vm.export() }, enabled = !busy) { Text("导出脱敏报告") }
                            TextButton(onClick = { confirmation = Confirmation.EXPORT }, enabled = !busy) {
                                Text("导出完整记录")
                            }
                        }
                    }
                }
            }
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
