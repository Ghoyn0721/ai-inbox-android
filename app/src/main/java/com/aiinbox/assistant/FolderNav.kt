package com.aiinbox.assistant

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aiinbox.core.contract.PriorityLevel

// Each page has one parent, so a single stable key restores the entire stack.
sealed interface ManageRoute {
    val key: String
    val title: String
    val parent: ManageRoute?

    data object Root : ManageRoute {
        override val key = "root"
        override val title = "管理"
        override val parent: ManageRoute? = null
    }

    sealed class Page(
        override val key: String,
        override val title: String,
        override val parent: ManageRoute = Root
    ) : ManageRoute

    data object AccountSync : Page("account-sync", "账号与电脑同步")
    data object SetupGuide : Page("setup-guide", "新手配置向导")
    data object AiModel : Page("model", "模型与密钥")
    data object AiBudget : Page("budget", "用量与预算")
    data object BatchAndEscalation : Page("batch", "批量与进阶策略")
    data object Corrections : Page("corrections", "纠错记录与偏好")
    data object ProfileAndKeywords : Page("profile", "画像与关键词")
    data object Sources : Page("sources", "采集来源")
    data object RulesHub : Page("rules", "屏蔽与黑白名单")
    data object AlertsHub : Page("alerts", "弹窗与铃声提醒")
    data object BriefingAndDnd : Page("briefing-dnd", "每日简报与勿扰")
    data object TodoReminderSettings : Page("todo-reminders", "待办截止提醒")
    data object Appearance : Page("appearance", "外观与主题色")
    data object StatusOverview : Page("status", "运行状态与诊断")
    data object Storage : Page("storage", "存储与数据清理")

    data object ProfileEditor : Page("profile-editor", "个人状态与自动生词", ProfileAndKeywords)
    data object KeywordList : Page("keywords", "已启用关键词", ProfileAndKeywords)
    data object ChatRulesList : Page("chat-rules", "全部会话规则", RulesHub)
    data object GroupNoiseFilter : Page("group-noise", "群聊注水屏蔽", RulesHub)
    data object RecentChats : Page("recent", "按群聊快速分级", RulesHub)
    data class AlertChannelDetail(val priority: PriorityLevel) :
        Page("alert-${priority.name}", "${priority.name} 提醒设置", AlertsHub) {
        init {
            require(priority == PriorityLevel.P0 || priority == PriorityLevel.P1)
        }
    }
    data object EventLogs : Page("logs", "监听事件日志", StatusOverview)
    data object DiagnosticsExport : Page("diagnostics", "采集选项与数据导出", StatusOverview)

    companion object {
        private val routes by lazy {
            listOf(Root, AccountSync, SetupGuide, AiModel, AiBudget, BatchAndEscalation, Corrections, ProfileAndKeywords,
                Sources, RulesHub, AlertsHub, BriefingAndDnd, TodoReminderSettings,
                Appearance, StatusOverview, Storage, ProfileEditor, KeywordList, ChatRulesList,
                GroupNoiseFilter, RecentChats, AlertChannelDetail(PriorityLevel.P0), AlertChannelDetail(PriorityLevel.P1),
                EventLogs, DiagnosticsExport).associateBy { it.key }
        }

        fun fromKey(key: String?): ManageRoute = routes[key] ?: Root
    }
}

fun ManageRoute.trail(): List<ManageRoute> = generateSequence(this) { it.parent }.toList().asReversed()
fun ManageRoute.breadcrumb(): List<String> = trail().dropLast(1).map { it.title }
fun ManageRoute.push(child: ManageRoute): ManageRoute = if (child.parent == this) child else this
fun ManageRoute.pop(): ManageRoute = parent ?: ManageRoute.Root
fun ManageRoute.reset(): ManageRoute = ManageRoute.Root

@Composable
internal fun FolderGroup(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        if (title != null) {
            Text(title, Modifier.padding(start = 4.dp, bottom = 8.dp),
                style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = colors.surface,
            border = BorderStroke(1.dp, colors.outlineVariant), tonalElevation = 0.dp, shadowElevation = 0.dp) {
            Column(content = content)
        }
    }
}

@Composable
internal fun FolderRow(
    title: String, subtitle: String? = null, icon: ImageVector? = null,
    leadingDot: Color? = null, badge: String? = null, onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (icon != null) {
            Box(Modifier.size(32.dp).background(colors.surfaceContainer, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            }
        } else if (leadingDot != null) {
            Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(14.dp).background(leadingDot, CircleShape))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (badge != null) Caption(badge)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}

@Composable
internal fun FolderDivider() {
    HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
}

@Composable
internal fun SubPageHeader(route: ManageRoute, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 8.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
        Column(Modifier.weight(1f)) {
            val parents = route.breadcrumb()
            if (parents.size >= 2) Caption(parents.joinToString(" / "))
            Text(route.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}
