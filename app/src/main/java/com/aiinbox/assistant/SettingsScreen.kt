package com.aiinbox.assistant

import android.content.ClipboardManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiinbox.core.contract.*

@Composable
internal fun SettingsScreen(vm: UiViewModel) {
    val saved by vm.ai.config.collectAsStateWithLifecycle()
    val policy by vm.ai.policy.collectAsStateWithLifecycle()
    val days by vm.ai.retentionDays.collectAsStateWithLifecycle()
    val keyStatus by vm.keyStatus.collectAsStateWithLifecycle()
    val connection by vm.connection.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    var secret by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }
    fun readClipboard(): String {
        val manager = context.getSystemService(ClipboardManager::class.java) ?: return ""
        val clip = manager.primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        return clip.getItemAt(0).coerceToText(context)?.toString()?.trim().orEmpty()
    }
    var draft by remember(saved) { mutableStateOf(saved) }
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
        vm.saveAi(draft.copy(baseUrl = draft.baseUrl.trim().trimEnd('/'), model = draft.model.trim(),
            dailyCallLimit = limit, dailyBudgetUsd = usd, inputPricePerMillionUsd = inRate,
            outputPricePerMillionUsd = outRate, timeoutSeconds = seconds), secret.trim())
        secret = ""
    }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            Text("AI 分析 · " + if (saved.enabled) "运行中" else "已关闭", style = MaterialTheme.typography.titleMedium)
            Caption(if (policy == AiOutboundPolicy.ALL_EXCEPT_BLACKLIST)
                "当前允许发送黑名单以外的可用正文。可在「规则」限制为仅白名单。" else "当前仅允许发送白名单消息。")
            Caption("更改 AI 开关与参数后，请点击下方「保存 AI 设置」。")
            Toggle("启用 AI 分析", draft.enabled) { draft = draft.copy(enabled = it) }
            Toggle("P0 紧急推送", draft.notifyOnP0) { draft = draft.copy(notifyOnP0 = it) }
            Toggle("关闭、超限或出错时使用本地规则", draft.fallbackToLocalOnLimitOrError) {
                draft = draft.copy(fallbackToLocalOnLimitOrError = it)
            }
        }
        Panel {
            Text("模型服务", style = MaterialTheme.typography.titleMedium)
            Choices(AiProviderPreset.entries.map { it.id to it.label }, draft.presetId) { id ->
                val preset = AiProviderPreset.entries.first { it.id == id }
                draft = draft.copy(presetId = id, baseUrl = preset.baseUrl, model = preset.model)
                secret = ""
            }
            OutlinedTextField(draft.baseUrl, { draft = draft.copy(baseUrl = it) }, Modifier.fillMaxWidth(),
                singleLine = true, label = { Text("Base URL") },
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
                singleLine = true, label = { Text("Model") })
            Caption("API Key · $keyStatus  |  Android Keystore · AES-256-GCM")
            OutlinedTextField(secret, { secret = it }, Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
                visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                label = { Text("新 API Key（留空保留）") })
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(enabled = !busy, onClick = {
                    val raw = readClipboard()
                    val pasted = raw.removePrefix("Bearer ").removePrefix("bearer ").trim()
                    if (pasted.isEmpty()) {
                        vm.notice("剪贴板为空，请先复制 API Key")
                    } else {
                        secret = pasted
                        vm.notice("已从剪贴板粘贴（${pasted.length} 字符），请点击下方保存")
                    }
                }) { Text("从剪贴板粘贴") }
                TextButton(onClick = { showSecret = !showSecret }) {
                    Text(if (showSecret) "隐藏密钥" else "显示密钥")
                }
                TextButton(enabled = !busy, onClick = { secret = ""; showSecret = false; vm.clearKey() }) {
                    Text("清除密钥并停用 AI")
                }
            }
            Caption("仅使用可信服务。更改地址时需重新输入密钥。")
        }
        Panel {
            Text("每日用量限制", style = MaterialTheme.typography.titleMedium)
            Caption("单价为估算参数，请按服务商实际价格修改。达到次数或已估算费用上限后停止分析请求。")
            NumericField("调用次数", calls) { calls = it }
            NumericField("预算（USD）", budget) { budget = it }
            NumericField("输入单价（USD / 百万 tokens）", input) { input = it }
            NumericField("输出单价（USD / 百万 tokens）", output) { output = it }
            NumericField("超时（1–120 秒）", timeout) { timeout = it }
            Button(onClick = { save() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("保存 AI 设置与密钥") }
            Caption("测试使用已保存的模型与密钥，独立于自动分析开关和额度，可能计费。")
            OutlinedButton(onClick = vm::probe, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("测试连接") }
            connection?.let {
                Card(Modifier.fillMaxWidth()) { Text("连接测试 · $it", Modifier.padding(12.dp)) }
            }
        }
        Panel {
            Text("本地消息保留时间", style = MaterialTheme.typography.titleMedium)
            Caption("选择后立即清理过期消息及分析，无法恢复。")
            Choices(listOf(7 to "7天", 30 to "30天", 90 to "90天", 0 to "永久"), days) { vm.cleanup(it) }
            TextButton(onClick = { vm.cleanup() }, enabled = !busy) { Text("立即清理") }
            TextButton(onClick = { confirm = true }, enabled = !busy) {
                Text("清空所有数据", color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("清空所有数据？") },
        text = { Text("将删除消息、分析、用量、历史日志、导出缓存和密钥，重置规则与设置。系统授权及外部副本不受影响。") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            secret = ""
            draft = AiConfig()
            vm.clear()
        }) { Text("确认清空") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
}

@Composable
private fun NumericField(label: String, value: String, update: (String) -> Unit) {
    OutlinedTextField(value, update, Modifier.fillMaxWidth(), singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), label = { Text(label) })
}
