package com.aiinbox.assistant

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiinbox.assistant.sync.SyncManager
import com.aiinbox.core.contract.SyncScope
import com.aiinbox.core.contract.WebhookTokenInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
internal fun AccountSyncScreen(vm: UiViewModel) {
    val state by vm.syncSettings.collectAsStateWithLifecycle()
    val manager = vm.syncManager
    val coroutine = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var server by remember { mutableStateOf(state.serverUrl) }
    var username by remember { mutableStateOf(state.username) }
    var password by remember { mutableStateOf("") }
    var register by remember { mutableStateOf(false) }
    var webhook by remember(state.deviceId) { mutableStateOf<WebhookTokenInfo?>(null) }
    var confirmGenerate by remember { mutableStateOf(false) }
    var firstMerge by remember(state.deviceId) { mutableStateOf<Boolean?>(null) }

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        coroutine.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = SyncManager.errorText(e)
            } finally {
                busy = false
            }
        }
    }

    val full = Modifier.fillMaxWidth()
    val button = full.heightIn(min = 56.dp)
    val address = if (state.loggedIn) state.serverUrl else server.trim()
    Panel {
        if (state.loggedIn) {
            Text(state.username, style = MaterialTheme.typography.titleLarge)
            Text(state.serverUrl)
            Caption("本机 · ${state.deviceName} · Android · ${state.deviceId.take(8)}")
        } else {
            FlatSegments(listOf(false to "登录", true to "注册"), register) {
                if (!busy) {
                    register = it
                    password = ""
                }
            }
            OutlinedTextField(server, { server = it }, full, enabled = !busy, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                label = { Text("服务器地址") }, placeholder = { Text("https://sync.example.com") })
            Caption("与电脑使用同一服务器。局域网示例 http://192.168.x.x:8787")
        }
        if (address.startsWith("http://", ignoreCase = true)) {
            Text("HTTP 不加密密码、令牌和消息。仅在可信局域网使用，建议配置 HTTPS。",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        if (!state.loggedIn) {
            OutlinedTextField(username, { username = it.take(64) }, full, enabled = !busy,
                singleLine = true, label = { Text("用户名") })
            OutlinedTextField(password, { password = it }, full, enabled = !busy, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(),
                label = { Text(if (register) "密码（8 至 256 个字符）" else "密码") })
            Button(onClick = {
                val input = password
                password = ""
                run {
                    if (register) manager.register(server, username, input) else manager.login(server, username, input)
                }
            }, modifier = button, enabled = !busy && server.isNotBlank() && username.isNotBlank() &&
                password.length in (if (register) 8 else 1)..256) {
                Text(if (register) "注册并登录" else "登录")
            }
            Caption("登录后可选择同步范围。自动同步和规则同步默认关闭。")
        }
        if (busy) LinearProgressIndicator(full)
        (error ?: state.lastSyncError)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
    if (!state.loggedIn) return

    Panel {
        FlatSectionLabel("上传范围")
        Column(full.selectableGroup()) {
            for (option in SyncScope.entries) {
                val selected = option == state.syncScope
                Row(full.heightIn(min = 56.dp).selectable(selected, enabled = !busy, role = Role.RadioButton,
                    onClick = { run { manager.configure(scope = option) } }),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RadioButton(selected, onClick = null)
                    Text(if (option == SyncScope.IMPORTANT_AND_TODOS) "仅同步重要消息与待办" else "同步全部消息")
                }
            }
        }
        Caption("重要消息包括 P0、P1 和需要行动的消息。两种范围都会上传对应分析、全部待办和简报，并拉取云端记录。")
        Caption("同步会合并本机已有记录，包括此前账号留下的数据。缩小范围不会删除服务器上的历史记录。")
        HorizontalDivider()
        Toggle("同步规则与关键词配置", state.syncRulesEnabled, !busy) { run { manager.configure(rules = it) } }
        Caption("仅同步会话规则与关键词，可能影响 AI 外发范围。首次开启时优先采用已有云端规则。")
        Toggle("自动同步", state.syncEnabled, !busy) { enabled ->
            if (enabled && state.lastSyncedAtMillis == 0L) firstMerge = true
            else run { manager.configure(enabled = enabled) }
        }
        Caption("联网时约每 15 分钟同步一次。重要消息或待办变化时会提前同步。")
        Button(onClick = {
            if (!state.syncEnabled && state.lastSyncedAtMillis == 0L) firstMerge = false
            else run { manager.syncNow() }
        }, enabled = !busy, modifier = button) { Text("立即双向同步") }
        Caption(if (state.lastSyncedAtMillis == 0L) "尚未完成同步"
            else "最近同步 · " + DateFormat.getDateTimeInstance().format(Date(state.lastSyncedAtMillis)))
    }
    Panel {
        FlatSectionLabel("Webhook 接入")
        Caption("第三方服务可通过 X-Webhook-Token 写入消息。完整令牌仅在生成时显示，请妥善保管。")
        webhook?.let { info ->
            if (info.webhookToken != null) {
                SelectionContainer { Column { Text(info.ingestUrl.orEmpty()); Text(info.webhookToken.orEmpty()) } }
                TextButton(onClick = { webhook = null }) { Text("隐藏令牌") }
            } else Text(info.maskedPreview ?: "尚未生成令牌")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { run { webhook = manager.webhookToken(false) } }, enabled = !busy) {
                Text("查看状态")
            }
            TextButton(onClick = { confirmGenerate = true }, enabled = !busy) { Text("生成令牌") }
        }
    }
    OutlinedButton(onClick = {
        webhook = null
        run {
            if (!manager.logout()) error = "已退出本机账号，未能确认服务器令牌已撤销"
        }
    }, enabled = !busy, modifier = button) { Text("退出登录") }
    Caption("退出后停止同步，保留本机消息、待办和简报。")
    firstMerge?.let { automatic ->
        AlertDialog(onDismissRequest = { firstMerge = null },
            title = { Text("合并本机与账号数据？") },
            text = { Text("将按所选范围上传本机记录到 ${state.serverUrl} 的 ${state.username} 账号，可能包含此前账号留下的内容。请确认服务器和账号可信。") },
            confirmButton = { TextButton(onClick = {
                firstMerge = null
                run { if (automatic) manager.configure(enabled = true) else manager.syncNow() }
            }) { Text(if (automatic) "开启自动同步" else "确认同步") } },
            dismissButton = { TextButton(onClick = { firstMerge = null }) { Text("取消") } })
    }
    if (confirmGenerate) AlertDialog(onDismissRequest = { confirmGenerate = false },
        title = { Text("生成新的 Webhook 令牌？") },
        text = { Text("旧令牌会立即失效，需要更新所有已接入的服务。") },
        confirmButton = { TextButton(onClick = {
            confirmGenerate = false
            run { webhook = manager.webhookToken(true) }
        }) { Text("生成") } },
        dismissButton = { TextButton(onClick = { confirmGenerate = false }) { Text("取消") } })
}
