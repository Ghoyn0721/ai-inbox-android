package com.aiinbox.assistant.sync

import android.content.Context
import com.aiinbox.core.contract.SyncScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SyncSettings(
    val serverUrl: String = "",
    val username: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val syncEnabled: Boolean = false,
    val syncScope: SyncScope = SyncScope.IMPORTANT_AND_TODOS,
    val syncRulesEnabled: Boolean = false,
    val lastPullSeq: Long = 0,
    val lastPushAtMillis: Long = 0,
    val lastSyncedAtMillis: Long = 0,
    val lastSyncError: String? = null,
    val rescanMessages: Boolean = false,
    val rulesHash: String? = null,
    val rulesAtMillis: Long = 0
) {
    val loggedIn get() = deviceId.isNotEmpty()
}

class SyncPreferences(context: Context) {
    private val store = context.getSharedPreferences("hub_sync", Context.MODE_PRIVATE)
    private fun string(key: String) = store.getString(key, null).orEmpty()
    private val current = MutableStateFlow(SyncSettings(
        serverUrl = string("serverUrl"), username = string("username"), deviceId = string("deviceId"),
        deviceName = string("deviceName"), syncEnabled = store.getBoolean("syncEnabled", false),
        syncScope = SyncScope.entries.find { it.name == string("syncScope") } ?: SyncScope.IMPORTANT_AND_TODOS,
        syncRulesEnabled = store.getBoolean("syncRulesEnabled", false),
        lastPullSeq = store.getLong("lastPullSeq", 0), lastPushAtMillis = store.getLong("lastPushAtMillis", 0),
        lastSyncedAtMillis = store.getLong("lastSyncedAtMillis", 0), lastSyncError = store.getString("lastSyncError", null),
        rescanMessages = store.getBoolean("rescanMessages", false),
        rulesHash = store.getString("rulesHash", null), rulesAtMillis = store.getLong("rulesAtMillis", 0)
    ))
    val settings = current.asStateFlow()

    internal fun save(value: SyncSettings) = with(value) {
        check(store.edit().putString("serverUrl", serverUrl).putString("username", username)
            .putString("deviceId", deviceId).putString("deviceName", deviceName)
            .putBoolean("syncEnabled", syncEnabled).putString("syncScope", syncScope.name)
            .putBoolean("syncRulesEnabled", syncRulesEnabled)
            .putLong("lastPullSeq", lastPullSeq).putLong("lastPushAtMillis", lastPushAtMillis)
            .putLong("lastSyncedAtMillis", lastSyncedAtMillis).putString("lastSyncError", lastSyncError)
            .putBoolean("rescanMessages", rescanMessages)
            .putString("rulesHash", rulesHash).putLong("rulesAtMillis", rulesAtMillis).commit())
        current.value = value
    }

    // Persist only ids and clocks for offline deletes and out-of-order foreign keys.
    internal fun received() = store.all.filterKeys { it.startsWith("received/") }
        .mapKeys { it.key.substringAfter('/') }.mapValues { it.value as Long }

    // Only keep versions that could pass the next watermark (clock skew or
    // concurrent updates). An equal-timestamp re-push would allocate a new server seq.
    internal fun rememberReceived(versions: Map<String, Long>) {
        val edit = store.edit()
        val since = current.value.lastPushAtMillis
        received().forEach { (key, stamp) -> if (stamp < since) edit.remove("received/$key") }
        versions.forEach { (key, stamp) -> if (stamp >= since) edit.putLong("received/$key", stamp) }
        check(edit.commit())
    }

    internal val rulesEditedAt get() = store.getLong("rulesEditedAt", 0)
    internal fun markRulesEdited() {
        store.edit().putLong("rulesEditedAt", System.currentTimeMillis()).apply()
    }

    internal fun deleted(kind: String) = store.all.filterKeys { it.startsWith("$kind/") }
        .mapKeys { it.key.substringAfter('/') }.mapValues { it.value as Long }

    @Synchronized
    internal fun queueDelete(kind: String, id: String, stamp: Long) {
        if (current.value.loggedIn) check(store.edit().putLong("$kind/$id", stamp).commit())
    }

    internal fun acknowledge(kind: String, ids: Collection<String>) {
        val edit = store.edit()
        ids.forEach { edit.remove("$kind/$it") }
        check(edit.commit())
    }

    internal fun links() = store.all.filterKeys { it.startsWith("link/") }
        .mapKeys { it.key.substringAfter('/') }.mapValues { it.value as String }

    internal fun saveLinks(links: Map<String, String>) {
        val edit = store.edit()
        store.all.keys.filter { it.startsWith("link/") }.forEach { edit.remove(it) }
        links.forEach { (key, source) -> edit.putString("link/$key", source) }
        check(edit.commit())
    }

    @Synchronized
    internal fun clear() {
        check(store.edit().clear().commit())
        current.value = SyncSettings()
    }
}
