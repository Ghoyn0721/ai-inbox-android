package com.aiinbox.assistant

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiThemePresetTest {
    @Test
    fun preferenceNamesRoundTrip() {
        UiThemePreset.entries.forEach { assertEquals(it, UiThemePreset.fromName(it.name)) }
        UiDarkMode.entries.forEach { assertEquals(it, UiDarkMode.fromName(it.name)) }
    }

    @Test
    fun missingBlankAndUnknownNamesUseDefaults() {
        for (raw in listOf(null, "", "   ", "UNKNOWN", "dark")) {
            assertEquals(UiThemePreset.SLATE, UiThemePreset.fromName(raw))
            assertEquals(UiDarkMode.SYSTEM, UiDarkMode.fromName(raw))
        }
    }

    @Test
    fun allTwelveSchemesHaveDistinctAccentsAndCorrectPolarity() {
        assertEquals(6, UiThemePreset.entries.size)
        for (dark in listOf(false, true)) {
            val primaries = mutableSetOf<Color>()
            for (preset in UiThemePreset.entries) {
                val scheme = buildColorScheme(preset, dark)
                with(scheme) {
                    assertTrue(primaries.add(primary))
                    if (!dark) assertEquals(Color(preset.swatchHex), primary)
                    assertNotEquals(background, surface)
                    assertEquals(dark, background.luminance() < 0.5f)
                    assertEquals(dark, surface.luminance() < 0.5f)
                    assertEquals(dark, onSurface.luminance() > surface.luminance())
                    assertEquals(dark, onBackground.luminance() > background.luminance())
                    assertEquals(dark, primary.luminance() > onPrimary.luminance())
                    checkContrast(primary, onPrimary)
                    checkContrast(primaryContainer, onPrimaryContainer)
                    checkContrast(secondaryContainer, onSecondaryContainer)
                }
            }
        }
    }

    private fun checkContrast(fill: Color, text: Color) {
        val a = fill.luminance()
        val b = text.luminance()
        assertTrue("$fill and $text", (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f) >= 4.5f)
    }
}
