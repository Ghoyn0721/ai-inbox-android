package com.aiinbox.core.contract

import com.aiinbox.core.contract.DedupeDecision.*
import org.junit.Assert.*
import org.junit.Test

class MessageDeduplicatorTest {
    private val dedupe = MessageDeduplicator()
    private val snapshot = RawNotificationSnapshot("com.tencent.mm", "key", 1,
        postTimeMillis = 100_000, title = "Alice", text = " hello\n world ", isGroupConversation = false)
    private val message = (WeChatWeComNotificationParser().parse(snapshot) as ParseOutcome.Parsed).messages.single()
    private val hash = dedupe.computeFingerprint(message)
    private val old = DedupeExistingRecord(1, hash, "key", 100_000, null, null)

    @Test fun normalizationAndHashVector() {
        assertNull(dedupe.normalizeBody(null))
        assertEquals("a b", dedupe.normalizeBody(" a\t \n\u3000b  "))
        assertEquals("550ba74dd4a6b4badec89275f3d41215e0b745c00030070dc09f9cb12e327a3f", hash)
        assertEquals(hash, dedupe.computeFingerprint(message.copy(body = "hello world", foldedCount = 3)))
        for (other in listOf(message.copy(groupKey = "other"), message.copy(sender = null),
            message.copy(conversationLabel = null), message.copy(packageName = "other"),
            message.copy(notificationKey = "other"), message.copy(body = "Hello world"))) {
            assertNotEquals(hash, dedupe.computeFingerprint(other))
        }
        val grouped = message.copy(groupKey = "g", body = null)
        assertEquals(dedupe.computeFingerprint(grouped),
            dedupe.computeFingerprint(grouped.copy(notificationKey = "new", body = "COMPLETE")))
        assertNotEquals(dedupe.computeFingerprint(grouped),
            dedupe.computeFingerprint(grouped.copy(captureStatus = CaptureStatus.BODY_HIDDEN)))
    }

    @Test fun exactKeyPrecedesSourceAndWindow() {
        val m = message.copy(sourceMessageTimeMillis = 10)
        val source = old.copy(id = 2, notificationKey = "b", receivedAtMillis = 1, sourceMessageTimeMillis = 10)
        assertEquals(DuplicateOf(1, "exact_key_and_post_time"),
            dedupe.decide(m, hash, listOf(source, old.copy(foldedCount = 2))))
        assertEquals(DuplicateOf(2, "exact_source_message_time"),
            dedupe.decide(m, hash, listOf(old.copy(receivedAtMillis = 99_999), source)))
        assertEquals(KeepNew, dedupe.decide(message, hash, listOf(source)))
        assertEquals(KeepNew, dedupe.decide(m, hash, listOf(old.copy(fingerprint = "different"))))
    }

    @Test fun symmetricWindowEdges() {
        for (sign in listOf(-1, 1)) {
            fun at(ms: Long, key: String = "key") = dedupe.decide(message, hash,
                listOf(old.copy(receivedAtMillis = 100_000 + sign * ms, notificationKey = key)))
            assertEquals(DuplicateOf(1, "same_key_within_window"), at(5000))
            assertEquals(DuplicateOf(1, "repost_within_window"), at(5001))
            assertEquals(DuplicateOf(1, "repost_within_window"), at(15000, "b"))
            assertEquals(KeepNew, at(15001))
            assertEquals(KeepNew, at(30000))
        }
    }

    @Test fun countChangesAndCustomWindows() {
        val prior = old.copy(receivedAtMillis = 99_998, foldedCount = 2)
        assertEquals(KeepNew, dedupe.decide(message.copy(foldedCount = 3), hash, listOf(prior)))
        assertEquals(KeepNew, dedupe.decide(message.copy(foldedCount = 2), hash, listOf(prior), 1, 1))
        assertEquals(KeepNew, dedupe.decide(message, hash, emptyList()))
        assertEquals(KeepNew, dedupe.decide(message, hash, listOf(old.copy(receivedAtMillis = Long.MIN_VALUE))))
    }
}
