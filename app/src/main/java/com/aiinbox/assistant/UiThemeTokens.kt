package com.aiinbox.assistant

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

internal fun sourceName(source: String) = when (source) {
    "WECHAT" -> "微信"
    "WECOM" -> "企业微信"
    "QQ" -> "QQ"
    "QQ_MAIL" -> "QQ邮箱"
    "GMAIL" -> "Gmail"
    "SELF_TEST" -> "自测"
    else -> source
}

internal data class BadgeStyle(val label: String, val foreground: Color, val background: Color,
    val accent: Color = foreground)

@Composable
internal fun sourceDisplay(source: String): BadgeStyle {
    val dark = isSystemInDarkTheme()
    val foreground = when (source) {
        "WECHAT" -> if (dark) Color(0xFF89DAB4) else Color(0xFF146545)
        "WECOM" -> if (dark) Color(0xFFA6BFFA) else Color(0xFF315A9D)
        "QQ" -> if (dark) Color(0xFF8FD4EA) else Color(0xFF14627B)
        "QQ_MAIL" -> if (dark) Color(0xFFC9B8ED) else Color(0xFF60488B)
        "GMAIL" -> if (dark) Color(0xFFE7ABAC) else Color(0xFF894148)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    return BadgeStyle(sourceName(source), foreground, foreground.copy(alpha = if (dark) 0.14f else 0.08f))
}

@Composable
internal fun priorityDisplay(level: String?, status: String? = null): BadgeStyle {
    val dark = isSystemInDarkTheme()
    val scheme = MaterialTheme.colorScheme
    return when (level) {
        "P0" -> if (dark) BadgeStyle("P0 紧急", Color(0xFFFF8A80), Color(0xFF3B1E20))
            else BadgeStyle("P0 紧急", Color(0xFFB3261E), Color(0xFFFDECEC), Color(0xFFD92D20))
        "P1" -> if (dark) BadgeStyle("P1 重要", Color(0xFFFFCA6B), Color(0xFF382A14))
            else BadgeStyle("P1 重要", Color(0xFF865100), Color(0xFFFEF4E6), Color(0xFFC27803))
        "P2" -> if (dark) BadgeStyle("P2 参考", Color(0xFF9CC7E6), Color(0xFF1C2D3A))
            else BadgeStyle("P2 参考", Color(0xFF2B5876), Color(0xFFEAF2F8))
        "P3" -> if (dark) BadgeStyle("P3 闲聊", Color(0xFF9AA4B2), Color(0xFF22272D))
            else BadgeStyle("P3 闲聊", Color(0xFF606A7F), Color(0xFFF0F2F4), Color(0xFF667085))
        else -> {
            val label = when (status) {
                "FAILED" -> "分析失败"
                "SKIPPED" -> "已跳过"
                else -> "待分析"
            }
            BadgeStyle(label, scheme.onSurfaceVariant, scheme.surfaceVariant)
        }
    }
}
