package com.aiinbox.assistant

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiinbox.core.contract.*
import com.aiinbox.core.database.ChatRuleEntity
import com.aiinbox.core.database.ConversationCandidate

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
internal fun Sources(vm: UiViewModel, includeDebug: Boolean = true) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    FolderGroup("即时通讯与协作") {
        SourceToggle("微信", settings.captureWeChat) { vm.save(settings.copy(captureWeChat = it)) }
        FolderDivider()
        SourceToggle("企业微信", settings.captureWeCom) { vm.save(settings.copy(captureWeCom = it)) }
        FolderDivider()
        SourceToggle("QQ / TIM", settings.captureQq) { vm.save(settings.copy(captureQq = it)) }
        FolderDivider()
        SourceToggle("钉钉", settings.captureDingTalk) { vm.save(settings.copy(captureDingTalk = it)) }
        FolderDivider()
        SourceToggle("Discord", settings.captureDiscord) { vm.save(settings.copy(captureDiscord = it)) }
    }
    FolderGroup("电子邮箱") {
        SourceToggle("QQ 邮箱", settings.captureQqMail) { vm.save(settings.copy(captureQqMail = it)) }
        FolderDivider()
        SourceToggle("Gmail", settings.captureGmail) { vm.save(settings.copy(captureGmail = it)) }
    }
    FolderGroup("开发与协作") {
        SourceToggle("GitHub", settings.captureGitHub) { vm.save(settings.copy(captureGitHub = it)) }
    }
    if (includeDebug) FolderGroup("调试") {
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
    val noise by vm.ai.groupNoise.collectAsStateWithLifecycle()
    val rules by vm.chats.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    Panel {
        Toggle("私聊免屏蔽保护", noise.protectDirectChats) {
            vm.saveGroupNoise(noise.copy(protectDirectChats = it))
        }
        Caption("开启后，微信、企业微信、QQ、钉钉和 Discord 私聊不参与群注水屏蔽，也不受黑名单和仅白名单限制。")
    }
    FolderGroup {
        val categories = GroupNoiseCategory.entries.count(noise::filters)
        val shield = if (noise.enabled) "已开启 $categories 类" else "已关闭 · 已选 $categories 类"
        FolderRow(ManageRoute.GroupNoiseFilter.title, "$shield · ${noise.customMuteKeywords.size} 个屏蔽词") {
            open(ManageRoute.GroupNoiseFilter)
        }
        FolderDivider()
        FolderRow(ManageRoute.RecentChats.title,
            "${recent.count { it.chatType == "GROUP" }} 个群聊 · ${recent.count { it.isDirectIm }} 个私聊") {
            open(ManageRoute.RecentChats)
        }
        FolderDivider()
        FolderRow(ManageRoute.ChatRulesList.title, "已配置 ${rules.size} 条") { open(ManageRoute.ChatRulesList) }
    }
    Panel {
        Text("AI 外发授权", style = MaterialTheme.typography.titleMedium)
        FlatSegments(listOf(
            AiOutboundPolicy.ALL_EXCEPT_BLACKLIST to "黑名单外全部允许",
            AiOutboundPolicy.WHITELIST_ONLY to "仅允许白名单"
        ), policy, vm.ai::setPolicy)
        Caption(if (noise.protectDirectChats) "开启 AI 后，受保护的私聊即使在仅白名单模式下也会发送给 AI。"
            else "AI 接收来源、正文、聊天类型和命中词，黑名单优先。")
        Caption("同一会话近 5 分钟内的前文也按外发规则筛选，最多发送 3 条，每条最多 120 字。")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GroupNoiseFilter(vm: UiViewModel) {
    val noise by vm.ai.groupNoise.collectAsStateWithLifecycle()
    var word by rememberSaveable { mutableStateOf("") }
    Panel {
        Toggle("开启群聊注水屏蔽", noise.enabled) { vm.saveGroupNoise(noise.copy(enabled = it)) }
        Toggle("命中重要关键词或 @所有人 时自动豁免", noise.exemptImportantKeywordsAndMentionAll) {
            vm.saveGroupNoise(noise.copy(exemptImportantKeywordsAndMentionAll = it))
        }
        Caption("仅对群聊生效，绝不影响私聊；被滤除的注水消息记为 P3 收入底部折叠条，零 AI 费用。")
    }
    Panel {
        Text("常见生活注水场景", style = MaterialTheme.typography.titleMedium)
        GroupNoiseCategory.entries.forEach { category ->
            Column {
                Toggle(category.label, noise.filters(category)) { checked ->
                    vm.saveGroupNoise(when (category) {
                        GroupNoiseCategory.SHORT_ACK_AND_CHATTER -> noise.copy(filterShortAckAndChatter = checked)
                        GroupNoiseCategory.PROMO_AND_BARGAIN -> noise.copy(filterPromoAndBargain = checked)
                        GroupNoiseCategory.REDPACKET_AND_CHECKIN -> noise.copy(filterRedPacketAndCheckin = checked)
                        GroupNoiseCategory.SYSTEM_AND_JOIN_LEAVE -> noise.copy(filterSystemAndJoinLeave = checked)
                    })
                }
                Caption(category.examples)
            }
        }
    }
    Panel {
        Text("自定义群聊屏蔽词", style = MaterialTheme.typography.titleMedium)
        Caption("点击场景批量添加。所有群聊共用，点击词条即可移除。")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GroupNoisePresets.packs.forEach { pack ->
                AssistChip(onClick = { vm.addGroupMutePack(pack) }, label = { Text(pack.label) }, shape = chipShape)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(word, { word = it }, Modifier.weight(1f), shape = fieldShape,
                singleLine = true, label = { Text("新屏蔽词") })
            FilledTonalButton(onClick = {
                vm.addGroupMuteKeyword(word)
                word = ""
            }, enabled = word.isNotBlank()) { Text("添加") }
        }
        if (noise.customMuteKeywords.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                noise.customMuteKeywords.forEach { keyword ->
                    InputChip(selected = false, onClick = { vm.removeGroupMuteKeyword(keyword) },
                        shape = chipShape, label = { Text("$keyword ×") })
                }
            }
        }
    }
}

private val ruleLabels = mapOf(
    RuleAction.WHITELIST to "白名单",
    RuleAction.KEYWORDS_ONLY to "仅看关键词",
    RuleAction.BLACKLIST to "黑名单"
)

@OptIn(ExperimentalLayoutApi::class)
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
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ruleLabels.forEach { (action, label) ->
                TextButton(enabled = value.isNotBlank(), onClick = {
                    vm.setConversationRule(value, action, target, source)
                    value = ""
                }) { Text(label) }
            }
        }
        Caption("仅看关键词只对群聊生效，@所有人 也会放行。")
    }
    if (rules.isEmpty()) Caption("暂无规则")
    rules.forEach { rule ->
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(rule.value)
                    val action = ruleLabels.getValue(RuleAction.valueOf(rule.action))
                    val scope = sources.find { it.first == rule.sourceType }?.second
                    Caption("$action · $scope · " + targets.find { it.first.name == rule.target }?.second)
                }
                TextButton(onClick = { vm.removeRule(rule.id) }) { Text("移除") }
            }
        }
    }
}

internal fun List<ChatRuleEntity>.conversationRule(source: String, name: String, group: Boolean): ChatRuleEntity? =
    firstOrNull {
        it.enabled && it.sourceType == source && it.value.trim().equals(name.trim(), ignoreCase = true) &&
            (it.target == RuleMatchTarget.CONVERSATION.name || (group && it.target == RuleMatchTarget.GROUP.name))
    }

private val ConversationCandidate.isDirectIm: Boolean
    get() = chatType == "DIRECT" && MessageFilterEngine.DIRECT_IM_SOURCES.any { it.name == sourceType }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecentChats(vm: UiViewModel) {
    val recent by vm.recent.collectAsStateWithLifecycle()
    val rules by vm.chats.collectAsStateWithLifecycle()
    val noise by vm.ai.groupNoise.collectAsStateWithLifecycle()
    val groups = recent.filter { it.chatType == "GROUP" }
    val directs = recent.filter { it.isDirectIm }
    var showGroups by rememberSaveable { mutableStateOf(true) }
    FlatSegments(listOf(true to "群聊 (${groups.size})", false to "私聊 (${directs.size})"), showGroups) {
        showGroups = it
    }
    val chats = if (showGroups) groups else directs
    if (chats.isEmpty()) Caption(if (showGroups) "暂无最近群聊" else "暂无最近私聊")
    chats.forEach { chat ->
        val name = chat.conversationLabel.trim()
        val rule = rules.conversationRule(chat.sourceType, name, showGroups)
        val target = rule?.let { RuleMatchTarget.valueOf(it.target) } ?: RuleMatchTarget.CONVERSATION
        val protected = !showGroups && noise.protectDirectChats
        val status = when {
            protected -> "私聊默认受保护"
            rule?.action == RuleAction.BLACKLIST.name && showGroups -> "已屏蔽整群"
            rule != null -> ruleLabels.getValue(RuleAction.valueOf(rule.action))
            showGroups && noise.enabled -> "默认滤噪"
            else -> "默认"
        }
        fun setRule(action: RuleAction?) {
            vm.setConversationRule(name, action, target, chat.sourceType)
        }
        Panel {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Caption(sourceName(chat.sourceType))
                    Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Text(status, Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showGroups) {
                    AssistChip(onClick = { setRule(RuleAction.KEYWORDS_ONLY) }, label = { Text("仅看关键词") })
                    AssistChip(onClick = { setRule(RuleAction.BLACKLIST) }, label = { Text("屏蔽整群") })
                    AssistChip(onClick = { setRule(RuleAction.WHITELIST) }, label = { Text("白名单") })
                } else {
                    AssistChip(onClick = { setRule(RuleAction.WHITELIST) }, label = { Text("加白名单") })
                    if (!protected) AssistChip(onClick = { setRule(RuleAction.BLACKLIST) }, label = { Text("拉黑") })
                }
                if (rule != null) TextButton(onClick = { setRule(null) }) { Text("恢复默认") }
            }
        }
    }
}
