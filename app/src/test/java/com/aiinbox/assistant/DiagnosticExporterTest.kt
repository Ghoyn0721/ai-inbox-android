package com.aiinbox.assistant

import org.junit.Assert.*
import org.junit.Test

class DiagnosticExporterTest {
    @Test fun nullAndShortHash() {
        assertNull(DiagnosticExporter.mask(null))
        assertEquals("[redacted len=3 sha=ba7816bf]", DiagnosticExporter.mask("abc"))
        assertEquals("[redacted len=0 sha=e3b0c442]", DiagnosticExporter.mask(""))
    }

    @Test fun disabledSourcesAreRejectedBeforeExtraction() {
        val settings = ListenerSettings()
        assertTrue(settings.accepts("com.tencent.mm", "self"))
        assertTrue(settings.accepts("com.tencent.wework", "self"))
        assertFalse(settings.accepts("self", "self"))
        assertFalse(settings.includeRawExtrasInDiagnostics)
        assertFalse(settings.accepts("com.tencent.mobileqq", "self"))
        assertTrue(settings.copy(captureSelfTest = true).accepts("self", "self"))
        assertFalse(settings.copy(captureWeCom = false).accepts("com.tencent.wework", "self"))
        assertFalse(settings.copy(captureWeChat = false).accepts("com.tencent.mm", "self"))
    }
}
