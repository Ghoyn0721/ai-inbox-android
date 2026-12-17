package com.aiinbox.core.contract

import org.junit.Assert.*
import org.junit.Test

class StatusKeywordPresetsTest {
    @Test fun presetsMatchTheirDomains() {
        val expected = listOf("面试", "组会", "竞赛", "交付")
        assertEquals(expected.size, StatusKeywordPresets.presets.size)
        StatusKeywordPresets.presets.zip(expected).forEach { (preset, keyword) ->
            val result = StatusKeywordPresets.generateOffline(preset.description)
            assertFalse(result.fromAi)
            assertTrue(result.groups.any { keyword in it.keywords })
        }
    }

    @Test fun mixedDomainsAreTrimmedAndDeduplicated() {
        val groups = StatusKeywordPresets.generateOffline("考研期末 秋招面试 导师 社团 上班 租房").groups
        assertEquals(6, groups.size)
        val words = groups.flatMap { it.keywords }
        assertTrue(words.containsAll(listOf("考场", "笔试", "组会", "班会", "上线", "房租")))
        assertEquals(words, words.map { it.trim() }.distinct())
        assertTrue(words.none { it.isBlank() })
    }

    @Test fun unknownStatusHasBalancedDefaults() {
        for (text in listOf("", "  ", "忙", "最近比较忙碌")) {
            val groups = StatusKeywordPresets.generateOffline(text).groups
            assertTrue(groups.size >= 2)
            assertTrue(groups.flatMap { it.keywords }.containsAll(listOf("考试", "缴费")))
        }
    }
}
