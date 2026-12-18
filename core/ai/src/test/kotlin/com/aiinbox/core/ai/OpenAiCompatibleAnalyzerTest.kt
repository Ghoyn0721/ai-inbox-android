package com.aiinbox.core.ai

import com.aiinbox.core.contract.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import java.util.UUID
import java.util.concurrent.TimeUnit

class OpenAiCompatibleAnalyzerTest {
    private val server = MockWebServer()
    private val analyzer = OpenAiCompatibleAnalyzer()
    private val secret = UUID.randomUUID().toString()
    private val config get() = AiConfig(baseUrl = "http://127.0.0.1:${server.port}/v1/",
        inputPricePerMillionUsd = 2.0, outputPricePerMillionUsd = 4.0)
    private val message = NormalizedMessage(SourceType.WECHAT, "pkg", "key", 1, null, null, ChatType.GROUP,
        "private label", null, "private sender", "明天截止", null, null, 1, null, null, CaptureStatus.COMPLETE,
        ContentKind.TEXT, null, "{}")
    private val json = """{"priority":"P0","summary":"提交 {报告}","reason":"紧急","actionRequired":true,
        "suggestedAction":"提交","deadline":"明天","originalQuote":"","confidence":1.3}"""

    @Before fun start() = server.start(java.net.InetAddress.getByName("127.0.0.1"), 0)
    @After fun stop() = server.shutdown()

    private fun reply(content: String) {
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":${JsonPrimitive(content)}}}],
            "usage":{"prompt_tokens":100,"completion_tokens":20}}"""))
    }

    private fun analyze() = runBlocking { analyzer.analyze(config, secret, AiAnalysisRequest(message)) }

    @Test fun structuredResultAndCost() {
        reply(json)
        val result = analyze()
        assertEquals(PriorityLevel.P0, result.priority)
        assertEquals("明天", result.deadline)
        assertEquals("明天截止", result.originalQuote)
        assertEquals(1.0, result.confidence, 0.0)
        assertEquals(100L, result.promptTokens)
        assertEquals(20L, result.completionTokens)
        assertEquals(0.00028, result.estimatedCostUsd, 1e-10)
        val request = server.takeRequest()
        assertEquals("/v1/chat/completions", request.path)
        assertTrue(request.getHeader("Authorization") == "Bearer $secret")
        val payload = request.body.readUtf8()
        assertFalse(payload.contains("private"))
        assertTrue(payload.contains("没有明确截止时间必须为 null"))
    }

    @Test fun emailSourceAndVisibleTextReachTheModel() {
        val snapshot = RawNotificationSnapshot("com.google.android.gm", "k", 1, postTimeMillis = 1,
            title = "private sender", text = "报告提交", bigText = "明天截止")
        val mail = (WeChatWeComNotificationParser().parse(snapshot) as ParseOutcome.Parsed).messages.single()
        reply(json.replace("P0", "P1"))
        val result = runBlocking { analyzer.analyze(config, secret, AiAnalysisRequest(mail)) }
        assertEquals(PriorityLevel.P1, result.priority)
        assertEquals("明天", result.deadline)
        val payload = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val user = payload.getValue("messages").jsonArray.last().jsonObject.getValue("content").jsonPrimitive.content
        val data = Json.parseToJsonElement(user).jsonObject
        assertEquals("GMAIL", data.getValue("sourceType").jsonPrimitive.content)
        assertEquals("报告提交\n明天截止", data.getValue("body").jsonPrimitive.content)
        assertFalse(user.contains("private sender"))
    }

    @Test fun contextIsBoundedAndCannotSupplyTheDeadline() {
        val request = AiAnalysisRequest(message, recentContext = listOf(ConversationContextItem("older"),
            ConversationContextItem("x".repeat(140)), ConversationContextItem("下周五", true), ConversationContextItem("确认")))
        reply(json.replace("明天", "下周五"))
        assertNull(runBlocking { analyzer.analyze(config, secret, request) }.deadline)
        val payload = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val user = payload.getValue("messages").jsonArray.last().jsonObject.getValue("content").jsonPrimitive.content
        val context = Json.parseToJsonElement(user).jsonObject.getValue("recentContext").jsonArray
        assertEquals(3, context.size)
        assertEquals("x".repeat(120), context.first().jsonObject.getValue("body").jsonPrimitive.content)
        assertEquals("下周五", context[1].jsonObject.getValue("body").jsonPrimitive.content)
        assertTrue(context[1].jsonObject.getValue("isSameSender").jsonPrimitive.boolean)
        assertFalse(context.last().jsonObject.getValue("isSameSender").jsonPrimitive.boolean)
        assertFalse(AiPromptBuilder.user(AiAnalysisRequest(message)).contains("recentContext"))
    }

    @Test fun fencedAndUnsupportedDeadline() {
        reply("结果\n```json\n" + json.replace("明天", "下周五") + "\n```")
        assertNull(analyze().deadline)
        for (missing in listOf("", "null", "无", "未提及", "NONE", "N/A")) {
            assertNull(AiResponseParser.parse(json.replace("明天", missing), "无明确时间 $missing").deadline)
        }
    }

    @Test fun malformedAndEchoedSecretsAreRejected() {
        for (content in listOf("{bad}", "{}", json.replace("紧急", secret))) {
            reply(content)
            val failure = assertThrows(AiException::class.java) { analyze() }
            assertEquals(AiError.INVALID_RESPONSE, failure.error)
            assertEquals(100L, failure.promptTokens)
            assertEquals(20L, failure.completionTokens)
            assertEquals(0.00028, failure.estimatedCostUsd, 1e-10)
            assertFalse(failure.stackTraceToString().contains(secret))
        }
    }

    @Test fun safeErrors() {
        for ((code, expected) in mapOf(401 to AiError.AUTH_FAILED, 429 to AiError.RATE_LIMITED, 500 to AiError.SERVER_ERROR)) {
            server.enqueue(MockResponse().setResponseCode(code).setBody("Authorization $secret"))
            val error = assertThrows(AiException::class.java) { analyze() }
            assertEquals(expected, error.error)
            assertFalse(error.stackTraceToString().contains(secret))
            assertFalse(error.stackTraceToString().contains("Authorization"))
        }
    }

    @Test fun normalizeAndValidate() {
        for (host in listOf("https://example.org", "http://localhost", "http://127.0.0.1:9000")) {
            val path = "$host/chat/completions"
            assertEquals(path, OpenAiCompatibleAnalyzer.endpoint("$host///"))
            assertEquals(path, OpenAiCompatibleAnalyzer.endpoint("$path/"))
        }
        for (url in listOf("http://example.org", "http://localhost.evil", "bad", "https://example.org/?key=x")) {
            assertEquals(AiError.INVALID_URL,
                assertThrows(AiException::class.java) { OpenAiCompatibleAnalyzer.endpoint(url) }.error)
        }
    }

    private fun lastUserData(): JsonObject {
        val payload = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val content = payload.getValue("messages").jsonArray.last().jsonObject.getValue("content")
        return Json.parseToJsonElement(content.jsonPrimitive.content).jsonObject
    }

    @Test fun optionalContextIsTrimmedAndBounded() {
        for (profile in listOf(null, "   ", "  实习 ", "研究".repeat(160))) {
            reply(json)
            runBlocking { analyzer.analyze(config, secret, AiAnalysisRequest(message, userProfile = profile)) }
            val data = lastUserData()
            if (profile.isNullOrBlank()) assertFalse("userContext" in data)
            else assertEquals(profile.trim().take(300), data.getValue("userContext").jsonPrimitive.content)
        }
    }

    private fun generate() = runBlocking { analyzer.generateKeywords(config, secret, "  大三实习 ") }

    @Test fun keywordRequestContainsOnlyProfile() {
        reply("""{"groups":[{"category":"求职","keywords":["面试","笔试"]}]}""")
        val result = generate()
        assertTrue(result.fromAi)
        assertEquals(listOf(KeywordSuggestionGroup("求职", listOf("面试", "笔试"))), result.groups)
        assertEquals(buildJsonObject { put("statusProfile", "大三实习") }, lastUserData())
    }

    @Test fun fencedKeywordsRemoveDuplicatesAndInvalidPhrases() {
        reply("```json\n" + """{"groups":[{"category":" 课程 ","keywords":[" DDL ","",10,"考试"]},
            {"category":"科研","keywords":["ddl","${"长".repeat(50)}","组会"]}]}""" + "\n```")
        val groups = generate().groups
        assertEquals("课程", groups.first().category)
        assertEquals(listOf("DDL", "考试", "组会"), groups.flatMap { it.keywords })
    }

    @Test fun emptyMalformedAndSecretKeywordResponsesFailClosed() {
        for (content in listOf("", "{bad}", "{}", """{"groups":[]}""",
            """{"groups":[{"category":"课","keywords":[" "]}]}""",
            """{"groups":[{"category":"课","keywords":["面试","$secret"]}]}""")) {
            reply(content)
            assertEquals(AiError.INVALID_RESPONSE, assertThrows(AiException::class.java) { generate() }.error)
        }
    }

    @Test fun correctionsAreBoundedAndPrivateInSingleAndBatchRequests() {
        val hints = List(10) { UserCorrectionHint("private label", PriorityLevel.P1, PriorityLevel.P3) }
        val request = AiAnalysisRequest(message, recentCorrections = hints)
        reply(json)
        runBlocking { analyzer.analyze(config, secret, request) }
        val single = lastUserData()
        val corrections = single.getValue("userCorrections").jsonArray
        assertEquals(8, corrections.size)
        assertTrue(corrections.first().jsonObject.getValue("sameConversation").jsonPrimitive.boolean)
        assertEquals("P1", corrections.first().jsonObject.getValue("newPriority").jsonPrimitive.content)
        assertFalse(single.toString().contains("private"))
        reply("""{"items":[]}""")
        val result = runBlocking { analyzer.analyzeBatch(config, secret, listOf(BatchAnalysisItem(1, request))) }
        assertTrue(result.results.isEmpty())
        assertEquals(100L, result.promptTokens)
        assertEquals(corrections, lastUserData().getValue("items").jsonArray.single().jsonObject["userCorrections"])
    }

    private fun row(id: Int) = json.replaceFirst("{", """{"messageId":$id,""")

    @Test fun partialBatchValidatesEachBodyAndConservesUsage() {
        val items = (1L..5).map { id ->
            BatchAnalysisItem(id, AiAnalysisRequest(if (id == 1L) message else message.copy(body = "其他")))
        }
        reply("""{"items":[${row(2)},${row(1)},${row(3)},${row(4)},${row(4)},{"messageId":5},${row(6)}]}""")
        val batch = runBlocking { analyzer.analyzeBatch(config, secret, items) }
        assertEquals(setOf(1L, 2L, 3L), batch.results.keys)
        assertEquals("明天", batch.results.getValue(1).deadline)
        assertNull(batch.results.getValue(2).deadline)
        assertEquals("其他", batch.results.getValue(2).originalQuote)
        assertEquals(100L, batch.results.values.sumOf { it.promptTokens })
        assertEquals(20L, batch.results.values.sumOf { it.completionTokens })
        assertEquals(0.00028, batch.results.values.sumOf { it.estimatedCostUsd }, 1e-10)
        assertEquals(5, lastUserData().getValue("items").jsonArray.size)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { analyzer.analyzeBatch(config, secret, items + items.first().copy(messageId = 6)) }
        }
        assertEquals(1, server.requestCount)
        reply("""{"items":[${row(1).replace("紧急", secret)}]}""")
        assertThrows(AiException::class.java) { runBlocking { analyzer.analyzeBatch(config, secret, items) } }
    }

    @Test fun briefingOnlyAnnotatesKnownEntriesAndRoundTrips() {
        val messages = listOf(BriefingInputItem(1, "考试确认", PriorityLevel.P0, "明天", 10),
            BriefingInputItem(2, "面试", PriorityLevel.P1))
        val todos = listOf(BriefingTodoItem(3, "提交", PriorityLevel.P1))
        val stats = BriefingStats(2, 1, 1, 1)
        fun generateBriefing() = runBlocking {
            analyzer.generateBriefing(config, secret, "2026-12-18", messages, todos, stats, 1)
        }
        reply("""{"headline":"今日重点","summaryNotes":[{"messageId":1,"note":"确认","deadline":"今晚"},
            {"messageId":2,"note":"臆造时间"},{"messageId":99,"note":"未知"}],"openTodos":[{}]}""")
        val result = generateBriefing()
        assertTrue(result.fromAi)
        assertEquals(100L, result.promptTokens)
        with(result.content) {
            assertEquals("今日重点", headline)
            assertEquals("确认", urgentItems.single().summaryNote)
            assertNull(opportunityItems.single().summaryNote)
            assertEquals("明天", upcomingDeadlines.single().deadline)
            assertEquals("提交", openTodos.single().title)
        }
        assertEquals(result.content, BriefingCodec.decode(BriefingCodec.encode(result.content)))
        assertNull(BriefingCodec.decode("{}"))
        reply("""{"headline":"后天考试","summaryNotes":[]}""")
        assertEquals(DailyBriefingGenerator.buildLocal("2026-12-18", messages, todos, stats, 1), generateBriefing().content)
        reply("""{"headline":"$secret"}""")
        assertThrows(AiException::class.java) { generateBriefing() }
    }

    @Test fun detachedTodoRemainsLocalEvenWithOtherEligibleItems() {
        val local = BriefingTodoItem(7, "private task", PriorityLevel.P1, allowAi = false)
        val hidden = BriefingInputItem(9, "private message", PriorityLevel.P0, allowAi = false)
        val eligible = BriefingTodoItem(8, "确认", PriorityLevel.P0)
        fun briefing(todos: List<BriefingTodoItem>) = runBlocking {
            analyzer.generateBriefing(config, secret, "2026-12-18", listOf(hidden), todos, BriefingStats(), 1)
        }
        assertFalse(briefing(listOf(local)).fromAi)
        assertEquals(0, server.requestCount)
        reply("""{"headline":"private message","summaryNotes":[{"messageId":9,"note":"private"}]}""")
        val result = briefing(listOf(local, eligible))
        assertFalse(result.fromAi)
        assertEquals(2, result.content.openTodos.size)
        assertNull(result.content.urgentItems.single().summaryNote)
        val payload = lastUserData().toString()
        assertFalse(payload.contains(hidden.summary))
        assertFalse(payload.contains(local.title))
        assertTrue(payload.contains(eligible.title))
    }

    @Test fun connectionProbe() {
        reply("OK")
        assertTrue(runBlocking { analyzer.testConnection(config, secret) }.success)
        val payload = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals(16, payload.getValue("max_tokens").jsonPrimitive.int)
        server.enqueue(MockResponse().setHeadersDelay(2, TimeUnit.SECONDS))
        val result = runBlocking { analyzer.testConnection(config.copy(timeoutSeconds = 1), secret) }
        assertEquals("TIMEOUT", result.message)
    }
}
