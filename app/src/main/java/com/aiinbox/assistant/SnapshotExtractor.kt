package com.aiinbox.assistant

import android.app.Notification
import android.app.Person
import android.os.Build
import android.os.Bundle
import android.service.notification.StatusBarNotification
import com.aiinbox.core.contract.*
import org.json.JSONArray
import org.json.JSONObject

@Suppress("DEPRECATION")
internal object SnapshotExtractor {
    private fun Bundle.stringValue(key: String) = runCatching {
        (get(key) as? CharSequence)?.toString()
    }.getOrNull()

    private fun readItem(bundle: Bundle): RawMessagingItem = with(bundle) {
        val person = if (Build.VERSION.SDK_INT >= 28) (get("sender_person") as? Person)?.name else null
        RawMessagingItem(person?.toString() ?: stringValue("sender"), stringValue("text"),
            (get("time") as? Long)?.takeIf { it > 0 })
    }

    fun read(sbn: StatusBarNotification, preview: Boolean): RawNotificationSnapshot {
        val n = sbn.notification
        val extras = n.extras ?: Bundle.EMPTY
        val template = extras.stringValue(Notification.EXTRA_TEMPLATE)
        val summary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0
        val group = runCatching { extras.get("android.isGroupConversation") as? Boolean }.getOrNull()
        val items = runCatching { extras.getParcelableArray(Notification.EXTRA_MESSAGES) }
            .getOrNull().orEmpty().filterIsInstance<Bundle>()
            .mapNotNull { runCatching { readItem(it) }.getOrNull() }
        val lines = runCatching { extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES) }
            .getOrNull().orEmpty().mapNotNull { runCatching { it?.toString() }.getOrNull() }
        val keys = runCatching { extras.keySet().sorted() }.getOrDefault(emptyList())
        val types = JSONObject()
        val values = JSONObject()
        for (key in keys) {
            val value = runCatching { extras.get(key) }.getOrNull()
            types.put(key, value?.javaClass?.simpleName ?: "null")
            if (preview && values.length() < 32) {
                runCatching {
                    when (value) {
                        is CharSequence -> values.put(key, value.toString().take(160))
                        is Boolean -> values.put(key, value)
                        is Number -> values.put(key, value.toString().take(40))
                        else -> Unit
                    }
                }
            }
        }
        val meta = JSONObject()
            .put("template", template ?: JSONObject.NULL)
            .put("channelId", n.channelId ?: JSONObject.NULL)
            .put("category", n.category ?: JSONObject.NULL)
            .put("flags", n.flags)
            .put("isOngoing", sbn.isOngoing)
            .put("isGroupSummary", summary)
            .put("isGroupConversation", group ?: JSONObject.NULL)
            .put("hasContentView", n.contentView != null)
            .put("hasBigContentView", n.bigContentView != null)
            .put("messagingItemCount", items.size)
            .put("textLineCount", lines.size)
            .put("extraKeys", JSONArray(keys))
            .put("extraTypes", types)
        if (preview) meta.put("rawExtrasPreview", values)
        return RawNotificationSnapshot(
            packageName = sbn.packageName, notificationKey = sbn.key, notificationId = sbn.id,
            tag = sbn.tag, groupKey = sbn.groupKey, postTimeMillis = sbn.postTime,
            whenMillis = n.`when`, channelId = n.channelId, category = n.category, flags = n.flags,
            isOngoing = sbn.isOngoing, isGroupSummary = summary, template = template,
            title = extras.stringValue(Notification.EXTRA_TITLE),
            titleBig = extras.stringValue(Notification.EXTRA_TITLE_BIG),
            text = extras.stringValue(Notification.EXTRA_TEXT),
            bigText = extras.stringValue(Notification.EXTRA_BIG_TEXT),
            subText = extras.stringValue(Notification.EXTRA_SUB_TEXT),
            conversationTitle = extras.stringValue(Notification.EXTRA_CONVERSATION_TITLE),
            isGroupConversation = group, messages = items, textLines = lines,
            tickerText = n.tickerText?.toString(), diagnosticMetaJson = meta.toString()
        )
    }
}
