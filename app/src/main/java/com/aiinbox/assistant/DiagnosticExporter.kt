package com.aiinbox.assistant

import android.content.*
import android.os.Build
import androidx.core.content.FileProvider
import com.aiinbox.core.database.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

object DiagnosticExporter {
    internal fun mask(value: String?): String? = value?.let {
        val hash = MessageDigest.getInstance("SHA-256").digest(it.toByteArray())
            .take(4).joinToString("") { byte -> "%02x".format(byte) }
        "[redacted len=${it.length} sha=$hash]"
    }

    private fun JSONObject.field(key: String, value: Any?) = put(key, value ?: JSONObject.NULL)

    internal fun analysisFields(a: MessageAnalysisEntity, redacted: Boolean): Map<String, Any?> {
        fun safe(value: String?) = if (redacted) mask(value) else value
        return with(a) {
            mapOf("messageId" to messageId, "createdAtMillis" to createdAtMillis, "status" to status,
                "priority" to priority, "confidence" to confidence, "actionRequired" to actionRequired,
                "isFallback" to isFallback, "fromCache" to fromCache, "modelName" to modelName,
                "promptTokens" to promptTokens, "completionTokens" to completionTokens,
                "estimatedCostUsd" to estimatedCostUsd, "alertNotifiedAtMillis" to alertNotifiedAtMillis,
                "summary" to safe(summary), "reason" to safe(reason), "suggestedAction" to safe(suggestedAction),
                "deadline" to safe(deadline), "originalQuote" to safe(originalQuote), "errorMessage" to safe(errorMessage))
        }
    }

    private fun message(m: CapturedMessageEntity, redacted: Boolean): JSONObject {
        fun safe(value: String?) = if (redacted) mask(value) else value
        val meta = runCatching { JSONObject(m.diagnosticMetaJson) }.getOrDefault(JSONObject())
        if (redacted) {
            meta.remove("rawExtrasPreview")
            if (!meta.isNull("channelId")) meta.field("channelId", mask(meta.getString("channelId")))
        }
        return JSONObject()
            .field("id", m.id)
            .field("sourceType", m.sourceType)
            .field("packageName", m.packageName)
            .field("notificationKey", safe(m.notificationKey))
            .field("notificationId", m.notificationId)
            .field("notificationTag", safe(m.notificationTag))
            .field("groupKey", safe(m.groupKey))
            .field("chatType", m.chatType)
            .field("conversationLabel", safe(m.conversationLabel))
            .field("groupName", safe(m.groupName))
            .field("sender", safe(m.sender))
            .field("body", safe(m.body))
            .field("rawTitle", safe(m.rawTitle))
            .field("rawText", safe(m.rawText))
            .field("receivedAtMillis", m.receivedAtMillis)
            .field("sourceMessageTimeMillis", m.sourceMessageTimeMillis)
            .field("foldedCount", m.foldedCount)
            .field("captureStatus", m.captureStatus)
            .field("contentKind", m.contentKind)
            .field("parseNotes", m.parseNotes)
            .field("diagnosticMetaJson", meta)
            .field("dedupeFingerprint", safe(m.dedupeFingerprint))
            .field("duplicateCount", m.duplicateCount)
            .field("firstSeenAtMillis", m.firstSeenAtMillis)
            .field("lastSeenAtMillis", m.lastSeenAtMillis)
    }

    private fun directory(context: Context) = File(context.cacheDir, "exports")

    fun clearCache(context: Context) {
        directory(context).listFiles()?.filter { it.name.startsWith("ai-inbox-report-") }
            ?.forEach { check(it.delete()) }
    }

    fun prepare(context: Context, data: ExportSnapshot, redacted: Boolean = true): Intent {
        val p = NotificationAccessHelper.read(context)
        val now = System.currentTimeMillis()
        val header = JSONObject().put("version", BuildConfig.VERSION_NAME)
            .put("sdk", Build.VERSION.SDK_INT).put("model", Build.MODEL)
            .put("exportedAtMillis", now).put("redacted", redacted)
            .put("permissions", JSONObject().put("listener", p.access)
                .put("post", p.post).put("ignoringBatteryOptimizations", p.unrestricted))
            .put("stats", with(data.stats) {
                JSONObject().put("totalCount", totalCount).put("totalDuplicates", totalDuplicates)
                    .put("wechatCount", wechatCount).put("wecomCount", wecomCount)
                    .put("incompleteCount", incompleteCount)
            })
            .put("aiUsage", with(data.usage) {
                JSONObject().put("todayCalls", todayCalls).put("todayTokens", todayTokens)
                    .put("todayCostUsd", todayCostUsd).put("totalCalls", totalCalls)
                    .put("totalTokens", totalTokens).put("totalCostUsd", totalCostUsd)
                    .put("cacheHits", cacheHits).put("fallbacks", fallbacks).put("errors", errors)
            })
            .put("events", JSONArray(data.events.map {
                JSONObject().field("id", it.id).field("createdAtMillis", it.createdAtMillis)
                    .field("eventType", it.eventType).field("packageName", it.packageName)
                    .field("summary", it.summary).field("detail", it.detail)
            }))
        val dir = directory(context).apply { mkdirs() }
        val file = File(dir, "ai-inbox-report-$now.json")
        try {
            file.bufferedWriter().use { writer ->
                writer.append(header.toString().dropLast(1)).append(",\n\"messages\":[")
                data.messages.forEachIndexed { index, item ->
                    if (index > 0) writer.append(',')
                    writer.appendLine().append(message(item, redacted).toString())
                }
                writer.appendLine("],\"analyses\":[")
                data.analyses.forEachIndexed { index, analysis ->
                    if (index > 0) writer.append(',')
                    val obj = JSONObject()
                    analysisFields(analysis, redacted).forEach { (name, value) -> obj.field(name, value) }
                    writer.appendLine().append(obj.toString())
                }
                writer.appendLine("]}")
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            return Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newUri(context.contentResolver, "诊断报告", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "分享诊断报告")
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }
}
