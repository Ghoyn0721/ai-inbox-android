package com.aiinbox.assistant

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiinbox.core.ai.BriefingCodec
import com.aiinbox.core.contract.BriefingEntry
import com.aiinbox.core.contract.DailyBriefingGenerator
import com.aiinbox.core.database.DailyBriefingEntity
import com.aiinbox.core.database.TodayDashboardStats
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val briefingClock = DateTimeFormatter.ofPattern("HH:mm")

@Composable
internal fun BriefingScreen(vm: UiViewModel, openMessage: (Long) -> Unit, openTodos: () -> Unit, openStatus: () -> Unit) {
    val latest by vm.latestBriefing.collectAsStateWithLifecycle()
    val recent by vm.recentBriefings.collectAsStateWithLifecycle()
    val todos by vm.activeTodos.collectAsStateWithLifecycle()
    val stats by vm.todayDashboard.collectAsStateWithLifecycle()
    val usage by vm.usage.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var date by rememberSaveable { mutableStateOf<String?>(null) }
    val entity = recent.find { it.briefingDate == date } ?: latest
    val content = remember(entity) { entity?.let { BriefingCodec.decode(it.contentJson) } }
    val cost = String.format(Locale.ROOT, "$%.4f", usage.todayCostUsd)
    fun refresh() {
        date = null
        vm.generateBriefing()
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        BriefingHeader(vm, openStatus, !busy, ::refresh)
        LazyColumn(contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (recent.size > 1) item {
                BriefingDates(recent, entity?.briefingDate) { date = it }
            }
            item {
                Panel {
                    if (entity == null || content == null) {
                        Text(if (entity == null) "欢迎回来" else "这份简报暂时无法读取",
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("今天已收到 ${stats.todayTotal} 条消息，${stats.todayP0} 条紧急、${stats.todayP1} 条重要。还有 ${todos.size} 项待办。")
                        Button(onClick = ::refresh, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                            Text("生成今日简报")
                        }
                    } else {
                        val generated = Instant.ofEpochMilli(entity.generatedAtMillis).atZone(ZoneId.systemDefault())
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(entity.briefingDate, style = MaterialTheme.typography.labelLarge)
                            Text(if (entity.fromAi) "AI 整理" else "本地整理",
                                Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Caption("${briefingClock.format(generated)} 生成")
                        }
                        Text(content.headline, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        with(content.stats) {
                            Text("消息 $totalMessages · 紧急 $urgentCount · 重要 $importantCount · 待办 $openTodoCount · 今日估算 $cost",
                                Modifier.horizontalScroll(rememberScrollState()), maxLines = 1,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = ::refresh, enabled = !busy, modifier = Modifier.heightIn(min = 56.dp)) {
                                Text("立即刷新简报")
                            }
                            TextButton(onClick = {
                                val clipboard = context.getSystemService(ClipboardManager::class.java)
                                val copied = runCatching {
                                    checkNotNull(clipboard).setPrimaryClip(ClipData.newPlainText("每日简报",
                                        DailyBriefingGenerator.renderPlainText(content)))
                                }.isSuccess
                                vm.notice(if (copied) "简报文本已复制" else "无法复制简报")
                            }, modifier = Modifier.heightIn(min = 56.dp)) { Text("复制文本") }
                        }
                    }
                }
            }
            if (content != null && content.urgentItems.isNotEmpty()) item {
                BriefingSection("今日紧急事项", content.urgentItems, openMessage)
            }
            if (todos.isNotEmpty()) item {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("尚未完成的待办", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = openTodos, modifier = Modifier.heightIn(min = 56.dp)) { Text("全部待办") }
                    }
                    Column {
                        todos.take(5).forEach { todo ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                TodoToggle(false, busy) { vm.toggleTodoDone(todo) }
                                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                    Text(todo.title, style = MaterialTheme.typography.bodyMedium)
                                    todo.deadlineText?.let { Caption("截止 · $it") }
                                }
                            }
                        }
                    }
                }
            }
            if (content != null) {
                val sections = listOf("即将截止" to content.upcomingDeadlines, "考试与课程" to content.examAndCourseItems,
                    "值得关注的机会" to content.opportunityItems, "其他重要与参考" to content.otherImportantItems)
                    .filter { it.second.isNotEmpty() }
                items(sections) { (title, entries) -> BriefingSection(title, entries, openMessage) }
                if (sections.isEmpty() && content.urgentItems.isEmpty() && todos.isEmpty()) item {
                    Panel { Caption("这份简报暂无需要关注的事项。") }
                }
            }
            item { TodayProcessing(stats, usage.todayCalls, cost) }
        }
    }
}

@Composable
private fun BriefingHeader(vm: UiViewModel, openStatus: () -> Unit, enabled: Boolean, refresh: () -> Unit) {
    val permissions by vm.permissions.collectAsStateWithLifecycle()
    val runtime by ListenerRuntimeState.snapshot.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("今日简报", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        ListeningPill(permissions.access, runtime.connectionStatus, settings.enabledSourceCount, openStatus)
        IconButton(onClick = refresh, enabled = enabled, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Default.Refresh, "刷新今日简报")
        }
    }
}

@Composable
private fun BriefingDates(recent: List<DailyBriefingEntity>, date: String?, select: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(recent, key = { it.briefingDate }) { row ->
            val selected = row.briefingDate == date
            val colors = MaterialTheme.colorScheme
            Surface(selected = selected, onClick = { select(row.briefingDate) }, shape = CircleShape,
                border = BorderStroke(1.dp, colors.outlineVariant),
                color = if (selected) colors.primaryContainer else colors.surface,
                contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant) {
                Text(row.briefingDate.takeLast(5), Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun BriefingSection(title: String, entries: List<BriefingEntry>, openMessage: (Long) -> Unit) {
    Panel {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Column {
            entries.forEachIndexed { index, entry ->
                val id = entry.messageId
                val action = if (id == null) Modifier else Modifier.clickable(role = Role.Button,
                    onClickLabel = "查看原始消息") { openMessage(id) }
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().then(action).heightIn(min = 56.dp).padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val style = priorityDisplay(entry.priority?.name)
                    Box(Modifier.padding(top = 7.dp).size(8.dp).background(style.accent, CircleShape))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(entry.title, style = MaterialTheme.typography.bodyLarge)
                        entry.summaryNote?.let { Caption(it) }
                        entry.deadline?.let { Text("截止 · $it", color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TodayProcessing(stats: TodayDashboardStats, calls: Long, cost: String) {
    val noise = if (stats.todayTotal == 0L) 0 else
        ((stats.todayP3 + stats.todaySkipped) * 100.0 / stats.todayTotal).roundToInt()
    Panel {
        Text("今日处理统计", style = MaterialTheme.typography.titleMedium)
        val values = listOf("总消息" to stats.todayTotal.toString(), "滤噪率" to "$noise%",
            "AI 调用" to "$calls 次", "预估费用 USD" to cost)
        values.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                pair.forEach { (label, value) ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Caption(label)
                        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
