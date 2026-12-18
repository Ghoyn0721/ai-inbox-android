package com.aiinbox.assistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.aiinbox.assistant.analysis.LivePipelineState
import com.aiinbox.assistant.analysis.LiveStage
import com.aiinbox.core.database.TodayDashboardStats
import kotlin.math.roundToInt
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.geometry.Size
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
internal fun ListeningPill(access: Boolean, status: ConnectionStatus, sources: Int, openStatus: () -> Unit) {
    val connected = access && status == ConnectionStatus.CONNECTED
    val tint = when {
        !access -> priorityDisplay("P0").foreground
        connected -> sourceDisplay("WECHAT").foreground
        else -> priorityDisplay("P1").foreground
    }
    val label = when {
        !access -> "未授权"
        connected -> "监听中 · $sources 来源"
        else -> "等待连接"
    }
    Row(Modifier.clip(CircleShape).background(tint.copy(alpha = 0.10f))
        .clickable(role = Role.Button, onClickLabel = "查看运行状态", onClick = openStatus)) {
        Row(Modifier.padding(horizontal = 9.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            val pulse = if (connected) {
                rememberInfiniteTransition(label = "监听状态").animateFloat(
                    initialValue = 0.42f, targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(1350), RepeatMode.Reverse), label = "监听指示灯")
            } else null
            Box(Modifier.size(8.dp).graphicsLayer { alpha = pulse?.value ?: 1f }.background(tint, CircleShape))
            Text(label, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun LiveStrip() {
    val banner by LivePipelineState.banner.collectAsStateWithLifecycle()
    AnimatedVisibility(visible = banner != null) {
        val event = banner ?: return@AnimatedVisibility
        Surface(onClick = LivePipelineState::dismiss, color = MaterialTheme.colorScheme.secondaryContainer,
            shape = MaterialTheme.shapes.medium, modifier = Modifier.padding(bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (event.stage != LiveStage.DONE) {
                    CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
                }
                Text("${sourceName(event.sourceType)} · ${event.title} · ${event.detail}", Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("关闭", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun TodaySummary(stats: TodayDashboardStats, onFocus: () -> Unit) {
    val total = stats.todayTotal
    val noise = if (total == 0L) 0 else ((stats.todayP3 + stats.todaySkipped) * 100.0 / total).roundToInt()
    val colors = MaterialTheme.colorScheme
    val number = SpanStyle(color = colors.onSurface, fontWeight = FontWeight.Bold)
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        color = colors.surface, border = BorderStroke(1.dp, colors.outlineVariant)) {
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(buildAnnotatedString {
                    append("今日 ")
                    withStyle(number) { append("$total") }
                    append("  ·  滤噪 ")
                    withStyle(number) { append("$noise%") }
                }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Text("待关注 ${stats.todayP0 + stats.todayP1}",
                    Modifier.clip(RoundedCornerShape(8.dp)).background(colors.primaryContainer)
                        .clickable(role = Role.Button, onClickLabel = "查看全部来源的重点消息", onClick = onFocus)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                    color = colors.onPrimaryContainer)
            }
            val counts = listOf(stats.todayP0, stats.todayP1, stats.todayP2, stats.todayP3 + stats.todayOther)
            Row(Modifier.fillMaxWidth().height(4.dp).background(colors.surfaceVariant).semantics {
                contentDescription = "今日共 $total 条，P0 紧急 ${stats.todayP0}，P1 重要 ${stats.todayP1}，" +
                    "P2 参考 ${stats.todayP2}，P3 闲聊 ${stats.todayP3}，其他 ${stats.todayOther}"
            }) {
                counts.forEachIndexed { index, count ->
                    if (count > 0) {
                        val color = priorityDisplay(levels[index]).accent
                        Box(Modifier.weight(count.toFloat()).fillMaxHeight()
                            .background(if (index == 3) color.copy(alpha = 0.45f) else color))
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewPill(label: String, active: Boolean, count: Long = 0, urgent: Boolean = false, click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val crimson = priorityDisplay("P0")
    val fill = when {
        active && urgent -> crimson.foreground
        active -> colors.primary
        urgent -> crimson.background
        else -> colors.surfaceContainer
    }
    val ink = when {
        active && urgent -> crimson.background
        active -> colors.onPrimary
        urgent -> crimson.foreground
        else -> colors.onSurfaceVariant
    }
    Box(Modifier.height(32.dp).clip(RoundedCornerShape(8.dp)).background(fill)
        .selectable(active, role = Role.Tab, onClick = click).padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center) {
        Text(if (count > 0) "$label $count" else label, color = ink, style = MaterialTheme.typography.labelLarge,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun SourceAndGrouping(source: SourceFilter, grouped: Boolean, onSource: (SourceFilter) -> Unit,
    toggleGrouping: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f, fill = false)) {
                Row(Modifier.height(32.dp).clip(shape).background(colors.surfaceContainer)
                    .clickable(role = Role.Button) { open = true }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("来源 · ${source.label}", Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = colors.surface) {
                    SourceFilter.entries.forEach { option ->
                        DropdownMenuItem(text = { Text(option.label) }, onClick = {
                            open = false
                            onSource(option)
                        }, trailingIcon = {
                            if (option == source) Icon(Icons.Default.Check, "已选", tint = colors.primary)
                        })
                    }
                }
            }
            if (source != SourceFilter.ALL) {
                Icon(Icons.Default.Close, "清除来源筛选", Modifier.size(32.dp).clip(CircleShape)
                    .clickable(role = Role.Button) { onSource(SourceFilter.ALL) }.padding(7.dp),
                    tint = colors.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(6.dp))
        Row(Modifier.height(32.dp).clip(shape)
            .background(if (grouped) colors.primaryContainer else colors.surfaceContainer)
            .toggleable(grouped, role = Role.Switch) { toggleGrouping() }.padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (grouped) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = colors.onPrimaryContainer)
            Text("按重要度分组", style = MaterialTheme.typography.labelMedium,
                color = if (grouped) colors.onPrimaryContainer else colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun Messages(vm: UiViewModel, searching: Boolean, closeSearch: () -> Unit) {
    val priority by vm.priorityFilter.collectAsStateWithLifecycle()
    val source by vm.sourceFilter.collectAsStateWithLifecycle()
    val counts by vm.priorityCounts.collectAsStateWithLifecycle()
    val grouped by vm.groupByPriority.collectAsStateWithLifecycle()
    val focusMode by vm.focusMode.collectAsStateWithLifecycle()
    val dashboard by vm.todayDashboard.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val selected by vm.detail.collectAsStateWithLifecycle()
    val canFocus = priority == PriorityFilter.ALL && query.isBlank()
    val focus = focusMode && canFocus
    var expanded by remember(focus, source) { mutableStateOf(false) }
    val sections = remember(focus, grouped, messages) {
        if (focus || grouped) messages.groupBy { item ->
            item.analysis?.priority?.takeIf { it in levels && (!focus || it == "P0" || it == "P1") }
        } else emptyMap()
    }
    fun showFocus() {
        closeSearch()
        vm.focusMode.value = true
        vm.groupByPriority.value = false
        vm.priorityFilter.value = PriorityFilter.ALL
        expanded = false
    }
    AnimatedVisibility(visible = searching || query.isNotEmpty()) {
        val requester = remember { FocusRequester() }
        OutlinedTextField(query, { vm.query.value = it },
            Modifier.fillMaxWidth().padding(bottom = 8.dp).focusRequester(requester),
            singleLine = true, placeholder = { Text("搜索会话、发送者、正文或摘要") },
            trailingIcon = { IconButton(onClick = closeSearch) { Icon(Icons.Default.Close, "清空并关闭搜索") } },
            shape = RoundedCornerShape(12.dp))
        LaunchedEffect(Unit) { requester.requestFocus() }
    }
    LiveStrip()
    val listState = rememberLazyListState()
    LaunchedEffect(priority, source, grouped, query, focus) { listState.scrollToItem(0) }
    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TodaySummary(dashboard) {
                    vm.sourceFilter.value = SourceFilter.ALL
                    showFocus()
                }
                val scroll = rememberScrollState()
                LaunchedEffect(focus) { if (focus) scroll.scrollTo(0) }
                Row(Modifier.horizontalScroll(scroll).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ViewPill("重点", focus, counts.p0Count + counts.p1Count, click = ::showFocus)
                    ViewPill("全部", !focusMode && !grouped && priority == PriorityFilter.ALL) {
                        vm.focusMode.value = false
                        vm.groupByPriority.value = false
                        vm.priorityFilter.value = PriorityFilter.ALL
                    }
                    PriorityFilter.entries.filterNot { it == PriorityFilter.ALL }.forEach { option ->
                        val label = option.priority ?: "待处理"
                        val count = when (option) {
                            PriorityFilter.P0, PriorityFilter.P1 -> option.count(counts)
                            else -> 0L
                        }
                        ViewPill(label, priority == option, count, urgent = option == PriorityFilter.P0 && count > 0) {
                            vm.priorityFilter.value = option
                            vm.focusMode.value = false
                        }
                    }
                }
                SourceAndGrouping(source, grouped, onSource = { vm.sourceFilter.value = it }) {
                    vm.focusMode.value = false
                    vm.groupByPriority.value = !grouped
                }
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
        if (focus || grouped) {
            for (level in levels + listOf(null)) {
                val group = sections[level] ?: continue
                if (focus && level == null) {
                    item(key = "drawer") {
                        Surface(onClick = { expanded = !expanded }, shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("已收纳低优先级 · ${group.size} 条",
                                    Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                                Text(if (expanded) "收起" else "展开", color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    if (expanded) rows(group)
                    continue
                }
                if (grouped) item(key = "header_$level") {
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
private val dateFormat = DateTimeFormatter.ofPattern("MM-dd")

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
    val level = a?.priority
    val style = priorityDisplay(level, a?.status)
    val important = level == "P0" || level == "P1"
    val colors = MaterialTheme.colorScheme
    val fill = when (level) {
        "P0" -> style.background
        "P3" -> colors.surfaceContainer
        else -> colors.surface
    }
    val outline = if (level == "P0") style.accent.copy(alpha = 0.35f) else colors.outlineVariant
    val summary = a?.summary?.trim()?.takeIf(String::isNotEmpty)
    val body = m.body?.trim()?.takeIf(String::isNotEmpty)
    val note = when (m.captureStatus) {
        "BODY_HIDDEN" -> "正文已隐藏"
        "SENSITIVE_REDACTED" -> "敏感内容已脱敏"
        "MEDIA_PLACEHOLDER" -> "媒体占位"
        else -> null
    }
    Surface(onClick = onClick, shape = RoundedCornerShape(10.dp), color = fill, border = BorderStroke(1.dp, outline)) {
        Column(Modifier.fillMaxWidth().drawBehind {
            if (important) drawRect(style.accent, size = Size(3.dp.toPx(), size.height))
        }.padding(horizontal = 14.dp, vertical = if (important) 13.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (important) 5.dp else 3.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val tag = when {
                    important -> style.label
                    level == "P2" || level == "P3" -> level
                    a?.status == "FAILED" -> "失败"
                    a?.status == "SKIPPED" -> "跳过"
                    else -> "待分析"
                }
                Box(Modifier.size(6.dp).background(style.accent, CircleShape))
                Text(tag, style = MaterialTheme.typography.labelMedium, color = style.foreground,
                    fontWeight = if (important) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                val label = m.groupName ?: m.conversationLabel ?: m.sender ?: "会话未提供"
                Text("· ${sourceName(m.sourceType)} · $label", Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(compactTime(m.receivedAtMillis), style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant, maxLines = 1)
            }
            Text(summary ?: body ?: "正文未提供", maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = if (important) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                fontWeight = when {
                    important -> FontWeight.SemiBold
                    level == "P2" -> FontWeight.Medium
                    else -> FontWeight.Normal
                },
                color = if (level == "P3") colors.onSurfaceVariant else colors.onSurface)
            if (important && summary != null && body != null && body != summary) {
                Text(body, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            val deadline = a?.deadline?.takeIf(String::isNotBlank)
            val action = a?.suggestedAction?.takeIf(String::isNotBlank)
            if (deadline != null || action != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (deadline != null) {
                        Text("截止 $deadline", Modifier.weight(1f, fill = false), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = style.foreground,
                            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                    if (action != null) {
                        Text("建议：$action", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = colors.primary)
                    }
                }
            }
            note?.let { Caption(it) }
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
    ModalBottomSheet(onDismissRequest = close, containerColor = MaterialTheme.colorScheme.surface) {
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
