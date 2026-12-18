package com.aiinbox.assistant

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiinbox.core.contract.*

private val chipShape = RoundedCornerShape(8.dp)
private val fieldShape = RoundedCornerShape(10.dp)

@Composable
internal fun <T> Choices(options: List<Pair<T, String>>, current: T, select: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (value, label) ->
            FilterChip(shape = chipShape, selected = current == value, onClick = { select(value) }, label = { Text(label) })
        }
    }
}

private val sources = SourceFilter.entries.map { it.source to it.label }
private val targets = listOf(RuleMatchTarget.CONVERSATION to "会话", RuleMatchTarget.GROUP to "群名",
    RuleMatchTarget.SENDER to "发送者", RuleMatchTarget.ANY to "任意字段")

@Composable
internal fun Sources(vm: UiViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    FolderGroup("即时通讯") {
        SourceToggle("微信", settings.captureWeChat) { vm.save(settings.copy(captureWeChat = it)) }
        FolderDivider()
        SourceToggle("企业微信", settings.captureWeCom) { vm.save(settings.copy(captureWeCom = it)) }
        FolderDivider()
        SourceToggle("QQ / TIM", settings.captureQq) { vm.save(settings.copy(captureQq = it)) }
    }
    FolderGroup("电子邮箱") {
        SourceToggle("QQ 邮箱", settings.captureQqMail) { vm.save(settings.copy(captureQqMail = it)) }
        FolderDivider()
        SourceToggle("Gmail", settings.captureGmail) { vm.save(settings.copy(captureGmail = it)) }
    }
    FolderGroup("调试") {
        SourceToggle("捕获自测通知", settings.captureSelfTest) { vm.save(settings.copy(captureSelfTest = it)) }
    }
}

@Composable
private fun SourceToggle(title: String, checked: Boolean, change: (Boolean) -> Unit) {
    Box(Modifier.padding(horizontal = 16.dp)) { Toggle(title, checked, change = change) }
}

@Composable
internal fun ProfileAndKeywords(vm: UiViewModel, open: (ManageRoute) -> Unit) {
    val saved by vm.ai.userStatusProfile.collectAsStateWithLifecycle()
    val useInAi by vm.ai.useProfileInAi.collectAsStateWithLifecycle()
    val keywords by vm.keywords.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    FolderGroup {
        FolderRow(ManageRoute.ProfileEditor.title, if (saved.isBlank()) "未填写状态" else "已配置状态") {
            open(ManageRoute.ProfileEditor)
        }
        FolderDivider()
        FolderRow(ManageRoute.KeywordList.title, "共 ${keywords.size} 个") { open(ManageRoute.KeywordList) }
    }
    Panel {
        Toggle("同步给 AI 作为判断背景", useInAi, enabled = !busy) {
            vm.ai.saveUserProfile(saved, it)
        }
        Caption("开启后，AI 分析消息时会收到你保存的个人状态。")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileEditor(vm: UiViewModel) {
    val saved by vm.ai.userStatusProfile.collectAsStateWithLifecycle()
    val useInAi by vm.ai.useProfileInAi.collectAsStateWithLifecycle()
    val config by vm.ai.config.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val suggestions by vm.keywordSuggestions.collectAsStateWithLifecycle()
    var text by remember(saved) { mutableStateOf(saved) }
    fun edit(value: String) {
        text = value.take(300)
        vm.keywordSuggestions.value = null
    }

    Panel {
        FlatSectionLabel("选择常用状态或自行填写")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusKeywordPresets.presets.forEach { preset ->
                FilterChip(shape = chipShape, selected = text == preset.description, enabled = !busy,
                    onClick = { edit(preset.description) }, label = { Text(preset.label) })
            }
        }
        OutlinedTextField(text, ::edit, Modifier.fillMaxWidth(), shape = fieldShape, enabled = !busy, minLines = 2, maxLines = 5,
            label = { Text("工作、学习与生活环境") }, supportingText = { Text("${text.length} / 300") })
        Caption(when {
            !config.enabled -> "AI 已关闭，生成时保存状态并使用本地模板。"
            useInAi -> "生成时会保存状态并发送给 AI，可能计费。"
            else -> "同步已关闭，生成时仍会保存并发送状态给 AI，可能计费。"
        })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(enabled = !busy, onClick = { vm.generateKeywords(text) }) { Text("自动生成关键词") }
            if (text != saved) {
                TextButton(enabled = !busy, onClick = {
                    vm.ai.saveUserProfile(text, useInAi)
                    vm.notice("状态已保存")
                }) { Text("保存状态") }
            }
        }
        suggestions?.let { result ->
            var chosen by remember(result) { mutableStateOf(result.groups.flatMap { it.keywords }.toSet()) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Caption(listOfNotNull(if (result.fromAi) "AI 生成" else "本地模板", result.note,
                "已选 ${chosen.size} 项").joinToString(" · "))
            result.groups.forEach { group ->
                FlatSectionLabel(group.category)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.keywords.forEach { word ->
                        val active = word in chosen
                        FilterChip(shape = chipShape, selected = active, enabled = !busy, onClick = {
                            chosen = if (active) chosen - word else chosen + word
                        }, label = { Text(word) })
                    }
                }
            }
            val enabled = chosen.isNotEmpty() && !busy
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalButton(enabled = enabled, onClick = {
                    vm.applyGeneratedKeywords(chosen.toList(), replace = false)
                }) { Text("追加") }
                OutlinedButton(enabled = enabled, onClick = {
                    vm.applyGeneratedKeywords(chosen.toList(), replace = true)
                }) { Text("替换") }
                TextButton(onClick = { vm.keywordSuggestions.value = null }) { Text("收起") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KeywordList(vm: UiViewModel) {
    val keywords by vm.keywords.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var keyword by remember { mutableStateOf("") }
    var reset by remember { mutableStateOf(false) }
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(keyword, { keyword = it }, Modifier.weight(1f), shape = fieldShape,
                singleLine = true, label = { Text("新关键词") })
            FilledTonalButton(onClick = {
                vm.addKeyword(keyword)
                keyword = ""
            }, enabled = !busy && keyword.isNotBlank()) { Text("添加") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            keywords.forEach { word ->
                InputChip(enabled = !busy, selected = false, onClick = { vm.removeKeyword(word.id) },
                    shape = chipShape, label = { Text("${word.keyword} ×") })
            }
        }
        TextButton(onClick = { reset = true }) { Text("恢复默认关键词") }
    }
    if (reset) AlertDialog(onDismissRequest = { reset = false }, title = { Text("用默认关键词替换当前列表？") },
        confirmButton = { TextButton(onClick = { vm.resetKeywords(); reset = false }) { Text("恢复") } },
        dismissButton = { TextButton(onClick = { reset = false }) { Text("取消") } })
}

@Composable
internal fun RulesHub(vm: UiViewModel, open: (ManageRoute) -> Unit) {
    val policy by vm.ai.policy.collectAsStateWithLifecycle()
    val rules by vm.chats.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    Panel {
        Text("AI 外发授权", style = MaterialTheme.typography.titleMedium)
        Caption("AI 接收来源、正文、聊天类型和命中词，黑名单优先。")
        FlatSegments(listOf(
            AiOutboundPolicy.ALL_EXCEPT_BLACKLIST to "黑名单外全部允许",
            AiOutboundPolicy.WHITELIST_ONLY to "仅允许白名单"
        ), policy, vm.ai::setPolicy)
    }
    FolderGroup {
        FolderRow(ManageRoute.ChatRulesList.title, "已配置 ${rules.size} 条") { open(ManageRoute.ChatRulesList) }
        FolderDivider()
        FolderRow(ManageRoute.RecentChats.title, "${recent.size} 个会话") { open(ManageRoute.RecentChats) }
    }
}

@Composable
internal fun ChatRulesList(vm: UiViewModel) {
    val rules by vm.chats.collectAsStateWithLifecycle()
    var source by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf(RuleMatchTarget.CONVERSATION) }
    var value by remember { mutableStateOf("") }
    Panel {
        Caption("去除首尾空格后精确匹配，忽略大小写。")
        Choices(sources, source) { source = it }
        Choices(targets, target) { target = it }
        OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), shape = fieldShape,
            singleLine = true, label = { Text("匹配名称") })
        RuleButtons(value.isNotBlank()) { vm.addRule(value, it, target, source) }
    }
    if (rules.isEmpty()) Caption("暂无规则")
    rules.forEach { rule ->
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(rule.value)
                    val action = if (rule.action == RuleAction.BLACKLIST.name) "黑名单" else "白名单"
                    val scope = sources.find { it.first == rule.sourceType }?.second
                    Caption("$action · $scope · " + targets.find { it.first.name == rule.target }?.second)
                }
                TextButton(onClick = { vm.removeRule(rule.id) }) { Text("移除") }
            }
        }
    }
}

@Composable
internal fun RecentChats(vm: UiViewModel) {
    val recent by vm.recent.collectAsStateWithLifecycle()
    if (recent.isEmpty()) Caption("暂无最近会话")
    recent.forEach { chat ->
        Panel {
            Caption(sourceName(chat.sourceType))
            Text(chat.conversationLabel, maxLines = 2, overflow = TextOverflow.Ellipsis)
            RuleButtons(true) {
                vm.addRule(chat.conversationLabel, it, RuleMatchTarget.CONVERSATION, chat.sourceType)
            }
        }
    }
}

@Composable
private fun RuleButtons(enabled: Boolean, add: (RuleAction) -> Unit) {
    Row {
        TextButton(onClick = { add(RuleAction.WHITELIST) }, enabled = enabled, contentPadding = PaddingValues(6.dp)) { Text("加白") }
        TextButton(onClick = { add(RuleAction.BLACKLIST) }, enabled = enabled, contentPadding = PaddingValues(6.dp)) { Text("拉黑") }
    }
}
