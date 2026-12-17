package com.aiinbox.assistant

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiinbox.core.database.MessageWithAnalysis
import com.aiinbox.core.contract.PriorityLevel
import com.aiinbox.core.contract.RuleAction
import com.aiinbox.core.contract.RuleMatchTarget
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val levels = PriorityLevel.entries.map { it.name }

@Composable
internal fun Messages(vm: UiViewModel) {
    val priority by vm.priorityFilter.collectAsStateWithLifecycle()
    val source by vm.sourceFilter.collectAsStateWithLifecycle()
    val counts by vm.priorityCounts.collectAsStateWithLifecycle()
    val grouped by vm.groupByPriority.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val selected by vm.detail.collectAsStateWithLifecycle()
    val sections = remember(grouped, messages) {
        if (grouped) messages.groupBy { it.analysis?.priority?.takeIf(levels::contains) } else emptyMap()
    }
    val listState = rememberLazyListState()
    LaunchedEffect(priority, source, grouped, query) { listState.scrollToItem(0) }
    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Column {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PriorityFilter.entries.forEach { option ->
                        val style = priorityDisplay(option.priority)
                        val label = when (option) {
                            PriorityFilter.ALL -> "全部"
                            PriorityFilter.PENDING -> "待分析/异常"
                            else -> style.label
                        }
                        val count = option.count(counts)
                        val highlight = option == PriorityFilter.P0 && count > 0
                        val active = priority == option
                        FilterChip(selected = active, onClick = { vm.priorityFilter.value = option },
                            shape = CircleShape,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = if (highlight) style.background else Color.Transparent,
                                labelColor = if (highlight) style.foreground else MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedContainerColor = style.background, selectedLabelColor = style.foreground),
                            border = if (active) BorderStroke(1.dp, style.accent) else null,
                            label = { Text("$label $count") })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SourceFilter.entries.forEach { option ->
                            FilterChip(selected = option == source, onClick = { vm.sourceFilter.value = option },
                                label = { Text(option.label) })
                        }
                    }
                    AssistChip(onClick = { vm.groupByPriority.value = !grouped },
                        label = { Text(if (grouped) "按时间" else "按重要程度分组", style = MaterialTheme.typography.labelSmall) })
                }
                OutlinedTextField(query, { vm.query.value = it }, Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    singleLine = true, placeholder = { Text("搜索会话、发送者、正文或摘要") },
                    leadingIcon = { Icon(Icons.Default.Search, null) }, shape = MaterialTheme.shapes.large)
            }
        }
        if (messages.isEmpty()) item {
            Panel {
                val unfiltered = query.isBlank() && priority == PriorityFilter.ALL && source == SourceFilter.ALL
                Text(if (unfiltered) "暂无消息" else "没有匹配的记录")
                Caption("在「状态」中检查授权并发送自测通知，或调整筛选条件。")
            }
        }
        fun rows(group: List<MessageWithAnalysis>) {
            items(group, key = { it.message.id }) { item ->
                MessageRow(item) { vm.selected.value = item.message.id }
            }
        }
        if (grouped) {
            for (level in levels + listOf(null)) {
                val group = sections[level] ?: continue
                item(key = "header_$level") {
                    val style = priorityDisplay(level)
                    val label = if (level == null) "未分析/其他" else style.label
                    Text("$label · ${group.size}", Modifier.padding(top = 6.dp), color = style.foreground,
                        style = MaterialTheme.typography.titleSmall)
                }
                rows(group)
            }
        } else rows(messages)
    }
    selected?.let { key(it.message.id) { Details(vm, it) { vm.selected.value = null } } }
}

@Composable
private fun Pill(style: BadgeStyle) {
    Surface(shape = CircleShape, color = style.background, contentColor = style.foreground) {
        Text(style.label, Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
    }
}

private val clockFormat = DateTimeFormatter.ofPattern("HH:mm")
private val dateFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private fun compactTime(millis: Long): String {
    val instant = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    return instant.format(if (instant.toLocalDate() == LocalDate.now()) clockFormat else dateFormat)
}

@Composable
private fun AnalysisBadge(item: MessageWithAnalysis) {
    val a = item.analysis
    val tag = when (a?.status) {
        "CACHE_HIT" -> "缓存"
        "ANALYZED" -> "AI"
        "LOCAL_FALLBACK" -> "本地"
        else -> null
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Pill(priorityDisplay(a?.priority, a?.status))
        Pill(sourceDisplay(item.message.sourceType))
        Text(listOfNotNull(tag, compactTime(item.message.receivedAtMillis)).joinToString(" · "),
            Modifier.weight(1f), textAlign = TextAlign.End,
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MessageRow(item: MessageWithAnalysis, onClick: () -> Unit) {
    val m = item.message
    val a = item.analysis
    val style = priorityDisplay(a?.priority, a?.status)
    val important = a?.priority == "P0" || a?.priority == "P1"
    val quiet = a?.priority == "P3"
    val colors = MaterialTheme.colorScheme
    val badges = buildList {
        if (m.sender == null) add("发送者未提供")
        when (m.captureStatus) {
            "BODY_HIDDEN" -> add("正文已隐藏")
            "SENSITIVE_REDACTED" -> add("敏感内容已脱敏")
            "MEDIA_PLACEHOLDER" -> add("媒体占位")
            "PARTIAL" -> add("不完整")
            "GROUP_SUMMARY" -> add("通知摘要")
        }
        if ((m.foldedCount ?: 0) > 1) add("折叠 ${m.foldedCount} 条")
        if (m.duplicateCount > 0) add("重复 ${m.duplicateCount} 次")
    }
    Surface(onClick = onClick, shape = MaterialTheme.shapes.large,
        color = if (quiet) colors.surfaceContainer else colors.surface) {
        Column(Modifier.fillMaxWidth().drawBehind {
            if (important) {
                val inset = 16.dp.toPx()
                drawRoundRect(style.accent, Offset(0f, inset), Size(4.dp.toPx(), size.height - inset * 2),
                    CornerRadius(2.dp.toPx()))
            }
        }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AnalysisBadge(item)
            val label = m.groupName ?: m.conversationLabel ?: m.sender ?: "会话未提供"
            Text(label, fontWeight = if (quiet) FontWeight.Normal else FontWeight.SemiBold,
                color = if (quiet) colors.onSurfaceVariant else colors.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (m.sender != null && m.sender != label) Caption("发送者 · ${m.sender}")
            val summary = a?.summary?.takeIf(String::isNotBlank)
            if (summary != null) {
                Text(summary, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (quiet) FontWeight.Normal else FontWeight.SemiBold,
                    color = if (quiet) colors.onSurfaceVariant else colors.onSurface)
            }
            m.body?.takeUnless { it == summary }?.let {
                Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            a?.deadline?.takeIf(String::isNotBlank)?.let { Pill(style.copy(label = "截止 · $it")) }
            a?.suggestedAction?.takeIf(String::isNotBlank)?.let {
                Text("建议 · $it", maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = colors.primary)
            }
            if (badges.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    badges.forEach {
                        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant) {
                            Text(it, Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Details(vm: UiViewModel, item: MessageWithAnalysis, close: () -> Unit) {
    val m = item.message
    val a = item.analysis
    val busy by vm.busy.collectAsStateWithLifecycle()
    val target = when {
        !m.conversationLabel.isNullOrBlank() -> RuleMatchTarget.CONVERSATION
        !m.groupName.isNullOrBlank() -> RuleMatchTarget.GROUP
        else -> RuleMatchTarget.SENDER
    }
    val value = when (target) {
        RuleMatchTarget.CONVERSATION -> m.conversationLabel
        RuleMatchTarget.GROUP -> m.groupName
        else -> m.sender
    }.orEmpty()
    var confirm by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val fields = listOf(
        "本地 ID" to m.id,
        "来源" to m.sourceType,
        "包名" to m.packageName,
        "notificationKey" to m.notificationKey,
        "通知 ID" to m.notificationId,
        "通知标签" to m.notificationTag,
        "groupKey" to m.groupKey,
        "会话类型" to m.chatType,
        "会话" to m.conversationLabel,
        "群名" to m.groupName,
        "发送者" to m.sender,
        "正文" to m.body,
        "原始标题" to m.rawTitle,
        "原始文本" to m.rawText,
        "接收时间（ms）" to m.receivedAtMillis,
        "消息时间（ms）" to m.sourceMessageTimeMillis,
        "折叠条数" to m.foldedCount,
        "采集状态" to m.captureStatus,
        "内容类型" to m.contentKind,
        "解析备注" to m.parseNotes,
        "去重指纹" to m.dedupeFingerprint,
        "重复次数" to m.duplicateCount,
        "首次入库（ms）" to m.firstSeenAtMillis,
        "最后出现（ms）" to m.lastSeenAtMillis,
    )
    ModalBottomSheet(onDismissRequest = close) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnalysisBadge(item)
                    Text(a?.summary ?: "消息详情", style = MaterialTheme.typography.titleLarge)
                    a?.reason?.let { Text("依据 · $it") }
                    Text("截止时间 · ${a?.deadline ?: "未提及"}")
                    if (a?.priority != null) {
                        Text("需要行动 · " + if (a.actionRequired) "是" else "否")
                        Text("建议 · ${a.suggestedAction ?: "无"}")
                        Text("原句 · ${a.originalQuote.orEmpty()}")
                        val confidenceText = a.confidence?.let { "%.0f%%".format(it * 100) } ?: "未知"
                        Caption("置信度 $confidenceText · ${a.modelName ?: "本地规则"}")
                        Caption("输入 ${a.promptTokens} / 输出 ${a.completionTokens} tokens · USD %.6f".format(a.estimatedCostUsd))
                    }
                    a?.errorMessage?.let { Caption("异常 · $it") }
                    Button(onClick = { vm.reanalyze(m.id) }, enabled = !busy) { Text("重新分析") }
                    if (value.isNotBlank()) {
                        Caption("规则对象 · $value")
                        Row {
                            TextButton(onClick = { vm.addRule(value, RuleAction.WHITELIST, target, m.sourceType) },
                                enabled = !busy) { Text("加白名单") }
                            TextButton(onClick = { vm.addRule(value, RuleAction.BLACKLIST, target, m.sourceType) },
                                enabled = !busy) { Text("拉黑") }
                        }
                    }
                    TextButton(onClick = { confirm = true }, enabled = !busy) {
                        Text("删除此消息", color = MaterialTheme.colorScheme.error)
                    }
                    HorizontalDivider()
                    Text("原始通知字段", style = MaterialTheme.typography.titleMedium)
                }
            }
            items(fields) { (key, value) ->
                SelectionContainer {
                    Column {
                        Caption(key)
                        Text(value?.toString() ?: "未提供")
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Caption("诊断元数据")
                    TextButton(onClick = { clipboard.setText(AnnotatedString(m.diagnosticMetaJson)) }) { Text("复制 JSON") }
                }
                Text(m.diagnosticMetaJson, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("删除消息和对应分析？") },
        confirmButton = { TextButton(onClick = { vm.delete(m.id) }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
}
