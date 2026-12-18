package com.aiinbox.assistant

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiinbox.core.contract.DeadlineParser
import com.aiinbox.core.contract.PriorityLevel
import com.aiinbox.core.contract.TodoStatus
import com.aiinbox.core.database.TodoEntity
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val snoozeFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm")

@Composable
internal fun TodosScreen(vm: UiViewModel, openMessage: (Long) -> Unit) {
    val open by vm.openTodos.collectAsStateWithLifecycle()
    val snoozed by vm.snoozedTodos.collectAsStateWithLifecycle()
    val done by vm.doneTodos.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val selectedId by vm.selectedTodoId.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(TodoStatus.OPEN) }
    var creating by rememberSaveable { mutableStateOf(false) }
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(60_000)
            value = System.currentTimeMillis()
        }
    }
    val visible = when (filter) {
        TodoStatus.OPEN -> open
        TodoStatus.SNOOZED -> snoozed
        TodoStatus.DONE -> done
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("待办", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold)
            IconButton(onClick = { creating = true }, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Default.Add, "新建待办")
            }
        }
        FlatSegments(listOf(TodoStatus.OPEN to "进行中 (${open.size})", TodoStatus.SNOOZED to "已延迟 (${snoozed.size})",
            TodoStatus.DONE to "已完成 (${done.size})"), filter) { filter = it }
        key(filter) {
            LazyColumn(contentPadding = PaddingValues(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (visible.isEmpty()) item {
                    Panel {
                        Caption(when (filter) {
                            TodoStatus.OPEN -> "暂无进行中的待办。点右上角加号新建，也可以从消息详情添加。"
                            TodoStatus.SNOOZED -> "暂无延迟的待办"
                            TodoStatus.DONE -> "完成的待办会收在这里。"
                        })
                    }
                }
                items(visible, key = { it.id }) { todo ->
                    TodoCard(todo, now, busy, { vm.toggleTodoDone(todo) }, { vm.selectedTodoId.value = todo.id })
                }
            }
        }
    }
    val selected = selectedId?.let { id ->
        open.find { it.id == id } ?: snoozed.find { it.id == id } ?: done.find { it.id == id }
    }
    if (selectedId != null) {
        LaunchedEffect(selectedId) {
            creating = false
            selectedId?.let { vm.checkTodoExists(it) }
        }
        selected?.let { todo ->
            LaunchedEffect(todo.id) { filter = TodoStatus.valueOf(todo.status) }
            key(todo.id) { TodoSheet(vm, todo, busy, now, openMessage) { vm.selectedTodoId.value = null } }
        }
    } else if (creating) {
        val draft = remember { TodoDraft() }
        AlertDialog(onDismissRequest = { creating = false },
            title = { Text("新建待办") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    TodoFields(draft, now)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && draft.title.isNotBlank(), onClick = {
                    vm.createManualTodo(draft.title, draft.priority, draft.deadlineText)
                    filter = TodoStatus.OPEN
                    creating = false
                }) { Text("创建") }
            },
            dismissButton = { TextButton(onClick = { creating = false }) { Text("取消") } })
    }
}

@Composable
internal fun TodoToggle(done: Boolean, busy: Boolean, toggle: () -> Unit) {
    IconButton(onClick = toggle, enabled = !busy, modifier = Modifier.size(56.dp)) {
        if (done) Icon(Icons.Default.CheckCircle, "重新打开", tint = MaterialTheme.colorScheme.primary)
        else Box(Modifier.size(21.dp).border(2.dp, MaterialTheme.colorScheme.onSurfaceVariant, CircleShape)
            .semantics { contentDescription = "标记完成" })
    }
}

@Composable
private fun TodoCard(todo: TodoEntity, now: Long, busy: Boolean, toggle: () -> Unit, edit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val style = priorityDisplay(todo.priority)
    val done = todo.status == TodoStatus.DONE.name
    val overdue = !done && todo.deadlineAtMillis?.let { it < now } == true
    Surface(onClick = edit, shape = RoundedCornerShape(14.dp), color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant), tonalElevation = 0.dp, shadowElevation = 0.dp) {
        Row(Modifier.fillMaxWidth().drawBehind {
            if (todo.priority == "P0" || todo.priority == "P1") {
                drawRect(style.accent, size = Size(3.dp.toPx(), size.height))
            }
        }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            TodoToggle(done, busy, toggle)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(7.dp).background(style.accent, CircleShape))
                    Text(style.label, style = MaterialTheme.typography.labelMedium, color = style.foreground)
                    Caption(if (todo.isManual) "· 手动" else "· 来自消息")
                }
                Text(todo.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                    color = if (done) colors.onSurfaceVariant else colors.onSurface,
                    textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None)
                todo.deadlineText?.let {
                    Text("${if (overdue) "已逾期" else "截止"} · $it", style = MaterialTheme.typography.bodySmall,
                        color = if (overdue) priorityDisplay("P0").foreground else colors.onSurfaceVariant)
                }
                if (todo.status == TodoStatus.SNOOZED.name) todo.snoozedUntilMillis?.let {
                    val until = snoozeFormat.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
                    Text("延迟至 $until", Modifier.background(colors.surfaceContainerLow, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp), color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

private class TodoDraft(todo: TodoEntity? = null) {
    var title by mutableStateOf(todo?.title.orEmpty())
    var priority by mutableStateOf(todo?.priority?.let(PriorityLevel::valueOf) ?: PriorityLevel.P1)
    var deadline by mutableStateOf(todo?.deadlineText.orEmpty())
    val deadlineText get() = deadline.takeIf { it.isNotBlank() }
}

@Composable
private fun TodoFields(draft: TodoDraft, anchor: Long) {
    OutlinedTextField(draft.title, { draft.title = it }, Modifier.fillMaxWidth(), label = { Text("标题") })
    FlatSectionLabel(if (draft.priority == PriorityLevel.P3) "重要度 · 当前 P3" else "重要度")
    FlatSegments(listOf(PriorityLevel.P0, PriorityLevel.P1, PriorityLevel.P2).map { it to it.name },
        draft.priority) { draft.priority = it }
    OutlinedTextField(draft.deadline, { draft.deadline = it }, Modifier.fillMaxWidth(),
        label = { Text("截止时间（可选）") }, placeholder = { Text("明天 18:00 或 12月20日 20:00") })
    if (draft.deadlineText != null && DeadlineParser.parseMillis(draft.deadlineText, anchor) == null) {
        Caption("无法识别截止时间，将保留原文，不安排截止提醒。")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TodoSheet(vm: UiViewModel, todo: TodoEntity, busy: Boolean, now: Long,
    openMessage: (Long) -> Unit, close: () -> Unit) {
    val draft = remember { TodoDraft(todo) }
    var confirm by remember { mutableStateOf(false) }
    val done = todo.status == TodoStatus.DONE.name
    val action = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("编辑待办", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            TodoFields(draft, todo.createdAtMillis)
            Button(onClick = {
                vm.updateTodo(todo, draft.title, draft.priority, draft.deadlineText)
                close()
            }, enabled = !busy && draft.title.isNotBlank(), modifier = action) { Text("保存修改") }
            HorizontalDivider()
            if (!done) {
                FlatSectionLabel("延迟至")
                val local = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
                val tonight = local.toLocalDate().atTime(20, 0).atZone(local.zone)
                val tomorrow = local.toLocalDate().plusDays(1).atTime(9, 0).atZone(local.zone)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((label, target) in listOf("+1 小时" to null, "今晚 20:00" to tonight,
                        "明早 09:00" to tomorrow)) {
                        FilledTonalButton(onClick = {
                            val until = target?.toInstant()?.toEpochMilli() ?: (System.currentTimeMillis() + 3_600_000L)
                            vm.snoozeTodo(todo.id, until)
                            close()
                        }, enabled = !busy && (target == null || target.isAfter(local)),
                            modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                            contentPadding = PaddingValues(4.dp)) {
                            Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            OutlinedButton(onClick = { vm.toggleTodoDone(todo); close() }, enabled = !busy, modifier = action) {
                Text(if (done) "重新打开" else "标记完成")
            }
            todo.sourceMessageId?.let { id ->
                TextButton(onClick = { openMessage(id) }, modifier = action) { Text("查看原始消息") }
            }
            TextButton(onClick = { confirm = true }, enabled = !busy, modifier = action) {
                Text("删除待办", color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("删除这条待办？") }, text = { Text("删除后无法恢复。") },
        confirmButton = { TextButton(onClick = { vm.deleteTodo(todo.id); close() }, enabled = !busy) {
            Text("删除", color = MaterialTheme.colorScheme.error)
        } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
}
