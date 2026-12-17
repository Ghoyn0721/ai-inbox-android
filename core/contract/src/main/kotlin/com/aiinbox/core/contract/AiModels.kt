package com.aiinbox.core.contract

enum class PriorityLevel { P0, P1, P2, P3 }
enum class AnalysisStatus { PENDING, ANALYZED, CACHE_HIT, SKIPPED, LOCAL_FALLBACK, FAILED }

enum class AiProviderPreset(val id: String, val label: String, val baseUrl: String, val model: String) {
    DEEPSEEK("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    QWEN("qwen", "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
    OPENAI("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    CUSTOM("custom", "自定义", "", "")
}

data class AiConfig(
    val enabled: Boolean = false,
    val presetId: String = "deepseek",
    val baseUrl: String = AiProviderPreset.DEEPSEEK.baseUrl,
    val model: String = AiProviderPreset.DEEPSEEK.model,
    val timeoutSeconds: Int = 25,
    val dailyCallLimit: Int = 100,
    val dailyBudgetUsd: Double = 0.50,
    val inputPricePerMillionUsd: Double = 1.0,
    val outputPricePerMillionUsd: Double = 2.0,
    val fallbackToLocalOnLimitOrError: Boolean = true,
    val notifyOnP0: Boolean = true,
    val notifyOnP1: Boolean = true,
    val alertVibrate: Boolean = true
)

data class AiAnalysisRequest(
    val message: NormalizedMessage,
    val matchedKeywords: List<String> = emptyList(),
    val userProfile: String? = null
)

data class KeywordSuggestionGroup(val category: String, val keywords: List<String>)

data class KeywordGenerationResult(
    val groups: List<KeywordSuggestionGroup>,
    val fromAi: Boolean,
    val note: String? = null
)

data class AiAnalysisResult(
    val priority: PriorityLevel,
    val summary: String,
    val reason: String,
    val actionRequired: Boolean,
    val suggestedAction: String?,
    val deadline: String?,
    val originalQuote: String,
    val confidence: Double,
    val promptTokens: Long = 0,
    val completionTokens: Long = 0,
    val estimatedCostUsd: Double = 0.0,
    val isFallback: Boolean = false
)

enum class AiError {
    AUTH_FAILED, RATE_LIMITED, SERVER_ERROR, TIMEOUT, NETWORK_ERROR, INVALID_URL, INVALID_RESPONSE
}

class AiException(val error: AiError) : Exception(error.name)
data class AiConnectionTestResult(val success: Boolean, val message: String)

interface AiAnalyzer {
    suspend fun generateKeywords(config: AiConfig, apiKey: String, statusProfile: String): KeywordGenerationResult
    suspend fun analyze(config: AiConfig, apiKey: String, request: AiAnalysisRequest): AiAnalysisResult
    suspend fun testConnection(config: AiConfig, apiKey: String): AiConnectionTestResult
}
