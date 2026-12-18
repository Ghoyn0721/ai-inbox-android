package com.aiinbox.assistant

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

enum class UiThemePreset(val label: String, val swatchHex: Long) {
    SLATE("静谧蓝灰", 0xFF2E5A78),
    INK("极简墨黑", 0xFF1F2328),
    FOREST("森系青绿", 0xFF1F6E58),
    INDIGO("鸢尾靛蓝", 0xFF3F4FA6),
    TERRACOTTA("暖陶琥珀", 0xFF9F4E30),
    PLUM("暮色梅紫", 0xFF6A498A);

    companion object {
        fun fromName(raw: String?): UiThemePreset = entries.firstOrNull { it.name == raw } ?: SLATE
    }
}

enum class UiDarkMode(val label: String) {
    SYSTEM("跟随系统"), LIGHT("浅色"), DARK("深色");

    companion object {
        fun fromName(raw: String?): UiDarkMode = entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}

internal val LocalIsDarkTheme = staticCompositionLocalOf { false }

private data class Accents(
    val primary: Color, val onPrimary: Color,
    val container: Color, val onContainer: Color,
    val secondary: Color, val onSecondary: Color
)

private fun UiThemePreset.accents(dark: Boolean): Accents {
    val swatch = Color(swatchHex)
    return when (this) {
        UiThemePreset.SLATE -> if (dark) Accents(Color(0xFF9CC7E6), Color(0xFF0A2D42),
            Color(0xFF203F55), Color(0xFFD1EBFF), Color(0xFF293B49), Color(0xFFD1E4F2))
        else Accents(swatch, Color.White, Color(0xFFDBECF8), Color(0xFF173D57), Color(0xFFE4EDF4), Color(0xFF25455C))
        UiThemePreset.INK -> if (dark) Accents(Color(0xFFE6EDF3), Color(0xFF191D23),
            Color(0xFF383F49), Color(0xFFF2F5F9), Color(0xFF30363F), Color(0xFFDFE5ED))
        else Accents(swatch, Color.White, Color(0xFFE0E4EA), Color(0xFF191E25), Color(0xFFE9ECF0), Color(0xFF303742))
        UiThemePreset.FOREST -> if (dark) Accents(Color(0xFF8AD4B9), Color(0xFF062F25),
            Color(0xFF174538), Color(0xFFC3F5E3), Color(0xFF243E37), Color(0xFFD2EEE4))
        else Accents(swatch, Color.White, Color(0xFFD5F1E6), Color(0xFF124534), Color(0xFFE1F0EA), Color(0xFF224B3E))
        UiThemePreset.INDIGO -> if (dark) Accents(Color(0xFFB2BCFA), Color(0xFF16205B),
            Color(0xFF303D78), Color(0xFFE1E5FF), Color(0xFF303755), Color(0xFFDAE0FF))
        else Accents(swatch, Color.White, Color(0xFFE0E5FF), Color(0xFF202E76), Color(0xFFE9ECFB), Color(0xFF303D73))
        UiThemePreset.TERRACOTTA -> if (dark) Accents(Color(0xFFF0AE94), Color(0xFF4B1F0F),
            Color(0xFF61311F), Color(0xFFFFE1D5), Color(0xFF49342C), Color(0xFFF7DED3))
        else Accents(swatch, Color.White, Color(0xFFFFE4D8), Color(0xFF652D17), Color(0xFFF7EBE5), Color(0xFF673D2B))
        UiThemePreset.PLUM -> if (dark) Accents(Color(0xFFCFB5E8), Color(0xFF341950),
            Color(0xFF4C3167), Color(0xFFF2E0FF), Color(0xFF40334F), Color(0xFFEBDDF7))
        else Accents(swatch, Color.White, Color(0xFFF0E2FC), Color(0xFF472463), Color(0xFFF1EAF7), Color(0xFF533865))
    }
}

fun buildColorScheme(preset: UiThemePreset, dark: Boolean): ColorScheme {
    val base = if (dark) darkColorScheme(
        background = Color(0xFF0E1115), surface = Color(0xFF15191F),
        surfaceContainerLow = Color(0xFF181D24), surfaceContainer = Color(0xFF1B2028),
        surfaceContainerHigh = Color(0xFF20262F), surfaceContainerHighest = Color(0xFF252C35),
        surfaceVariant = Color(0xFF222832), outline = Color(0xFF39424E), outlineVariant = Color(0xFF252C35),
        onBackground = Color(0xFFF2F4F7), onSurface = Color(0xFFF2F4F7), onSurfaceVariant = Color(0xFF98A2B3)
    ) else lightColorScheme(
        background = Color(0xFFF7F8FA), surface = Color.White,
        surfaceContainerLow = Color(0xFFF7F8FA), surfaceContainer = Color(0xFFF1F3F6),
        surfaceContainerHigh = Color(0xFFEFF1F5), surfaceContainerHighest = Color(0xFFECEFF3),
        surfaceVariant = Color(0xFFECEFF3), outline = Color(0xFFD0D5DD), outlineVariant = Color(0xFFE5E8EC),
        onBackground = Color(0xFF111827), onSurface = Color(0xFF111827), onSurfaceVariant = Color(0xFF667085)
    )
    val accent = preset.accents(dark)
    return base.copy(
        primary = accent.primary, onPrimary = accent.onPrimary, surfaceTint = accent.primary,
        primaryContainer = accent.container, onPrimaryContainer = accent.onContainer,
        secondaryContainer = accent.secondary, onSecondaryContainer = accent.onSecondary,
        secondary = accent.primary, onSecondary = accent.onPrimary, inversePrimary = preset.accents(!dark).primary
    )
}

internal fun sourceName(source: String) = when (source) {
    "WECHAT" -> "微信"
    "WECOM" -> "企业微信"
    "QQ" -> "QQ"
    "QQ_MAIL" -> "QQ邮箱"
    "DINGTALK" -> "钉钉"
    "DISCORD" -> "Discord"
    "GITHUB" -> "GitHub"
    "GMAIL" -> "Gmail"
    "FEISHU" -> "飞书"
    "SLACK" -> "Slack"
    "OUTLOOK" -> "Outlook"
    "CUSTOM" -> "自定义"
    "SELF_TEST" -> "自测"
    else -> source
}

internal data class BadgeStyle(val label: String, val foreground: Color, val background: Color,
    val accent: Color = foreground)

@Composable
internal fun sourceDisplay(source: String): BadgeStyle {
    val dark = LocalIsDarkTheme.current
    val foreground = when (source) {
        "WECHAT" -> if (dark) Color(0xFF89DAB4) else Color(0xFF146545)
        "WECOM", "OUTLOOK" -> if (dark) Color(0xFFA6BFFA) else Color(0xFF315A9D)
        "QQ", "FEISHU" -> if (dark) Color(0xFF8FD4EA) else Color(0xFF14627B)
        "QQ_MAIL", "SLACK" -> if (dark) Color(0xFFC9B8ED) else Color(0xFF60488B)
        "DINGTALK" -> if (dark) Color(0xFF94C6FF) else Color(0xFF225E96)
        "DISCORD" -> if (dark) Color(0xFFBCBEFF) else Color(0xFF50489B)
        "GITHUB", "CUSTOM" -> if (dark) Color(0xFFC4CCD5) else Color(0xFF394453)
        "GMAIL" -> if (dark) Color(0xFFE7ABAC) else Color(0xFF894148)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    return BadgeStyle(sourceName(source), foreground, foreground.copy(alpha = if (dark) 0.14f else 0.08f))
}

@Composable
internal fun priorityDisplay(level: String?, status: String? = null): BadgeStyle {
    val dark = LocalIsDarkTheme.current
    val scheme = MaterialTheme.colorScheme
    return when (level) {
        "P0" -> if (dark) BadgeStyle("P0 紧急", Color(0xFFFF94A5), Color(0xFF351C26))
            else BadgeStyle("P0 紧急", Color(0xFFAB183E), Color(0xFFFFF2F4), Color(0xFFCF204D))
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
