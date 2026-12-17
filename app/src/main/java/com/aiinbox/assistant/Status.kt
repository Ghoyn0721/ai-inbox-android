package com.aiinbox.assistant

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

private enum class Confirmation(val title: String, val warning: String) {
    EXPORT("导出完整记录", "文件包含联系人、正文、原始通知字段及已保存的诊断预览。仅分享给可信接收方。"),
}

@Composable
internal fun Toggle(name: String, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f))
        Switch(checked, onCheckedChange = change, enabled = enabled)
    }
}

@Composable
internal fun Status(vm: UiViewModel, p: Permissions, runtime: RuntimeSnapshot) {
    val context = LocalContext.current
    var logs by remember { mutableStateOf(false) }
    Choices(listOf(false to "运行概览", true to "事件日志"), logs) { logs = it }
    if (logs) {
        Logs(vm)
        return
    }
    val usage by vm.usage.collectAsStateWithLifecycle()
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

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Panel {
                Text("通知使用权 · " + if (p.access) "已授权" else "未授权", style = MaterialTheme.typography.titleMedium)
                Caption("系统授权允许读取通知。仅保存「规则」中启用来源的消息。")
                Row {
                    TextButton(onClick = { opened(helper.listener(context)) }) { Text("前往授权") }
                    TextButton(onClick = { opened(helper.details(context)) }) { Text("应用信息(受限设置)") }
                }
            }
        }
        item {
            Panel {
                Text("监听服务 · ${runtime.label()}", style = MaterialTheme.typography.titleMedium)
                Caption("最近连接  ${time(runtime.lastConnectedAtMillis)}")
                Caption("最近断开  ${time(runtime.lastDisconnectedAtMillis)}")
                Caption("最近事件  ${time(runtime.lastEventAtMillis)}")
                runtime.lastErrorSummary?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Row {
                    TextButton(onClick = vm::rebind, enabled = p.access) { Text("请求重连") }
                    TextButton(onClick = {
                        vm.notice(if (ListenerRuntimeState.sync()) "已提交同步，请查看日志" else "无法同步，请检查连接")
                    }, enabled = connected && p.access) { Text("同步当前通知栏") }
                }
            }
        }
        item {
            Panel {
                Text("AI 调用与费用统计", style = MaterialTheme.typography.titleMedium)
                with(usage) {
                    Text("今日  $todayCalls 次 · $todayTokens tokens")
                    Caption("预计 USD %.6f".format(todayCostUsd))
                    Text("累计  $totalCalls 次 · $totalTokens tokens")
                    Caption("预计 USD %.6f".format(totalCostUsd))
                    Caption("缓存 $cacheHits · 本地回退 $fallbacks · 错误 $errors")
                }
            }
        }
        item {
            Panel {
                Text("电池优化 · " + if (p.unrestricted) "已忽略" else "未忽略", style = MaterialTheme.typography.titleMedium)
                Caption("若锁屏后频繁断开，可检查系统后台管理设置。")
                Caption("OPPO / ColorOS 请检查自启动、后台耗电管理和最近任务加锁。")
                TextButton(onClick = { opened(helper.battery(context)) }) { Text("电池设置") }
            }
        }
        item {
            Panel {
                Text("采集与诊断", style = MaterialTheme.typography.titleMedium)
                Toggle("忽略常驻通知", s.ignoreOngoing) { vm.save(s.copy(ignoreOngoing = it)) }
                Toggle("忽略分组摘要", s.ignoreGroupSummary) { vm.save(s.copy(ignoreGroupSummary = it)) }
                Toggle("保存原始字段预览", s.includeRawExtrasInDiagnostics) {
                    vm.save(s.copy(includeRawExtrasInDiagnostics = it))
                }
                Caption("预览可能包含私人内容。关闭后仅影响新记录，脱敏报告会移除预览。")
            }
        }
        item {
            Panel {
                Text("通知发送权限 · " + if (p.post) "可用" else "未授权", style = MaterialTheme.typography.titleMedium)
                Caption("用于 P0、P1 提醒及自测。自测前在「规则」中开启捕获，确认服务已连接。")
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
                Text("本地数据", style = MaterialTheme.typography.titleMedium)
                Caption("脱敏仅用于排查，仍包含设备型号、时间和短哈希。分享前请检查。")
                OutlinedButton(onClick = { vm.export() }, modifier = Modifier.fillMaxWidth(), enabled = !busy) {
                    Text("导出脱敏报告")
                }
                TextButton(onClick = { confirmation = Confirmation.EXPORT }, enabled = !busy) { Text("导出完整记录") }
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
