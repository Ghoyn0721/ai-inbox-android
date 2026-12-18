package com.aiinbox.core.ai

import com.aiinbox.core.contract.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.*
import org.junit.Assert.*
import java.net.InetAddress

class HubSyncClientTest {
    private val client = HubSyncClient()
    private val server = MockWebServer()
    private val base get() = "http://127.0.0.1:${server.port}"
    private val user = """{"id":"u","username":"alice"}"""
    private val device = """{"id":"d","name":"Phone","platform":"android"}"""

    @Before fun start() = server.start(InetAddress.getByName("127.0.0.1"), 0)
    @After fun stop() = server.shutdown()

    @Test fun onlyCanonicalLanHttpOrHttps() {
        for (host in listOf("localhost", "127.0.0.1", "pc.local", "10.0.0.1", "192.168.1.100",
            "172.16.0.1", "172.31.255.255")) {
            val url = "http://$host:8787"
            assertEquals(url, HubSyncClient.normalizeServerUrl("$url/api/v1/"))
        }
        assertEquals("https://example.org", HubSyncClient.normalizeServerUrl(" HTTPS://EXAMPLE.ORG:443/ "))
        for (host in listOf("example.org", "localhost.example.org", "pc.local.example", "127.0.0.2",
            "8.8.8.8", "172.15.1.2", "172.32.0.1", "10.1.2.999", "10.0.0.1.evil", "10.0.1",
            "010.0.0.1", "192.168.0.1@public.example", "user:pass@localhost", "localhost?q=x")) {
            assertThrows(IllegalArgumentException::class.java) { HubSyncClient.normalizeServerUrl("http://$host") }
        }
        assertThrows(IllegalArgumentException::class.java) { HubSyncClient.normalizeServerUrl("ftp://localhost") }
    }

    @Test fun healthAuthAndRevocation() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"ok":true,"service":"ai-inbox-sync","protocolVersion":1}"""))
        assertTrue(client.health(base))
        assertEquals("/api/v1/health", server.takeRequest().path)
        for (action in listOf("register", "login")) {
            server.enqueue(MockResponse().setResponseCode(if (action == "register") 201 else 200)
                .setBody("""{"token":"jwt","user":$user,"device":$device,"serverTimeMillis":7}"""))
            val result = if (action == "register") client.register(base, "alice", "password", "Phone")
                else client.login(base, "alice", "password", "Phone")
            assertEquals("jwt", result.token)
            assertEquals("d", result.device.id)
            assertEquals("alice", result.user.username)
            val request = server.takeRequest()
            assertEquals("/api/v1/auth/$action", request.path)
            assertEquals("POST", request.method)
            assertEquals(Json.parseToJsonElement(
                """{"username":"alice","password":"password","deviceName":"Phone","platform":"android"}"""),
                Json.parseToJsonElement(request.body.readUtf8()))
        }
        server.enqueue(MockResponse().setBody("""{"user":$user,"devices":[$device]}"""))
        assertEquals("Phone", client.me(base, "jwt").devices.single().name)
        assertEquals("Bearer jwt", server.takeRequest().getHeader("Authorization"))
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        client.logout(base, "jwt")
        assertEquals("/api/v1/auth/logout", server.takeRequest().path)
    }

    @Test fun pushAndPullUseCanonicalObjectsAndPageCursor() = runBlocking {
        val rules = SyncRulesCodec.encode(SettingsBackupData(keywords = listOf(KeywordRule("考试"))))
        val payload = SyncPushPayload("d", listOf(SyncMessageDto("m", "FEISHU", "GROUP",
            receivedAtMillis = 1, priority = "P1", analysisStatus = "ANALYZED", summary = "summary",
            actionRequired = true, confidence = 0.9, originPlatform = "webhook", updatedAtMillis = 2)),
            listOf(SyncTodoDto("t", "m", "title", "P1", "OPEN", createdAtMillis = 1, updatedAtMillis = 2)),
            listOf(SyncBriefingDto("2026-12-18", "headline", "{}", "plain", false, 1, 2)),
            SyncRulesBundleDto(3, rules))
        server.enqueue(MockResponse().setBody("""{"ok":true,"serverSeq":12,"serverTimeMillis":42,
            "accepted":{"messages":1,"todos":1,"briefings":1,"rules":1}}"""))
        assertEquals(1, client.push(base, "jwt", payload).accepted["rules"])
        val request = server.takeRequest()
        assertEquals("Bearer jwt", request.getHeader("Authorization"))
        assertEquals("/api/v1/sync/push", request.path)
        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals(setOf("deviceId", "messages", "todos", "briefings", "rulesBundle"), body.keys)
        assertEquals("{}", body.getValue("briefings").jsonArray.single().jsonObject.getValue("contentJson").jsonPrimitive.content)
        assertEquals(rules, body.getValue("rulesBundle").jsonObject.getValue("settingsJson").jsonPrimitive.content)
        val page = buildJsonObject {
            (body - "deviceId").forEach { (key, value) -> put(key, value) }
            put("serverSeq", 9)
            put("serverTimeMillis", 50)
            put("hasMore", true)
        }
        server.enqueue(MockResponse().setBody(page.toString()))
        val result = client.pull(base, "jwt", 5, 4)
        assertEquals("/api/v1/sync/pull?sinceSeq=5&limit=4", server.takeRequest().path)
        assertEquals(9L, result.serverSeq)
        assertTrue(result.hasMore)
        assertEquals(payload.messages, result.messages)
        assertEquals(payload.todos, result.todos)
        assertEquals(payload.briefings, result.briefings)
        assertEquals(payload.rulesBundle, result.rulesBundle)
        server.enqueue(MockResponse().setBody("""{"serverSeq":12,"serverTimeMillis":51,"hasMore":false,
            "messages":[],"todos":[],"briefings":[]}"""))
        assertNull(client.pull(base, "jwt", result.serverSeq).rulesBundle)
        assertEquals("/api/v1/sync/pull?sinceSeq=9&limit=200", server.takeRequest().path)
    }

    @Test fun secretsAndRedirectsStayOffTheWire() {
        val data = SettingsBackupData(userStatusProfile = "private")
        assertFalse(SyncRulesCodec.encode(data).contains("private"))
        assertThrows(IllegalArgumentException::class.java) {
            SyncRulesCodec.encode(data.copy(keywords = listOf(KeywordRule("sk-secret"))))
        }
        assertThrows(UnsafeSyncData::class.java) {
            runBlocking {
                client.push(base, "jwt", SyncPushPayload("d", messages = listOf(
                    SyncMessageDto("m", "QQ", "DIRECT", body = "local-secret",
                        receivedAtMillis = 1, updatedAtMillis = 1))), "local-secret")
            }
        }
        assertEquals(0, server.requestCount)
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "$base/other"))
        server.enqueue(MockResponse().setBody("{}"))
        val failure = assertThrows(HubHttpException::class.java) { runBlocking { client.me(base, "jwt") } }
        assertEquals(302, failure.status)
        assertEquals(1, server.requestCount)
    }

    @Test fun webhookPreviewAndRotation() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"configured":false,"maskedPreview":null}"""))
        assertFalse(client.webhookToken(base, "jwt").configured)
        assertEquals("GET", server.takeRequest().method)
        server.enqueue(MockResponse().setBody("""{"webhookToken":"once","maskedPreview":"on…","ingestUrl":"$base/api/v1/ingest/webhook"}"""))
        assertEquals("once", client.webhookToken(base, "jwt", true).webhookToken)
        val request = server.takeRequest()
        assertEquals("/api/v1/webhooks/token", request.path)
        assertEquals("POST", request.method)
    }
}
