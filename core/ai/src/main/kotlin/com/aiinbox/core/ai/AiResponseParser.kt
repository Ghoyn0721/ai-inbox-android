package com.aiinbox.core.ai

import com.aiinbox.core.contract.*
import kotlinx.serialization.json.*

object AiResponseParser {
    private fun extract(text: String): JsonObject {
        var start = -1
        var depth = 0
        var quoted = false
        var escaped = false
        for ((index, ch) in text.withIndex()) {
            if (depth == 0 && ch != '{') continue
            when {
                escaped -> escaped = false
                quoted && ch == '\\' -> escaped = true
                ch == '"' -> quoted = !quoted
                quoted -> continue
                ch == '{' -> if (depth++ == 0) start = index
                ch == '}' && --depth == 0 ->
                    return Json.parseToJsonElement(text.substring(start, index + 1)).jsonObject
            }
        }
        throw AiException(AiError.INVALID_RESPONSE)
    }

    fun parseKeywordGroups(content: String): List<KeywordSuggestionGroup> = try {
        fun JsonElement?.text() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
            ?.takeIf { it.length in 1..20 && it.none(Char::isISOControl) }
        val groups = linkedMapOf<String, MutableList<String>>()
        val seen = mutableSetOf<String>()
        for (element in extract(content).getValue("groups").jsonArray) {
            val group = element as? JsonObject ?: continue
            val category = group["category"].text() ?: continue
            if (groups.size >= 4 && category !in groups) continue
            for (entry in group["keywords"] as? JsonArray ?: continue) {
                val word = entry.text() ?: continue
                if (seen.add(word.lowercase())) groups.getOrPut(category) { mutableListOf() }.add(word)
                if (seen.size == 24) break
            }
            if (seen.size == 24) break
        }
        require(groups.isNotEmpty())
        groups.map { (category, words) -> KeywordSuggestionGroup(category, words) }
    } catch (_: Exception) {
        throw AiException(AiError.INVALID_RESPONSE)
    }

    fun parseBatch(content: String, bodiesById: Map<Long, String>): Map<Long, AiAnalysisResult> = try {
        val items = extract(content).getValue("items").jsonArray.filterIsInstance<JsonObject>()
        val grouped = items.groupBy { (it["messageId"] as? JsonPrimitive)?.longOrNull }
        buildMap {
            for ((id, body) in bodiesById) {
                val item = grouped[id]?.singleOrNull() ?: continue
                try {
                    put(id, parse(item.toString(), body))
                } catch (_: AiException) {
                    // Missing, duplicate and malformed results fall back individually.
                }
            }
        }
    } catch (_: Exception) {
        throw AiException(AiError.INVALID_RESPONSE)
    }

    fun parseBriefingEnhancement(content: String): Pair<String, Map<Long, String>> = try {
        val obj = extract(content)
        fun JsonElement?.phrase(limit: Int) = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?.trim()?.takeIf { it.length in 1..limit && it.none(Char::isISOControl) }
        val notes = mutableMapOf<Long, String>()
        for (item in (obj["summaryNotes"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()) {
            val id = (item["messageId"] as? JsonPrimitive)?.longOrNull ?: continue
            notes[id] = item["note"].phrase(80) ?: continue
        }
        obj["headline"].phrase(80).orEmpty() to notes
    } catch (_: Exception) {
        throw AiException(AiError.INVALID_RESPONSE)
    }

    fun parse(content: String, body: String): AiAnalysisResult = try {
        val obj = extract(content.trim().removePrefix("```json").removeSuffix("```"))
        fun string(name: String) = obj[name]?.jsonPrimitive?.takeIf { it.isString }
            ?.content?.trim()?.takeIf { it.isNotEmpty() }
        val deadline = string("deadline")?.takeIf {
            it.lowercase() !in setOf("null", "无", "未提及", "none", "n/a") && body.contains(it)
        }
        AiAnalysisResult(
            priority = PriorityLevel.valueOf(requireNotNull(string("priority")).uppercase()),
            summary = requireNotNull(string("summary")),
            reason = requireNotNull(string("reason")),
            actionRequired = obj.getValue("actionRequired").jsonPrimitive.boolean,
            suggestedAction = string("suggestedAction"),
            deadline = deadline,
            originalQuote = string("originalQuote")?.takeIf { body.contains(it) } ?: body.take(120),
            confidence = obj.getValue("confidence").jsonPrimitive.double.also { require(it.isFinite()) }.coerceIn(0.0, 1.0)
        )
    } catch (_: Exception) {
        throw AiException(AiError.INVALID_RESPONSE)
    }
}
