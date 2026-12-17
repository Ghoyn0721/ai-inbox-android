package com.aiinbox.core.contract

data class DedupeExistingRecord(
    val id: Long,
    val fingerprint: String,
    val notificationKey: String,
    val receivedAtMillis: Long,
    val sourceMessageTimeMillis: Long?,
    val foldedCount: Int?
)

sealed interface DedupeDecision {
    data object KeepNew : DedupeDecision
    data class DuplicateOf(val existingId: Long, val reason: String) : DedupeDecision
}

class MessageDeduplicator {
    private val whitespace = Regex("""[\s\p{Z}]+""")
    fun normalizeBody(body: String?) = body?.trim()?.replace(whitespace, " ")

    fun computeFingerprint(message: NormalizedMessage): String = with(message) {
        val data = listOf(packageName, groupKey ?: notificationKey, conversationLabel.orEmpty(),
            sender.orEmpty(), normalizeBody(body) ?: captureStatus.name).joinToString("|")
        java.security.MessageDigest.getInstance("SHA-256").digest(data.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    fun decide(
        incoming: NormalizedMessage,
        fingerprint: String,
        candidates: List<DedupeExistingRecord>,
        sameKeyWindowMillis: Long = 5_000L,
        repostWindowMillis: Long = 15_000L
    ): DedupeDecision = with(incoming) {
        val matches = candidates.filter { it.fingerprint == fingerprint }
        fun near(other: Long, window: Long) =
            maxOf(other, receivedAtMillis) - minOf(other, receivedAtMillis) in 0L..window

        matches.firstOrNull { it.notificationKey == notificationKey && it.receivedAtMillis == receivedAtMillis }
            ?.let { return DedupeDecision.DuplicateOf(it.id, "exact_key_and_post_time") }
        matches.firstOrNull { sourceMessageTimeMillis != null && it.sourceMessageTimeMillis == sourceMessageTimeMillis }
            ?.let { return DedupeDecision.DuplicateOf(it.id, "exact_source_message_time") }
        matches.firstOrNull { it.notificationKey == notificationKey && it.foldedCount == foldedCount &&
            near(it.receivedAtMillis, sameKeyWindowMillis) }
            ?.let { return DedupeDecision.DuplicateOf(it.id, "same_key_within_window") }
        matches.firstOrNull { it.foldedCount == foldedCount && near(it.receivedAtMillis, repostWindowMillis) }
            ?.let { return DedupeDecision.DuplicateOf(it.id, "repost_within_window") }
        DedupeDecision.KeepNew
    }
}
