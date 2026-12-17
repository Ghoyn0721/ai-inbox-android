package com.aiinbox.assistant

import org.junit.Assert.*
import org.junit.Test
import com.aiinbox.core.database.MessageAnalysisEntity

class DiagnosticExporterTest {
    @Test fun redactedAnalysisPreservesOnlyOperationalMetadata() {
        val text = "private"
        val result = MessageAnalysisEntity(1, "fingerprint", "ANALYZED", 123, priority = "P1",
            summary = text, reason = text, suggestedAction = text, deadline = text,
            originalQuote = text, errorMessage = text, modelName = "model", confidence = 0.7,
            promptTokens = 10, completionTokens = 20)
        val safe = DiagnosticExporter.analysisFields(result, true)
        val raw = DiagnosticExporter.analysisFields(result, false)
        for (field in listOf("summary", "reason", "suggestedAction", "originalQuote", "deadline", "errorMessage")) {
            assertEquals(text, raw[field])
            assertEquals(DiagnosticExporter.mask(text), safe[field])
        }
        for (field in listOf("status", "priority", "confidence", "promptTokens", "completionTokens",
                "isFallback", "fromCache", "modelName")) {
            assertNotNull(safe[field])
            assertEquals(raw[field], safe[field])
        }
        assertFalse(safe.containsValue(text))
        assertFalse(raw.containsKey("apiKey"))
        assertFalse(raw.containsKey("contentFingerprint"))
    }

    @Test fun nullAndShortHash() {
        assertNull(DiagnosticExporter.mask(null))
        assertEquals("[redacted len=3 sha=ba7816bf]", DiagnosticExporter.mask("abc"))
        assertEquals("[redacted len=0 sha=e3b0c442]", DiagnosticExporter.mask(""))
    }

    @Test fun qqVariantsAndMailSourcesHaveIndependentSwitches() {
        val settings = ListenerSettings()
        val qqMail = "com.tencent.androidqqmail"
        val gmail = "com.google.android.gm"
        for (pkg in listOf("com.tencent.mobileqq", "com.tencent.tim", "com.tencent.minihd.qq")) {
            assertTrue(settings.accepts(pkg, "self"))
            assertFalse(settings.copy(captureQq = false).accepts(pkg, "self"))
            assertTrue(settings.copy(captureQqMail = false).accepts(pkg, "self"))
        }
        assertTrue(settings.accepts(qqMail, "self"))
        assertTrue(settings.accepts(gmail, "self"))
        assertTrue(settings.copy(captureQq = false).accepts(qqMail, "self"))
        assertFalse(settings.copy(captureQqMail = false).accepts(qqMail, "self"))
        assertFalse(settings.copy(captureGmail = false).accepts(gmail, "self"))
    }

    @Test fun disabledSourcesAreRejectedBeforeExtraction() {
        val settings = ListenerSettings()
        assertTrue(settings.accepts("com.tencent.mm", "self"))
        assertTrue(settings.accepts("com.tencent.wework", "self"))
        assertFalse(settings.accepts("self", "self"))
        assertFalse(settings.includeRawExtrasInDiagnostics)
        assertFalse(settings.accepts("com.tencent.mobileqq.other", "self"))
        assertTrue(settings.copy(captureSelfTest = true).accepts("self", "self"))
        assertFalse(settings.copy(captureWeCom = false).accepts("com.tencent.wework", "self"))
        assertFalse(settings.copy(captureWeChat = false).accepts("com.tencent.mm", "self"))
    }
}
