package com.aiinbox.assistant

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiinbox.core.contract.*

@Composable
internal fun <T> Choices(options: List<Pair<T, String>>, current: T, select: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (value, label) ->
            FilterChip(selected = current == value, onClick = { select(value) }, label = { Text(label) })
        }
    }
}

private val sources = SourceFilter.entries.map { it.source to it.label }
private val targets = listOf(RuleMatchTarget.CONVERSATION to "会话", RuleMatchTarget.GROUP to "群名",
    RuleMatchTarget.SENDER to "发送者", RuleMatchTarget.ANY to "任意字段")

@Composable
internal fun RulesScreen(vm: UiViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val policy by vm.ai.policy.collectAsStateWithLifecycle()
    val rules by vm.chats.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val keywords by vm.keywords.collectAsStateWithLifecycle()
    var source by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf(RuleMatchTarget.CONVERSATION) }
    var value by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("") }
    var reset by remember { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            Text("采集来源", style = MaterialTheme.typography.titleMedium)
            Caption("即时通讯")
            Toggle("微信", settings.captureWeChat) { vm.save(settings.copy(captureWeChat = it)) }
            Toggle("企业微信", settings.captureWeCom) { vm.save(settings.copy(captureWeCom = it)) }
            Toggle("QQ / TIM", settings.captureQq) { vm.save(settings.copy(captureQq = it)) }
            HorizontalDivider()
            Caption("电子邮箱")
            Toggle("QQ 邮箱", settings.captureQqMail) { vm.save(settings.copy(captureQqMail = it)) }
            Toggle("谷歌邮箱 Gmail", settings.captureGmail) { vm.save(settings.copy(captureGmail = it)) }
            HorizontalDivider()
            Caption("调试")
            Toggle("捕获自测通知", settings.captureSelfTest) { vm.save(settings.copy(captureSelfTest = it)) }
        }
        Panel {
            Text("AI 外发授权模式", style = MaterialTheme.typography.titleMedium)
            Caption("启用 AI 后，符合条件的新消息会发送来源类型、正文、聊天类型和命中关键词。黑名单优先，消息仍保存在本地。")
            AiOutboundPolicy.entries.forEach { option ->
                Row(Modifier.fillMaxWidth().clickable { vm.ai.setPolicy(option) },
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = policy == option, onClick = { vm.ai.setPolicy(option) })
                    Text(if (option == AiOutboundPolicy.ALL_EXCEPT_BLACKLIST) "全部允许（黑名单除外）" else "仅允许白名单")
                }
            }
        }
        Panel {
            Text("会话规则", style = MaterialTheme.typography.titleMedium)
            Caption("去除首尾空格后精确匹配，忽略大小写。")
            Choices(sources, source) { source = it }
            Choices(targets, target) { target = it }
            OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("匹配名称") })
            RuleButtons(value.isNotBlank()) { vm.addRule(value, it, target, source) }
            rules.forEach { rule ->
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(rule.value)
                        val action = if (rule.action == "BLACKLIST") "黑名单" else "白名单"
                        val scope = sources.find { it.first == rule.sourceType }?.second
                        Caption("$action · $scope · " + targets.find { it.first.name == rule.target }?.second)
                    }
                    TextButton(onClick = { vm.removeRule(rule.id) }) { Text("移除") }
                }
            }
        }
        if (recent.isNotEmpty()) Panel {
            Text("最近会话", style = MaterialTheme.typography.titleMedium)
            recent.forEach { chat ->
                Caption(sources.find { it.first == chat.sourceType }?.second.orEmpty() + " · " + chat.conversationLabel)
                RuleButtons(true) { vm.addRule(chat.conversationLabel, it, RuleMatchTarget.CONVERSATION, chat.sourceType) }
            }
        }
        Panel {
            Text("重要关键词", style = MaterialTheme.typography.titleMedium)
            Caption("命中后优先处理。点选已有关键词即可移除。")
            OutlinedTextField(keyword, { keyword = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("新关键词") })
            Row {
                TextButton(onClick = { vm.addKeyword(keyword); keyword = "" }, enabled = keyword.isNotBlank()) { Text("添加") }
                TextButton(onClick = { reset = true }) { Text("恢复默认") }
            }
            keywords.chunked(3).forEach { group ->
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.forEach { word ->
                        InputChip(selected = false, onClick = { vm.removeKeyword(word.id) }, label = { Text(word.keyword + " ×") })
                    }
                }
            }
        }
    }
    if (reset) AlertDialog(onDismissRequest = { reset = false }, title = { Text("用默认关键词替换当前列表？") },
        confirmButton = { TextButton(onClick = { vm.resetKeywords(); reset = false }) { Text("恢复") } },
        dismissButton = { TextButton(onClick = { reset = false }) { Text("取消") } })
}

@Composable
private fun RuleButtons(enabled: Boolean, add: (RuleAction) -> Unit) {
    Row {
        TextButton(onClick = { add(RuleAction.WHITELIST) }, enabled = enabled) { Text("加白名单") }
        TextButton(onClick = { add(RuleAction.BLACKLIST) }, enabled = enabled) { Text("拉黑") }
    }
}
