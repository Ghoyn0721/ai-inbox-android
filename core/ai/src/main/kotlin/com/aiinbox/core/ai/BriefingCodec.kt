package com.aiinbox.core.ai

import com.aiinbox.core.contract.*
import kotlinx.serialization.json.*

object BriefingCodec {
    fun encode(content: DailyBriefingContent): String = buildJsonObject {
        put("dateKey", content.dateKey)
        put("headline", content.headline)
        fun section(name: String, entries: List<BriefingEntry>) = putJsonArray(name) {
            entries.forEach { entry ->
                addJsonObject {
                    put("messageId", entry.messageId)
                    put("todoId", entry.todoId)
                    put("title", entry.title)
                    put("priority", entry.priority?.name)
                    put("deadline", entry.deadline)
                    put("deadlineAtMillis", entry.deadlineAtMillis)
                    put("summaryNote", entry.summaryNote)
                }
            }
        }
        section("urgentItems", content.urgentItems)
        section("openTodos", content.openTodos)
        section("upcomingDeadlines", content.upcomingDeadlines)
        section("examAndCourseItems", content.examAndCourseItems)
        section("opportunityItems", content.opportunityItems)
        section("otherImportantItems", content.otherImportantItems)
        putJsonObject("stats") {
            put("totalMessages", content.stats.totalMessages)
            put("urgentCount", content.stats.urgentCount)
            put("importantCount", content.stats.importantCount)
            put("openTodoCount", content.stats.openTodoCount)
        }
    }.toString()

    fun decode(json: String): DailyBriefingContent? = runCatching {
        val obj = Json.parseToJsonElement(json).jsonObject
        fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.takeIf { it.isString }?.content
        fun JsonObject.number(key: String) = getValue(key).takeUnless { it == JsonNull }?.jsonPrimitive?.long
        fun entries(key: String) = obj.getValue(key).jsonArray.map {
            with(it.jsonObject) {
                BriefingEntry(number("messageId"), number("todoId"), requireNotNull(text("title")),
                    text("priority")?.let(PriorityLevel::valueOf), text("deadline"), number("deadlineAtMillis"),
                    text("summaryNote"))
            }
        }
        val stats = obj.getValue("stats").jsonObject
        fun count(key: String) = stats.getValue(key).jsonPrimitive.int
        DailyBriefingContent(requireNotNull(obj.text("dateKey")), requireNotNull(obj.text("headline")),
            entries("urgentItems"), entries("openTodos"), entries("upcomingDeadlines"), entries("examAndCourseItems"),
            entries("opportunityItems"), entries("otherImportantItems"),
            BriefingStats(count("totalMessages"), count("urgentCount"), count("importantCount"), count("openTodoCount")))
    }.getOrNull()
}
