package com.aiinbox.assistant

import com.aiinbox.assistant.ManageRoute.*
import com.aiinbox.core.contract.PriorityLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FolderNavTest {
    private val folders = listOf(AccountSync, SetupGuide, AiModel, AiBudget, ProfileAndKeywords, Sources, RulesHub,
        AlertsHub, Appearance, StatusOverview, Storage, BatchAndEscalation, Corrections,
        BriefingAndDnd, TodoReminderSettings)
    private val children = mapOf(
        ProfileAndKeywords to listOf(ProfileEditor, KeywordList),
        RulesHub to listOf(ChatRulesList, GroupNoiseFilter, RecentChats),
        AlertsHub to listOf(AlertChannelDetail(PriorityLevel.P0), AlertChannelDetail(PriorityLevel.P1)),
        StatusOverview to listOf(EventLogs, DiagnosticsExport)
    )

    @Test fun stableKeysRestoreEveryPage() {
        val routes = listOf(Root) + folders + children.values.flatten()
        assertEquals(AccountSync, ManageRoute.fromKey("account-sync"))
        assertEquals(25, routes.map { it.key }.distinct().size)
        assertEquals(GroupNoiseFilter, ManageRoute.fromKey("group-noise"))
        routes.forEach { assertEquals(it, ManageRoute.fromKey(it.key)) }
        listOf(null, "", "missing", "alert-P2").forEach { assertEquals(Root, ManageRoute.fromKey(it)) }
    }

    @Test fun rootIsTheBackBoundary() {
        assertNull(Root.parent)
        assertEquals(Root, Root.pop())
        assertEquals(listOf(Root), Root.trail())
        assertEquals(emptyList<String>(), Root.breadcrumb())
    }

    @Test fun notificationDestinationsRespectValidIdsAndExplicitTabs() {
        assertEquals(NotificationDestination(1, messageId = 42), NotificationDestination.fromExtras(42, "todo", 7))
        assertEquals(NotificationDestination(0), NotificationDestination.fromExtras(0, "briefing", 7))
        assertEquals(NotificationDestination(2, todoId = 7), NotificationDestination.fromExtras(-1, "todo", 7))
        assertEquals(NotificationDestination(2), NotificationDestination.fromExtras(0, "todo", 0))
        assertNull(NotificationDestination.fromExtras(0, null, 7))
        assertNull(NotificationDestination.fromExtras(-1, "unknown", -1))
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
