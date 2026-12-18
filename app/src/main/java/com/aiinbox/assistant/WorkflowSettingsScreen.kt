package com.aiinbox.assistant

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

internal fun clockText(minutes: Int) = String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60)

internal fun durationText(minutes: Int) = if (minutes % 60 == 0) "${minutes / 60}小时" else "${minutes}分"

@Composable
internal fun BatchAndEscalation(vm: UiViewModel) {
    val saved by vm.ai.config.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var draft by remember(saved) { mutableStateOf(saved) }
    Panel {
        Toggle("批量分析", draft.batchAnalysisEnabled) { draft = draft.copy(batchAnalysisEnabled = it) }
        FlatSectionLabel("合并消息的等待时间")
        FlatSegments(listOf(5, 10, 20, 30).map { it to "${it}秒" }, draft.batchWindowSeconds) {
            draft = draft.copy(batchWindowSeconds = it)
        }
        Caption("每批最多 5 条，紧急消息优先单独处理。")
    }
    Panel {
        Text("进阶分析", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(draft.escalationModel, { draft = draft.copy(escalationModel = it) },
            Modifier.fillMaxWidth(), label = { Text("进阶模型名（可选）") }, singleLine = true)
        Caption("留空即可关闭。置信度低于阈值时，符合条件的消息可交给进阶模型复核，会额外消耗 AI 用量。")
        FlatSectionLabel("置信度阈值")
        FlatSegments(listOf(0.55, 0.65, 0.75).map { it to it.toString() }, draft.escalationConfidenceThreshold) {
            draft = draft.copy(escalationConfidenceThreshold = it)
        }
    }
    Button(onClick = {
        vm.saveBatchAndEscalation(draft.batchAnalysisEnabled, draft.batchWindowSeconds,
            draft.escalationModel, draft.escalationConfidenceThreshold)
    }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("保存策略") }
}

@Composable
internal fun Corrections(vm: UiViewModel) {
    val corrections by vm.corrections.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Caption("后续分析会参考最近的纠错偏好。这里展示最近 100 条，删除记录不会撤销已修改的消息重要度。")
        }
        if (corrections.isEmpty()) item { Panel { Text("暂无纠错记录") } }
        else item {
            TextButton(onClick = { confirm = true }, enabled = !busy, modifier = Modifier.heightIn(min = 56.dp)) {
                Text("清空纠错记录", color = MaterialTheme.colorScheme.error)
            }
        }
        items(corrections, key = { it.id }) { record ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${sourceName(record.sourceType)} · ${record.conversationLabel ?: "未知会话"}",
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text("原 ${record.previousPriority ?: "未分级"} → 改为 ${record.newPriority}")
                        Caption(time(record.createdAtMillis))
                    }
                    IconButton(onClick = { vm.deleteCorrection(record.id) }, enabled = !busy,
                        modifier = Modifier.size(56.dp)) { Icon(Icons.Default.Delete, "删除纠错记录") }
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("清空全部纠错记录？") },
        text = { Text("包括列表之外的记录。清空后无法恢复。") },
        confirmButton = { TextButton(onClick = { vm.clearCorrections(); confirm = false }, enabled = !busy) {
            Text("清空", color = MaterialTheme.colorScheme.error)
        } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
}

@Composable
private fun TimeStepper(label: String, minutes: Int, step: Int, enabled: Boolean, change: (Int) -> Unit) {
    val unit = if (step == 60) "1h" else "30m"
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("$label  ${clockText(minutes)}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        for (direction in listOf(-1, 1)) {
            TextButton(onClick = { change((minutes + step * direction + 1440) % 1440) },
                enabled = enabled, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(if (direction == 1) "+$unit" else "−$unit")
            }
        }
    }
}

@Composable
internal fun BriefingAndDnd(vm: UiViewModel) {
    val daily by vm.ai.dailyBriefing.collectAsStateWithLifecycle()
    val schedule by vm.ai.dnd.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val minutes = daily.hour * 60 + daily.minute
    fun setTime(value: Int) = vm.saveDailyBriefing(daily.copy(hour = value / 60, minute = value % 60))
    Panel {
        Toggle("自动生成每日简报", daily.enabled, !busy) { vm.saveDailyBriefing(daily.copy(enabled = it)) }
        Toggle("生成后发送通知", daily.notifyOnGenerate, !busy) {
            vm.saveDailyBriefing(daily.copy(notifyOnGenerate = it))
        }
        FlatSectionLabel("生成时间")
        FlatSegments(listOf(480, 750, 1230, 1320).map { it to clockText(it) }, minutes, ::setTime)
        TimeStepper("每天", minutes, 30, !busy, ::setTime)
        FilledTonalButton(onClick = { vm.generateBriefing() }, enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("立即生成今日简报") }
    }
    Panel {
        Toggle("勿扰模式", schedule.enabled, !busy) { vm.saveDnd(schedule.copy(enabled = it)) }
        Toggle("P0 紧急允许穿透勿扰", schedule.allowP0Breakthrough, !busy) {
            vm.saveDnd(schedule.copy(allowP0Breakthrough = it))
        }
        FlatSectionLabel("勿扰时段 · ${schedule.formatWindow()}")
        val presets = listOf(1380 to 450, 1350 to 480, 0 to 420)
        FlatSegments(presets.map { (start, end) ->
            (start to end) to "${clockText(start)}–\n${clockText(end)}"
        }, schedule.startMinute to schedule.endMinute) { (start, end) ->
            vm.saveDnd(schedule.copy(startMinute = start, endMinute = end))
        }
        TimeStepper("开始", schedule.startMinute, 60, !busy) { vm.saveDnd(schedule.copy(startMinute = it)) }
        TimeStepper("结束", schedule.endMinute, 60, !busy) { vm.saveDnd(schedule.copy(endMinute = it)) }
        if (schedule.startMinute == schedule.endMinute) Caption("起止时间相同，启用后将全天勿扰。")
    }
}

@Composable
internal fun TodoReminderSettings(vm: UiViewModel) {
    val policy by vm.ai.todoReminder.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    Panel {
        Toggle("待办截止提醒", policy.enabled, !busy) { vm.saveTodoReminder(policy.copy(enabled = it)) }
        Caption("仅提醒可识别截止时间的待办。系统约每 15 分钟检查一次。")
        FlatSectionLabel("提前提醒")
        FlatSegments(listOf(30, 120, 360, 1440).map { it to durationText(it) }, policy.leadMinutes) {
            vm.saveTodoReminder(policy.copy(leadMinutes = it))
        }
        FlatSectionLabel("重复提醒间隔")
        FlatSegments(listOf(30, 60, 120, 240).map { it to durationText(it) }, policy.repeatCooldownMinutes) {
            vm.saveTodoReminder(policy.copy(repeatCooldownMinutes = it))
        }
        FlatSectionLabel("每项最多提醒")
        FlatSegments(listOf(1, 2, 3, 5).map { it to "${it}次" }, policy.maxRemindCount) {
            vm.saveTodoReminder(policy.copy(maxRemindCount = it))
        }
    }
    FilledTonalButton(onClick = vm::checkTodoRemindersNow, enabled = !busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("立即检查到期提醒") }
}
