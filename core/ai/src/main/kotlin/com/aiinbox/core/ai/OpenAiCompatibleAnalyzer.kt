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

    override suspend fun analyze(config: AiConfig, apiKey: String, request: AiAnalysisRequest) =
        execute(config, apiKey, AiPromptBuilder.SYSTEM, AiPromptBuilder.user(request)) { content, usage ->
            val input = usage?.get("prompt_tokens")?.jsonPrimitive?.longOrNull?.coerceAtLeast(0) ?: 0
            val output = usage?.get("completion_tokens")?.jsonPrimitive?.longOrNull?.coerceAtLeast(0) ?: 0
            val cost = (input * config.inputPricePerMillionUsd + output * config.outputPricePerMillionUsd) / 1e6
            val analysis = AiResponseParser.parse(content, request.message.body.orEmpty())
            require(!analysis.toString().contains(apiKey) && cost.isFinite())
            analysis.copy(promptTokens = input, completionTokens = output, estimatedCostUsd = cost)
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
        parse: (String, JsonObject?) -> T
    ): T = withContext(Dispatchers.IO) {
        try {
            val target = endpoint(config.baseUrl)
            if (apiKey.isBlank() || apiKey.any { it.code !in 33..126 }) throw AiException(AiError.AUTH_FAILED)
            val payload = buildJsonObject {
                put("model", config.model)
                put("temperature", 0)
                put("max_tokens", if (system == null) 16 else 512)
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
                    val content = root.getValue("choices").jsonArray.first().jsonObject
                        .getValue("message").jsonObject.getValue("content").jsonPrimitive
                    require(content.isString && content.content.isNotBlank() && !content.content.contains(apiKey))
                    parse(content.content, root["usage"] as? JsonObject)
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
