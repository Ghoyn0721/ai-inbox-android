package com.aiinbox.assistant

import com.aiinbox.assistant.analysis.alertEvent
import com.aiinbox.assistant.notification.PriorityAlertNotifier
import com.aiinbox.core.contract.*
import com.aiinbox.core.database.MessageAnalysisEntity
import org.junit.Assert.*
import org.junit.Test

class AlertPolicyTest {
    private val config = AiConfig(enabled = true)
    private val item = MessageAnalysisEntity(1, "fingerprint", "ANALYZED", 1, priority = "P0")

    @Test fun onlyEnabledFreshOrCachedUrgentAndImportantResultsAlertOnce() {
        assertTrue(config.alertVibrate)
        for (status in AnalysisStatus.entries) {
            val p0 = item.copy(status = status.name)
            val p1 = p0.copy(priority = "P1")
            if (status == AnalysisStatus.ANALYZED || status == AnalysisStatus.CACHE_HIT) {
                assertEquals(ListenerEventType.P0_ALERT_SENT, p0.alertEvent(config.copy(notifyOnP1 = false)))
                assertEquals(ListenerEventType.P1_ALERT_SENT, p1.alertEvent(config.copy(notifyOnP0 = false)))
            } else {
                assertNull(p0.alertEvent(config))
                assertNull(p1.alertEvent(config))
            }
            assertNull(p0.alertEvent(config.copy(notifyOnP0 = false)))
            assertNull(p1.alertEvent(config.copy(notifyOnP1 = false)))
            for (result in listOf(p0, p1)) {
                assertNull(result.alertEvent(AiConfig()))
                assertNull(result.copy(alertNotifiedAtMillis = 2).alertEvent(config))
            }
        }
        for (priority in listOf("P2", "P3", null)) assertNull(item.copy(priority = priority).alertEvent(config))
    }

    @Test fun alertChannelsExcludeLocalCaptureTest() {
        for (id in listOf("p0_urgent_popup_v2", "p1_important_popup_v1", "p0_urgent_alerts")) {
            assertTrue(PriorityAlertNotifier.isAlertChannel(id))
        }
        assertFalse(PriorityAlertNotifier.isAlertChannel("self_test_channel"))
    }

    @Test fun everyAlertVersionIsGuarded() {
        assertEquals("p0_urgent_popup_v3", PriorityAlertNotifier.channelId(PriorityLevel.P0, 3))
        assertEquals("p1_important_popup_v17", PriorityAlertNotifier.channelId(PriorityLevel.P1, 17))
        for (level in listOf(PriorityLevel.P0, PriorityLevel.P1)) {
            for (version in 1..100) {
                assertTrue(PriorityAlertNotifier.isAlertChannel(PriorityAlertNotifier.channelId(level, version)))
            }
        }
        assertFalse(PriorityAlertNotifier.isAlertChannel(null))
        assertFalse(PriorityAlertNotifier.isAlertChannel("other_p0_urgent_popup_v3"))
    }
}
