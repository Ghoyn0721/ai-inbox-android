package com.aiinbox.core.ai

import com.aiinbox.core.contract.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class UnsafeSyncData : IllegalArgumentException()
class HubHttpException(val status: Int) : IOException("HTTP $status")

class HubSyncClient {
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(30, TimeUnit.SECONDS).build()

    companion object {
        fun normalizeServerUrl(value: String): String {
            val raw = value.trim()
            require(raw.startsWith("https://", true) || raw.startsWith("http://", true))
            require(raw.none { it.isWhitespace() || it.isISOControl() || it == '\\' })
            val url = requireNotNull(raw.toHttpUrlOrNull())
            require(url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null)
            require(url.isHttps || isLan(url.host))
            return url.toString().trimEnd('/').removeSuffix("/api/v1")
        }

        private fun isLan(host: String): Boolean {
            if (host == "localhost" || host == "127.0.0.1") return true
            if (host.endsWith(".local")) return host.split('.').all { it.isNotEmpty() }
            val parts = host.split('.')
            if (parts.size != 4) return false
            val ip = parts.map { part ->
                part.toIntOrNull()?.takeIf { it in 0..255 && it.toString() == part } ?: return false
            }
            return ip[0] == 10 || (ip[0] == 192 && ip[1] == 168) || (ip[0] == 172 && ip[1] in 16..31)
        }
    }

    private suspend fun request(base: String, path: String, token: String? = null,
        post: JsonObject? = null): JsonObject = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(normalizeServerUrl(base) + "/api/v1/" + path)
        if (token != null) builder.header("Authorization", "Bearer $token")
        if (post != null) builder.post(post.toString().toRequestBody("application/json".toMediaType()))
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw HubHttpException(response.code)
            Json.parseToJsonElement(requireNotNull(response.body).string()).jsonObject
        }
    }

    suspend fun health(base: String): Boolean = with(request(base, "health")) {
        flag("ok") && text("service") == "ai-inbox-sync" && number("protocolVersion") == 1L
    }

    suspend fun register(base: String, username: String, password: String, deviceName: String) =
        authenticate(base, "register", username, password, deviceName)

    suspend fun login(base: String, username: String, password: String, deviceName: String) =
        authenticate(base, "login", username, password, deviceName)

    private suspend fun authenticate(base: String, action: String, username: String, password: String,
        deviceName: String): SyncAuthResult {
        val body = buildJsonObject {
            put("username", username.trim())
            put("password", password)
            put("deviceName", deviceName)
            put("platform", "android")
        }
        return with(request(base, "auth/$action", post = body)) {
            SyncAuthResult(text("token"), user(), getValue("device").jsonObject.device(), number("serverTimeMillis"))
        }
    }

    suspend fun me(base: String, token: String): SyncAccount = with(request(base, "auth/me", token)) {
        SyncAccount(user(), getValue("devices").jsonArray.map { it.jsonObject.device() })
    }

    suspend fun logout(base: String, token: String) {
        check(request(base, "auth/logout", token, buildJsonObject {}).flag("ok"))
    }

    suspend fun webhookToken(base: String, token: String, generate: Boolean = false): WebhookTokenInfo {
        val post = if (generate) buildJsonObject {} else null
        return with(request(base, "webhooks/token", token, post)) {
            WebhookTokenInfo(generate || flag("configured"), optional("maskedPreview"),
                optional("webhookToken"), optional("ingestUrl"))
        }
    }

    suspend fun push(base: String, token: String, payload: SyncPushPayload,
        localSecret: String? = null): SyncPushResult {
        val body = buildJsonObject {
            put("deviceId", payload.deviceId)
            putJsonArray("messages") { payload.messages.forEach { add(it.json()) } }
            putJsonArray("todos") { payload.todos.forEach { add(it.json()) } }
            putJsonArray("briefings") { payload.briefings.forEach { add(it.json()) } }
            payload.rulesBundle?.let {
                SyncRulesCodec.decode(it.settingsJson)
                putJsonObject("rulesBundle") {
                    put("updatedAtMillis", it.updatedAtMillis)
                    put("settingsJson", it.settingsJson)
                }
            }
        }
        // Reject accidental pastes, including JSON-escaped values in nested briefing/rules documents.
        val secrets = listOfNotNull(token, localSecret).filter(String::isNotEmpty)
        if (body.containsSecret(secrets)) throw UnsafeSyncData()
        return with(request(base, "sync/push", token, body)) {
            check(flag("ok"))
            SyncPushResult(getValue("accepted").jsonObject.mapValues { it.value.jsonPrimitive.int },
                number("serverSeq"), number("serverTimeMillis"))
        }
    }

    suspend fun pull(base: String, token: String, sinceSeq: Long, limit: Int = 200): SyncPullResult {
        require(sinceSeq >= 0 && limit in 1..1000)
        return with(request(base, "sync/pull?sinceSeq=$sinceSeq&limit=$limit", token)) {
            SyncPullResult(number("serverSeq"), flag("hasMore"), number("serverTimeMillis"),
                getValue("messages").jsonArray.map { it.jsonObject.message() },
                getValue("todos").jsonArray.map { it.jsonObject.todo() },
                getValue("briefings").jsonArray.map { it.jsonObject.briefing() },
                get("rulesBundle")?.takeUnless { it == JsonNull }?.jsonObject?.run {
                    SyncRulesBundleDto(number("updatedAtMillis"), text("settingsJson"), optionalLong("serverSeq"))
                })
        }
    }
}

// Share only these fields, even if the portable backup gains new settings later.
object SyncRulesCodec {
    private val fields = setOf("schemaVersion", "keywords", "chatRules")
    private val credential = Regex("""(?i)sk-|gh[pousr]_|github_pat_|AIza|bearer\s|(?:api[_ -]?key|password|token|密码|密钥)["']?\s*[:=：]""")

    fun encode(data: SettingsBackupData): String {
        val backup = Json.parseToJsonElement(SettingsBackupCodec.encode(data)).jsonObject
        return JsonObject(backup.filterKeys { it in fields }).toString().also {
            require(!credential.containsMatchIn(it))
        }
    }

    fun decode(value: String): SettingsBackupData {
        require(value.toByteArray().size <= SettingsBackupCodec.MAX_BYTES && !credential.containsMatchIn(value))
        val rules = Json.parseToJsonElement(value).jsonObject
        require(rules.keys == fields)
        val defaults = Json.parseToJsonElement(SettingsBackupCodec.encode(SettingsBackupData())).jsonObject
        return SettingsBackupCodec.decode(JsonObject(defaults + rules).toString()).also {
            require(Json.parseToJsonElement(encode(it)) == rules)
        }
    }
}

private fun JsonElement.containsSecret(secrets: List<String>): Boolean = when (this) {
    is JsonObject -> any { (key, value) ->
        if (key == "settingsJson" || key == "contentJson") {
            Json.parseToJsonElement(value.jsonPrimitive.content).containsSecret(secrets)
        } else value.containsSecret(secrets)
    }
    is JsonArray -> any { it.containsSecret(secrets) }
    is JsonPrimitive -> isString && secrets.any { content.contains(it) }
}

private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
private fun JsonObject.optional(key: String) = get(key)?.jsonPrimitive?.contentOrNull
private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.long
private fun JsonObject.optionalLong(key: String) = get(key)?.jsonPrimitive?.longOrNull
private fun JsonObject.flag(key: String) = getValue(key).jsonPrimitive.boolean
private fun JsonObject.user() = getValue("user").jsonObject.run { SyncUser(text("id"), text("username")) }
private fun JsonObject.device() = SyncDeviceInfo(text("id"), text("name"), text("platform"))

private fun SyncMessageDto.json() = buildJsonObject {
    put("syncId", syncId)
    put("sourceType", if (sourceType in setOf("EMAIL", "CALENDAR")) "UNKNOWN" else sourceType)
    put("chatType", chatType)
    put("conversationLabel", conversationLabel)
    put("groupName", groupName)
    put("sender", sender)
    put("body", body)
    put("receivedAtMillis", receivedAtMillis)
    put("priority", priority)
    put("analysisStatus", analysisStatus)
    put("summary", summary)
    put("reason", reason)
    put("actionRequired", actionRequired)
    put("suggestedAction", suggestedAction)
    put("deadline", deadline)
    put("confidence", confidence)
    put("externalUrl", externalUrl)
    put("originPlatform", originPlatform)
    put("updatedAtMillis", updatedAtMillis)
    put("deleted", deleted)
}

private fun JsonObject.message() = SyncMessageDto(
    syncId = text("syncId"),
    sourceType = text("sourceType"),
    chatType = text("chatType"),
    conversationLabel = optional("conversationLabel"),
    groupName = optional("groupName"),
    sender = optional("sender"),
    body = optional("body"),
    receivedAtMillis = number("receivedAtMillis"),
    priority = optional("priority"),
    analysisStatus = optional("analysisStatus"),
    summary = optional("summary"),
    reason = optional("reason"),
    actionRequired = get("actionRequired")?.jsonPrimitive?.booleanOrNull ?: false,
    suggestedAction = optional("suggestedAction"),
    deadline = optional("deadline"),
    confidence = get("confidence")?.jsonPrimitive?.doubleOrNull,
    externalUrl = optional("externalUrl"),
    originPlatform = text("originPlatform"),
    updatedAtMillis = number("updatedAtMillis"),
    deleted = get("deleted")?.jsonPrimitive?.booleanOrNull ?: false,
    serverSeq = optionalLong("serverSeq")
)

private fun SyncTodoDto.json() = buildJsonObject {
    put("syncId", syncId)
    put("sourceMessageSyncId", sourceMessageSyncId)
    put("title", title)
    put("priority", priority)
    put("status", status)
    put("deadlineText", deadlineText)
    put("deadlineAtMillis", deadlineAtMillis)
    put("snoozedUntilMillis", snoozedUntilMillis)
    put("isManual", isManual)
    put("createdAtMillis", createdAtMillis)
    put("updatedAtMillis", updatedAtMillis)
    put("deleted", deleted)
}

private fun JsonObject.todo() = SyncTodoDto(
    syncId = text("syncId"),
    sourceMessageSyncId = optional("sourceMessageSyncId"),
    title = text("title"),
    priority = text("priority"),
    status = text("status"),
    deadlineText = optional("deadlineText"),
    deadlineAtMillis = optionalLong("deadlineAtMillis"),
    snoozedUntilMillis = optionalLong("snoozedUntilMillis"),
    isManual = get("isManual")?.jsonPrimitive?.booleanOrNull ?: false,
    createdAtMillis = number("createdAtMillis"),
    updatedAtMillis = number("updatedAtMillis"),
    deleted = get("deleted")?.jsonPrimitive?.booleanOrNull ?: false,
    serverSeq = optionalLong("serverSeq")
)

private fun SyncBriefingDto.json() = buildJsonObject {
    put("briefingDate", briefingDate)
    put("headline", headline)
    put("contentJson", contentJson)
    put("plainText", plainText)
    put("fromAi", fromAi)
    put("createdAtMillis", createdAtMillis)
    put("updatedAtMillis", updatedAtMillis)
}

private fun JsonObject.briefing() = SyncBriefingDto(
    briefingDate = text("briefingDate"),
    headline = text("headline"),
    contentJson = text("contentJson"),
    plainText = text("plainText"),
    fromAi = flag("fromAi"),
    createdAtMillis = number("createdAtMillis"),
    updatedAtMillis = number("updatedAtMillis"),
    serverSeq = optionalLong("serverSeq")
)
