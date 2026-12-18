package com.aiinbox.core.ai

import com.aiinbox.core.contract.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

class OpenAiCompatibleAnalyzer : AiAnalyzer {
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).build()

    companion object {
        fun endpoint(baseUrl: String): String {
            val raw = baseUrl.trim().trimEnd('/')
            val url = raw.toHttpUrlOrNull() ?: throw AiException(AiError.INVALID_URL)
            if ((!url.isHttps && url.host !in setOf("localhost", "127.0.0.1")) ||
                url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null ||
                !raw.startsWith(url.scheme + "://", ignoreCase = true)) throw AiException(AiError.INVALID_URL)
            return if (url.encodedPath.endsWith("/chat/completions")) raw else "$raw/chat/completions"
        }
    }

    private data class Usage(val input: Long, val output: Long, val cost: Double)

    private fun AiConfig.usage(json: JsonObject?): Usage {
        fun tokens(key: String) = json?.get(key)?.jsonPrimitive?.longOrNull?.coerceAtLeast(0) ?: 0L
        val input = tokens("prompt_tokens")
        val output = tokens("completion_tokens")
        val cost = (input * inputPricePerMillionUsd + output * outputPricePerMillionUsd) / 1e6
        require(cost.isFinite())
        return Usage(input, output, cost)
    }

    override suspend fun analyze(config: AiConfig, apiKey: String, request: AiAnalysisRequest) =
        execute(config, apiKey, AiPromptBuilder.SYSTEM, AiPromptBuilder.user(request)) { content, usage ->
            val (input, output, cost) = usage
            val analysis = AiResponseParser.parse(content, request.message.body.orEmpty())
            require(!analysis.toString().contains(apiKey))
            analysis.copy(promptTokens = input, completionTokens = output, estimatedCostUsd = cost)
        }

    override suspend fun analyzeBatch(config: AiConfig, apiKey: String, items: List<BatchAnalysisItem>): BatchAnalysisResult {
        val bodies = items.associate { it.messageId to it.request.message.body.orEmpty() }
        require(items.size in 1..5 && bodies.size == items.size)
        return execute(config, apiKey, AiPromptBuilder.BATCH_SYSTEM, AiPromptBuilder.batchUser(items),
            maxTokens = 512 * items.size + 64) { content, usage ->
            val (input, output, cost) = usage
            val parsed = AiResponseParser.parseBatch(content, bodies)
            require(!parsed.toString().contains(apiKey))
            // One provider bill. Divide evenly and distribute integer remainders in input order.
            val count = parsed.size
            fun share(tokens: Long, index: Int) = tokens / count + if (index < tokens % count) 1 else 0
            val results = parsed.entries.mapIndexed { index, (id, result) ->
                id to result.copy(promptTokens = share(input, index), completionTokens = share(output, index),
                    estimatedCostUsd = cost / count)
            }.toMap()
            BatchAnalysisResult(results, input, output, cost)
        }
    }

    override suspend fun generateBriefing(config: AiConfig, apiKey: String, dateKey: String,
        messages: List<BriefingInputItem>, todos: List<BriefingTodoItem>, stats: BriefingStats,
        nowMillis: Long): BriefingGenerationResult {
        val base = DailyBriefingGenerator.buildLocal(dateKey, messages, todos, stats, nowMillis)
        val allowedMessages = messages.filter { it.allowAi }
        val allowedTodos = todos.filter { it.allowAi }
        if (allowedMessages.isEmpty() && allowedTodos.isEmpty()) return BriefingGenerationResult(base, false)
        val outbound = DailyBriefingGenerator.buildLocal(dateKey, allowedMessages, allowedTodos, stats, nowMillis)
        val visible = AiPromptBuilder.briefingEntries(outbound)
        val visibleIds = visible.filter { it.todoId == null }.mapTo(mutableSetOf()) { it.messageId }
        return execute(config, apiKey, AiPromptBuilder.BRIEFING_SYSTEM, AiPromptBuilder.briefingUser(outbound),
            maxTokens = 1536) { content, usage ->
            val (input, output, cost) = usage
            val (headline, notes) = AiResponseParser.parseBriefingEnhancement(content)
            require(!headline.contains(apiKey) && !notes.toString().contains(apiKey))
            fun List<BriefingEntry>.annotated() = map { entry ->
                val note = notes[entry.messageId]
                if (entry.todoId == null && entry.messageId in visibleIds && note != null &&
                    entry.title.take(160).contains(note)) entry.copy(summaryNote = note)
                else entry
            }
            val validHeadline = headline in setOf("今日重点", "今日回顾", "待办速览") ||
                visible.any { it.title == headline }
            val refined = with(base) {
                copy(headline = if (validHeadline && headline.isNotBlank()) headline else base.headline,
                    urgentItems = urgentItems.annotated(), upcomingDeadlines = upcomingDeadlines.annotated(),
                    examAndCourseItems = examAndCourseItems.annotated(), opportunityItems = opportunityItems.annotated(),
                    otherImportantItems = otherImportantItems.annotated())
            }
            BriefingGenerationResult(refined, refined != base, input, output, cost)
        }
    }

    override suspend fun generateKeywords(config: AiConfig, apiKey: String, statusProfile: String) =
        execute(config, apiKey, AiPromptBuilder.KEYWORD_SYSTEM, AiPromptBuilder.keywordUser(statusProfile)) { content, _ ->
            val groups = AiResponseParser.parseKeywordGroups(content)
            require(!groups.toString().contains(apiKey))
            KeywordGenerationResult(groups, fromAi = true)
        }

    override suspend fun testConnection(config: AiConfig, apiKey: String) = try {
        execute(config, apiKey, null, "Reply OK") { _, _ -> AiConnectionTestResult(true, "连接成功") }
    } catch (error: AiException) {
        AiConnectionTestResult(false, error.error.name)
    }

    private suspend fun <T> execute(
        config: AiConfig, apiKey: String, system: String?, user: String,
        maxTokens: Int = if (system == null) 16 else 512,
        parse: (String, Usage) -> T
    ): T = withContext(Dispatchers.IO) {
        try {
            val target = endpoint(config.baseUrl)
            if (apiKey.isBlank() || apiKey.any { it.code !in 33..126 }) throw AiException(AiError.AUTH_FAILED)
            val payload = buildJsonObject {
                put("model", config.model)
                put("temperature", 0)
                put("max_tokens", maxTokens)
                putJsonArray("messages") {
                    if (system != null) addJsonObject {
                        put("role", "system")
                        put("content", system)
                    }
                    addJsonObject {
                        put("role", "user")
                        put("content", user)
                    }
                }
            }
            val request = Request.Builder().url(target).header("Authorization", "Bearer $apiKey")
                .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
            val timeout = config.timeoutSeconds.coerceIn(1, 120).toLong()
            client.newBuilder().callTimeout(timeout, TimeUnit.SECONDS).readTimeout(timeout, TimeUnit.SECONDS)
                .build().newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw AiException(when (response.code) {
                        401, 403 -> AiError.AUTH_FAILED
                        429 -> AiError.RATE_LIMITED
                        in 500..599 -> AiError.SERVER_ERROR
                        else -> AiError.INVALID_RESPONSE
                    })
                    val root = Json.parseToJsonElement(response.body?.string().orEmpty()).jsonObject
                    val usage = config.usage(root["usage"] as? JsonObject)
                    try {
                        val content = root.getValue("choices").jsonArray.first().jsonObject
                            .getValue("message").jsonObject.getValue("content").jsonPrimitive
                        require(content.isString && content.content.isNotBlank() && !content.content.contains(apiKey))
                        parse(content.content, usage)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // The provider can bill a malformed completion. Keep only numeric usage.
                        throw AiException(AiError.INVALID_RESPONSE, usage.input, usage.output, usage.cost)
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiException) {
            throw e
        } catch (_: InterruptedIOException) {
            throw AiException(AiError.TIMEOUT)
        } catch (_: IOException) {
            throw AiException(AiError.NETWORK_ERROR)
        } catch (_: Exception) {
            throw AiException(AiError.INVALID_RESPONSE)
        }
    }
}
