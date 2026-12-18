package com.aiinbox.assistant

import com.aiinbox.assistant.ManageRoute.*
import com.aiinbox.core.contract.PriorityLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FolderNavTest {
    private val folders = listOf(AiModel, AiBudget, ProfileAndKeywords, Sources, RulesHub,
        AlertsHub, Appearance, StatusOverview, Storage)
    private val children = mapOf(
        ProfileAndKeywords to listOf(ProfileEditor, KeywordList),
        RulesHub to listOf(ChatRulesList, RecentChats),
        AlertsHub to listOf(AlertChannelDetail(PriorityLevel.P0), AlertChannelDetail(PriorityLevel.P1)),
        StatusOverview to listOf(EventLogs, DiagnosticsExport)
    )

    @Test fun stableKeysRestoreEveryPage() {
        val routes = listOf(Root) + folders + children.values.flatten()
        assertEquals(18, routes.map { it.key }.distinct().size)
        routes.forEach { assertEquals(it, ManageRoute.fromKey(it.key)) }
        listOf(null, "", "missing", "alert-P2").forEach { assertEquals(Root, ManageRoute.fromKey(it)) }
    }

    @Test fun rootIsTheBackBoundary() {
        assertNull(Root.parent)
        assertEquals(Root, Root.pop())
        assertEquals(listOf(Root), Root.trail())
        assertEquals(emptyList<String>(), Root.breadcrumb())
    }

    @Test fun pushPopAndResetFollowTheTree() {
        folders.forEach { folder ->
            assertEquals(folder, Root.push(folder))
            assertEquals(Root, folder.pop())
            assertEquals(listOf(Root, folder), folder.trail())
            assertEquals(listOf("管理"), folder.breadcrumb())
        }
        children.forEach { (folder, pages) ->
            pages.forEach { page ->
                val current = Root.push(folder).push(page)
                assertEquals(page, current)
                assertEquals(listOf(Root, folder, page), current.trail())
                assertEquals(listOf("管理", folder.title), current.breadcrumb())
                assertEquals(folder, current.pop())
                assertEquals(Root, current.pop().pop())
                assertEquals(Root, current.reset())
                assertEquals(Root, Root.push(page))
            }
        }
    }

    @Test fun alertPathsDistinguishChannels() {
        for (priority in listOf(PriorityLevel.P0, PriorityLevel.P1)) {
            val page = AlertChannelDetail(priority)
            assertEquals(listOf("管理", "弹窗与铃声提醒"), page.breadcrumb())
            assertEquals("$priority 提醒设置", page.title)
        }
    }
}
