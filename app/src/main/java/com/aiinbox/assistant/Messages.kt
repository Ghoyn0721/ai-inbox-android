package com.aiinbox.assistant

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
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
import com.aiinbox.core.contract.MessageFilterEngine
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
            Box(Modifier.size(8.dp).background(tint, CircleShape))
            Text(label, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun LiveStrip() {
    val banner by LivePipelineState.banner.collectAsStateWithLifecycle()
    val active = banner?.takeUnless { it.stage == LiveStage.DONE }
    AnimatedVisibility(visible = active != null) {
        val event = active ?: return@AnimatedVisibility
        Surface(onClick = LivePipelineState::dismiss, color = MaterialTheme.colorScheme.secondaryContainer,
            shape = MaterialTheme.shapes.medium, modifier = Modifier.padding(bottom = 8.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
                Text("${sourceName(event.sourceType)} · ${event.title} · ${event.detail}", Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("关闭", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun TodaySummary(stats: TodayDashboardStats, access: Boolean, onClick: () -> Unit) {
    val total = stats.todayTotal
    val noise = if (total == 0L) 0 else ((stats.todayP3 + stats.todaySkipped) * 100.0 / total).roundToInt()
    val colors = MaterialTheme.colorScheme
    val number = SpanStyle(color = colors.onSurface, fontWeight = FontWeight.Bold)
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(buildAnnotatedString {
                append("今日 ")
                withStyle(number) { append("$total") }
                append(" 条 · 滤噪 ")
                withStyle(number) { append("$noise%") }
            }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (access) "待关注 ${stats.todayP0 + stats.todayP1}" else "监听未授权",
                Modifier.clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                color = if (access) colors.primary else priorityDisplay("P0").foreground)
        }
        val counts = listOf(stats.todayP0, stats.todayP1, stats.todayP2, stats.todayP3 + stats.todayOther)
        Row(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(colors.surfaceVariant).semantics {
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

private enum class InboxFolder(val title: String, val filter: PriorityFilter = PriorityFilter.ALL) {
    FOCUS("重点关注"), ALL("全部消息"), GROUPED("按重要度分组"), PENDING("待处理 / 异常", PriorityFilter.PENDING),
    P0("P0 紧急", PriorityFilter.P0), P1("P1 重要", PriorityFilter.P1),
    P2("P2 参考", PriorityFilter.P2), P3("P3 闲聊", PriorityFilter.P3)
}

@Composable
private fun UiViewModel.currentFolder(): InboxFolder {
    val priority by priorityFilter.collectAsStateWithLifecycle()
    val grouped by groupByPriority.collectAsStateWithLifecycle()
    val focus by focusMode.collectAsStateWithLifecycle()
    return when {
        priority != PriorityFilter.ALL -> InboxFolder.entries.first { it.filter == priority }
        grouped -> InboxFolder.GROUPED
        focus -> InboxFolder.FOCUS
        else -> InboxFolder.ALL
    }
}

private fun UiViewModel.selectFolder(folder: InboxFolder) {
    focusMode.value = folder == InboxFolder.FOCUS
    groupByPriority.value = folder == InboxFolder.GROUPED
    priorityFilter.value = folder.filter
}

@Composable
private fun DrawerEntry(
    label: String, active: Boolean, count: Long? = null, dot: Color? = null, check: Boolean = false,
    click: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(if (active) colors.primaryContainer else Color.Transparent)
        .selectable(active, role = Role.RadioButton, onClick = click)
        .heightIn(min = 56.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dot != null) Box(Modifier.size(9.dp).background(dot, CircleShape))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) colors.onPrimaryContainer else colors.onSurface)
        if (count != null) Caption(count.toString())
        if (check && active) Icon(Icons.Default.Check, "已选", Modifier.size(18.dp), tint = colors.primary)
    }
}

@Composable
private fun DrawerSection(title: String, content: @Composable () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button) { expanded = !expanded }
        .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        FlatSectionLabel(title)
        Spacer(Modifier.weight(1f))
        Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            if (expanded) "收起" else "展开", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    AnimatedVisibility(expanded) { Column(Modifier.selectableGroup()) { content() } }
}

@Composable
internal fun ColumnScope.MessageFolders(vm: UiViewModel, close: () -> Unit, manage: (ManageRoute) -> Unit) {
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val runtime by ListenerRuntimeState.snapshot.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val counts by vm.priorityCounts.collectAsStateWithLifecycle()
    val source by vm.sourceFilter.collectAsStateWithLifecycle()
    val current = vm.currentFolder()
    fun select(folder: InboxFolder) {
        vm.selectFolder(folder)
        close()
    }

    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("消息收件箱", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        ListeningPill(permissions.access, runtime.connectionStatus, settings.enabledSourceCount) {
            manage(ManageRoute.StatusOverview)
        }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        Text("视图", Modifier.padding(start = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.selectableGroup()) {
            InboxFolder.entries.filter { it.filter.priority == null }.forEach { folder ->
                val count = when (folder) {
                    InboxFolder.FOCUS -> counts.p0Count + counts.p1Count
                    InboxFolder.GROUPED -> null
                    else -> folder.filter.count(counts)
                }
                DrawerEntry(folder.title, current == folder, count) { select(folder) }
            }
        }
        Spacer(Modifier.height(16.dp))
        DrawerSection("按重要度") {
            InboxFolder.entries.filter { it.filter.priority != null }.forEach { folder ->
                DrawerEntry(folder.title, current == folder, folder.filter.count(counts),
                    dot = priorityDisplay(folder.filter.priority).accent) { select(folder) }
            }
        }
        DrawerSection("信息来源") {
            SourceFilter.entries.forEach { option ->
                DrawerEntry(if (option == SourceFilter.QQ_MAIL) "QQ 邮箱" else option.label,
                    source == option, check = true) {
                    vm.sourceFilter.value = option
                    close()
                }
            }
        }
    }
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().padding(12.dp).heightIn(min = 56.dp)
        .clickable(role = Role.Button) { manage(ManageRoute.Root) }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Default.Settings, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("设置与管理", style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun Messages(vm: UiViewModel, openDrawer: () -> Unit, openStatus: () -> Unit) {
    val folder = vm.currentFolder()
    val source by vm.sourceFilter.collectAsStateWithLifecycle()
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val dashboard by vm.todayDashboard.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val selected by vm.detail.collectAsStateWithLifecycle()
    val focus = folder == InboxFolder.FOCUS && query.isBlank()
    val grouped = folder == InboxFolder.GROUPED
    val filtered = source != SourceFilter.ALL || folder.filter != PriorityFilter.ALL || grouped
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val searching = searchOpen || query.isNotEmpty()
    var expanded by remember(focus, source) { mutableStateOf(false) }
    val sections = remember(focus, grouped, messages) {
        if (focus || grouped) messages.groupBy { item ->
            item.analysis?.priority?.takeIf { it in levels && (!focus || it == "P0" || it == "P1") }
        } else emptyMap()
    }
    fun closeSearch() {
        vm.query.value = ""
        searchOpen = false
    }
    fun reset() {
        closeSearch()
        vm.sourceFilter.value = SourceFilter.ALL
        vm.selectFolder(InboxFolder.FOCUS)
        expanded = false
    }

    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = openDrawer) { Icon(Icons.Default.Menu, "打开消息目录") }
        Column(Modifier.weight(1f)) {
            Text(folder.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (source != SourceFilter.ALL) Caption(source.label)
        }
        IconButton(onClick = { if (searching) closeSearch() else searchOpen = true }) {
            Icon(Icons.Default.Search, if (searching) "关闭搜索" else "搜索消息")
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        AnimatedVisibility(visible = searching) {
            val requester = remember { FocusRequester() }
            OutlinedTextField(query, { vm.query.value = it },
                Modifier.fillMaxWidth().padding(bottom = 8.dp).focusRequester(requester),
                singleLine = true, placeholder = { Text("搜索会话、发送者、正文或摘要") },
                trailingIcon = { IconButton(onClick = ::closeSearch) { Icon(Icons.Default.Close, "清空并关闭搜索") } },
                shape = RoundedCornerShape(14.dp))
            LaunchedEffect(Unit) { requester.requestFocus() }
        }
        LiveStrip()
    }
    val listState = rememberLazyListState()
    LaunchedEffect(folder, source, query) { listState.scrollToItem(0) }
    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
        item {
            TodaySummary(dashboard, permissions.access) {
                if (permissions.access) reset() else openStatus()
            }
        }
        if (filtered) item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                val label = if (source == SourceFilter.ALL) folder.title else "${folder.title} · ${source.label}"
                Text(label, Modifier.weight(1f, fill = false).background(MaterialTheme.colorScheme.surfaceContainer,
                    CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = ::reset) { Text("重置回重点") }
            }
        }
        if (messages.isEmpty()) item {
            Panel {
                Text(if (query.isBlank() && !filtered) "暂无消息" else "没有匹配的记录",
                    style = MaterialTheme.typography.titleMedium)
                if (permissions.access) {
                    TextButton(onClick = openDrawer) { Text("打开左侧目录切换视图") }
                } else {
                    Caption("开启通知使用权后，收件箱才能接收新消息。")
                    TextButton(onClick = openStatus) { Text("检查监听授权") }
                }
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
                        Surface(onClick = { expanded = !expanded }, shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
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
        "LOCAL_FILTERED" -> "已滤噪".takeIf { a.priority == "P3" }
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
    Surface(onClick = onClick, shape = RoundedCornerShape(14.dp), color = fill, border = BorderStroke(1.dp, outline)) {
        Column(Modifier.fillMaxWidth().drawBehind {
            if (important) drawRect(style.accent, size = Size(3.dp.toPx(), size.height))
        }.padding(horizontal = 16.dp, vertical = if (important) 16.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (important) 8.dp else 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val tag = when {
                    important -> style.label
                    a?.status == "LOCAL_FILTERED" && level == "P3" -> "P3 · 已滤噪"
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun Details(vm: UiViewModel, item: MessageWithAnalysis, close: () -> Unit) {
    val m = item.message
    val a = item.analysis
    val busy by vm.busy.collectAsStateWithLifecycle()
    val groupNoise by vm.ai.groupNoise.collectAsStateWithLifecycle()
    val isGroup = m.chatType == "GROUP"
    val isDirectIm = m.chatType == "DIRECT" && MessageFilterEngine.DIRECT_IM_SOURCES.any { it.name == m.sourceType }
    val protected = isDirectIm && groupNoise.protectDirectChats
    val rules by vm.chats.collectAsStateWithLifecycle()
    val target = when {
        isGroup && !m.groupName.isNullOrBlank() &&
            rules.conversationRule(m.sourceType, m.groupName.orEmpty(), true)?.target == RuleMatchTarget.GROUP.name ->
            RuleMatchTarget.GROUP
        !m.conversationLabel.isNullOrBlank() -> RuleMatchTarget.CONVERSATION
        !m.groupName.isNullOrBlank() -> RuleMatchTarget.GROUP
        else -> RuleMatchTarget.SENDER
    }
    val value = when (target) {
        RuleMatchTarget.CONVERSATION -> m.conversationLabel
        RuleMatchTarget.GROUP -> m.groupName
        else -> m.sender
    }.orEmpty().trim()
    fun setRule(action: RuleAction) {
        vm.setConversationRule(value, action, target, m.sourceType)
    }
    var addingWord by remember(m.id) { mutableStateOf(false) }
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
                    FlatSectionLabel("纠正重要度")
                    FlatSegments(levels.map { it to it }, a?.priority) { level ->
                        if (!busy && level != a?.priority) {
                            vm.correctPriority(m.id, PriorityLevel.valueOf(level))
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.reanalyze(m.id) }, enabled = !busy,
                            modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("重新分析") }
                        FilledTonalButton(onClick = { vm.createTodoFromMessage(m.id); close() }, enabled = !busy,
                            modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text("转为待办") }
                    }
                    if (protected) Caption("私聊已受保护（默认不屏蔽，优先直通分析）")
                    if (isGroup) {
                        val hasGroupName = target != RuleMatchTarget.SENDER && value.isNotBlank()
                        FlatSectionLabel(if (hasGroupName) "群聊快捷管理 · $value" else "群聊快捷管理")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (hasGroupName) {
                                AssistChip(onClick = { setRule(RuleAction.KEYWORDS_ONLY) }, enabled = !busy,
                                    label = { Text("该群仅看关键词") })
                                AssistChip(onClick = { setRule(RuleAction.BLACKLIST) }, enabled = !busy,
                                    label = { Text("屏蔽整个群") })
                            }
                            AssistChip(onClick = { addingWord = true }, enabled = !busy, label = { Text("加群屏蔽词") })
                            if (hasGroupName) AssistChip(onClick = { setRule(RuleAction.WHITELIST) }, enabled = !busy,
                                label = { Text("设白名单") })
                        }
                    } else if (value.isNotBlank()) {
                        Caption("规则对象 · $value")
                        Row {
                            TextButton(onClick = { setRule(RuleAction.WHITELIST) }, enabled = !busy) { Text("加白名单") }
                            if (!protected) TextButton(onClick = { setRule(RuleAction.BLACKLIST) },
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
    if (addingWord) {
        var word by remember(m.id) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { addingWord = false }, title = { Text("加群屏蔽词") },
            text = {
                OutlinedTextField(word, { word = it }, singleLine = true, label = { Text("例如：拼单、开黑") },
                    supportingText = { Text("适用于所有群聊，不影响私聊。") })
            },
            confirmButton = {
                TextButton(enabled = word.isNotBlank(), onClick = {
                    vm.addGroupMuteKeyword(word)
                    addingWord = false
                }) { Text("添加") }
            },
            dismissButton = { TextButton(onClick = { addingWord = false }) { Text("取消") } })
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("删除消息和对应分析？") },
        confirmButton = { TextButton(onClick = { vm.delete(m.id) }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
}
