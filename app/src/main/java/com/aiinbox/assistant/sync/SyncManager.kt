package com.aiinbox.assistant.sync

import android.content.Context
import android.os.Build
import com.aiinbox.assistant.security.SyncTokenVault
import com.aiinbox.assistant.work.WorkflowScheduler
import com.aiinbox.core.ai.*
import com.aiinbox.core.contract.*
import com.aiinbox.core.contract.ListenerEventType.*
import com.aiinbox.core.database.DailyBriefingEntity
import com.aiinbox.core.database.InboxRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.MessageDigest

class SyncManager(
    private val context: Context,
    private val prefs: SyncPreferences,
    private val vault: SyncTokenVault,
    private val client: HubSyncClient,
    private val repo: InboxRepository,
    private val localSecret: () -> String?
) {
    private val mutex = Mutex()
    private val state get() = prefs.settings.value
    private val deviceName get() = Build.MODEL.orEmpty().trim().ifBlank { "Android" }.take(128)

    private suspend fun <T> serialized(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock { block() }
    }

    suspend fun register(server: String, username: String, password: String) =
        authenticate(server, username, password, true)

    suspend fun login(server: String, username: String, password: String) =
        authenticate(server, username, password, false)

    private suspend fun authenticate(server: String, username: String, password: String, register: Boolean) = serialized {
        check(!state.loggedIn)
        val base = HubSyncClient.normalizeServerUrl(server)
        val result = if (register) client.register(base, username, password, deviceName)
            else client.login(base, username, password, deviceName)
        vault.saveToken(result.token, base)
        prefs.save(SyncSettings(base, result.user.username, result.device.id, result.device.name))
        repo.recordEvent(ACCOUNT_LOGIN, "已登录同步账号")
    }

    private fun token() = checkNotNull(vault.getToken(state.serverUrl))

    suspend fun webhookToken(generate: Boolean): WebhookTokenInfo = serialized {
        client.webhookToken(state.serverUrl, token(), generate)
    }

    suspend fun logout(revoke: Boolean = true): Boolean = serialized {
        val old = state
        val jwt = if (revoke && old.loggedIn) vault.getToken(old.serverUrl) else null
        prefs.clear()
        WorkflowScheduler.scheduleSync(context, false)
        vault.clearToken()
        if (!old.loggedIn) return@serialized true
        repo.recordEvent(ACCOUNT_LOGOUT, "已退出同步账号")
        if (jwt == null) return@serialized false
        try {
            client.logout(old.serverUrl, jwt)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    suspend fun configure(enabled: Boolean? = null, scope: SyncScope? = null, rules: Boolean? = null) = serialized {
        check(state.loggedIn)
        val expand = scope == SyncScope.ALL_MESSAGES && state.syncScope != scope
        val fetchRules = rules == true && !state.syncRulesEnabled
        prefs.save(state.copy(syncEnabled = enabled ?: state.syncEnabled, syncScope = scope ?: state.syncScope,
            syncRulesEnabled = rules ?: state.syncRulesEnabled,
            rescanMessages = expand || state.rescanMessages,
            lastPullSeq = if (fetchRules) 0 else state.lastPullSeq))
        WorkflowScheduler.scheduleSync(context, state.syncEnabled)
        if (state.syncEnabled) WorkflowScheduler.enqueueImmediateSync(context)
    }

    suspend fun syncNow(background: Boolean = false) = serialized {
        if (!state.loggedIn || (background && !state.syncEnabled)) return@serialized
        try {
            val jwt = token()
            val beforePush = System.currentTimeMillis()
            val rules = if (state.syncRulesEnabled) localRules() else null
            val initialRules = rules != null && state.rulesHash == null
            val secret = localSecret()
            pushChanges(jwt, secret)
            if (!initialRules && rules != null) pushRules(jwt, secret, rules)
            // Only advance through the start of this pass. Edits during HTTP remain eligible.
            prefs.save(state.copy(lastPushAtMillis = beforePush, rescanMessages = false))
            do {
                val since = state.lastPullSeq
                val page = client.pull(state.serverUrl, jwt, since)
                check(page.serverSeq >= since && (!page.hasMore || page.serverSeq > since))
                val incoming = page.copy(briefings = page.briefings.map { it.forDisplay() })
                prefs.saveLinks(repo.applySyncPage(incoming, prefs.links(), prefs::deleted))
                prefs.rememberReceived(buildMap {
                    page.messages.forEach { put("message/${it.syncId}", it.updatedAtMillis) }
                    page.todos.forEach { put("todo/${it.syncId}", it.updatedAtMillis) }
                    page.briefings.forEach { put("briefing/${it.briefingDate}", it.updatedAtMillis) }
                })
                if (rules != null) page.rulesBundle?.let { applyRules(it, rules) }
                // A push response is never a pull cursor. Commit only a fully applied page.
                prefs.save(state.copy(lastPullSeq = page.serverSeq))
            } while (page.hasMore)
            // On first opt-in, fetch an existing server bundle before publishing device defaults.
            if (initialRules && state.rulesHash == null) pushRules(jwt, secret, localRules())
            prefs.save(state.copy(lastSyncedAtMillis = System.currentTimeMillis(), lastSyncError = null))
            repo.recordEvent(SYNC_COMPLETED, "双向同步完成")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val error = errorText(e)
            prefs.save(state.copy(lastSyncError = error))
            repo.recordEvent(SYNC_ERROR, error)
            throw e
        }
    }

    private suspend fun pushChanges(jwt: String, secret: String?) {
        val since = state.lastPushAtMillis
        val id = state.deviceId
        val received = prefs.received()
        val links = prefs.links()
        suspend fun <T> send(rows: List<T>, payload: (List<T>) -> SyncPushPayload) {
            if (rows.isEmpty()) return
            try {
                client.push(state.serverUrl, jwt, payload(rows), secret)
            } catch (e: HubHttpException) {
                if (e.status != 413 || rows.size == 1) throw e
                val half = rows.size / 2
                send(rows.take(half), payload)
                send(rows.drop(half), payload)
            }
        }
        val messageSince = if (state.rescanMessages) 0L else since
        var after = 0L
        while (true) {
            val rows = repo.outgoingMessages(messageSince, state.syncScope, after, 100)
            if (rows.isEmpty()) break
            val messages = rows.map { it.second }.filter { received["message/${it.syncId}"] != it.updatedAtMillis }
            send(messages) { SyncPushPayload(id, messages = it) }
            after = rows.last().first
        }
        after = 0L
        while (true) {
            val rows = repo.outgoingTodos(since, after, 100)
            if (rows.isEmpty()) break
            val todos = rows.map { it.second }.filter { received["todo/${it.syncId}"] != it.updatedAtMillis }
            send(todos.map { it.copy(sourceMessageSyncId = it.sourceMessageSyncId ?: links[it.syncId]) }) {
                SyncPushPayload(id, todos = it)
            }
            after = rows.last().first
        }
        after = 0L
        while (true) {
            val rows = repo.modifiedBriefings(since, after, 10)
            if (rows.isEmpty()) break
            val briefings = rows.filter { received["briefing/${it.briefingDate}"] != it.updatedAtMillis }
            send(briefings.map { it.dto() }) { SyncPushPayload(id, briefings = it) }
            after = rows.last().id
        }
        val messages = prefs.deleted("message")
        val todos = prefs.deleted("todo")
        send(messages.map { (key, stamp) ->
            SyncMessageDto(key, "UNKNOWN", "UNKNOWN", receivedAtMillis = 0, updatedAtMillis = stamp, deleted = true)
        }) { SyncPushPayload(id, messages = it) }
        send(todos.map { (key, stamp) ->
            SyncTodoDto(key, title = "已删除", priority = "P3", status = "DONE",
                createdAtMillis = 0, updatedAtMillis = stamp, deleted = true)
        }) { SyncPushPayload(id, todos = it) }
        prefs.acknowledge("message", messages.keys)
        prefs.acknowledge("todo", todos.keys)
    }

    private suspend fun pushRules(jwt: String, secret: String?, rules: SettingsBackupData) {
        val json = SyncRulesCodec.encode(rules)
        val hash = digest(json)
        if (hash == state.rulesHash) return
        val edited = prefs.rulesEditedAt.takeIf { it > 0 } ?: System.currentTimeMillis()
        val stamp = maxOf(edited, state.rulesAtMillis + 1)
        client.push(state.serverUrl, jwt, SyncPushPayload(state.deviceId,
            rulesBundle = SyncRulesBundleDto(stamp, json)), secret)
        prefs.save(state.copy(rulesHash = hash, rulesAtMillis = stamp))
    }

    private suspend fun localRules(): SettingsBackupData {
        val rules = repo.filterContext(AiOutboundPolicy.ALL_EXCEPT_BLACKLIST)
        return SettingsBackupData(keywords = rules.keywordRules, chatRules = rules.chatRules)
    }

    private suspend fun applyRules(bundle: SyncRulesBundleDto, expected: SettingsBackupData) {
        if (state.rulesHash != null && bundle.updatedAtMillis <= state.rulesAtMillis) return
        val incoming = SyncRulesCodec.decode(bundle.settingsJson)
        if (repo.replaceSyncedRules(expected, incoming)) {
            prefs.save(state.copy(rulesHash = digest(SyncRulesCodec.encode(incoming)),
                rulesAtMillis = bundle.updatedAtMillis))
        }
    }

    private fun digest(json: String) = MessageDigest.getInstance("SHA-256").digest(json.toByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun DailyBriefingEntity.dto(): SyncBriefingDto {
        val plain = BriefingCodec.decode(contentJson)?.let(DailyBriefingGenerator::renderPlainText) ?: headline
        return SyncBriefingDto(briefingDate, headline, contentJson, plain, fromAi, generatedAtMillis, updatedAtMillis)
    }

    private fun SyncBriefingDto.forDisplay(): SyncBriefingDto {
        // Foreign Room row ids must never open unrelated messages on this device.
        fun List<BriefingEntry>.detached() = map { it.copy(messageId = null, todoId = null) }
        val parsed = BriefingCodec.decode(contentJson)
        val content = parsed?.copy(urgentItems = parsed.urgentItems.detached(), openTodos = parsed.openTodos.detached(),
            upcomingDeadlines = parsed.upcomingDeadlines.detached(), examAndCourseItems = parsed.examAndCourseItems.detached(),
            opportunityItems = parsed.opportunityItems.detached(), otherImportantItems = parsed.otherImportantItems.detached())
            ?: DailyBriefingContent(briefingDate, headline, emptyList(), emptyList(), emptyList(), emptyList(),
                emptyList(), listOf(BriefingEntry(null, null, plainText, null, null, null)), BriefingStats())
        return copy(contentJson = BriefingCodec.encode(content))
    }

    companion object {
        fun errorText(error: Exception): String = when (error) {
            is HubHttpException -> when (error.status) {
                401 -> "用户名或密码有误，或登录已过期，请重新登录"
                409 -> "用户名已注册"
                413 -> "单条记录超过服务器大小限制"
                else -> "同步服务器返回 HTTP ${error.status}"
            }
            is IOException -> "连接失败，请检查服务器地址与网络"
            is UnsafeSyncData -> "内容含有凭据，已拦截上传"
            is IllegalArgumentException -> "请检查服务器地址和同步数据，规则中不能包含密钥"
            else -> "同步失败，请检查登录状态与本地存储"
        }
    }
}
