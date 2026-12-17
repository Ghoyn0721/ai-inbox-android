package com.aiinbox.assistant.notification

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import androidx.core.app.NotificationCompat
import com.aiinbox.assistant.MainActivity
import com.aiinbox.assistant.NotificationAccessHelper
import com.aiinbox.assistant.R
import com.aiinbox.assistant.sourceName
import com.aiinbox.core.contract.PriorityLevel
import com.aiinbox.core.database.MessageWithAnalysis

class PriorityAlertNotifier(private val context: Context) {
    companion object {
        const val CHANNEL_P0 = "p0_urgent_popup_v2"
        const val CHANNEL_P1 = "p1_important_popup_v1"
        val ALERT_CHANNELS = setOf(CHANNEL_P0, CHANNEL_P1, "p0_urgent_alerts")
        const val EXTRA_OPEN_MESSAGE_ID = "open_message_id"
    }

    private val manager = checkNotNull(context.getSystemService(NotificationManager::class.java))
    private val defaultSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    private val audio = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

    private fun pattern(isP0: Boolean) = if (isP0) longArrayOf(0, 280, 140, 320) else longArrayOf(0, 180)

    // Android retains the user's sound and vibration settings after initial channel creation.
    fun ensureChannels(vibrate: Boolean = true) {
        fun channel(id: String, name: String) =
            NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(defaultSound, audio)
                enableLights(true)
                if (vibrate) vibrationPattern = pattern(id == CHANNEL_P0)
                enableVibration(vibrate)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
        manager.createNotificationChannels(listOf(
            channel(CHANNEL_P0, "P0 紧急弹窗提醒"),
            channel(CHANNEL_P1, "P1 重要消息提醒")
        ))
    }

    fun send(item: MessageWithAnalysis, vibrate: Boolean): Boolean {
        val m = item.message
        val a = item.analysis ?: return false
        val priority = when (a.priority) {
            "P0" -> PriorityLevel.P0
            "P1" -> PriorityLevel.P1
            else -> return false
        }
        val chatName = m.groupName ?: m.conversationLabel ?: m.sender ?: "新消息"
        return post(m.id, priority, vibrate, sourceName(m.sourceType), chatName,
            a.summary ?: "新消息", a.suggestedAction, a.deadline)
    }

    fun sendTestAlert(priority: PriorityLevel, vibrate: Boolean): Boolean = when (priority) {
        PriorityLevel.P0 -> post(-100L, priority, vibrate, "自测", "考试通知测试",
            "考试确认即将结束，请检查横幅、提示音和震动。", "核对提醒效果")
        PriorityLevel.P1 -> post(-101L, priority, vibrate, "自测", "学院邮件测试",
            "已收到面试安排，请检查横幅、提示音和震动。", "核对提醒效果")
        else -> false
    }

    @SuppressLint("MissingPermission")
    private fun post(
        id: Long, priority: PriorityLevel, vibrate: Boolean, source: String, chatName: String,
        summary: String, action: String?, deadline: String? = null
    ): Boolean {
        if (!NotificationAccessHelper.isPostNotificationsGranted(context) || !manager.areNotificationsEnabled()) return false
        ensureChannels(vibrate)
        val isP0 = priority == PriorityLevel.P0
        val channelId = if (isP0) CHANNEL_P0 else CHANNEL_P1
        val channel = manager.getNotificationChannel(channelId) ?: return false
        if (channel.importance == NotificationManager.IMPORTANCE_NONE) return false
        val intent = Intent(context, MainActivity::class.java).setData(Uri.parse("aiinbox://message/$id"))
        if (id > 0) intent.putExtra(EXTRA_OPEN_MESSAGE_ID, id)
        val pending = PendingIntent.getActivity(context, id.toInt(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val title = if (isP0) "【紧急 · $source】$chatName" else "【重要 · $source】$chatName"
        val details = listOfNotNull(summary, action?.let { "建议 · $it" }, deadline?.let { "截止 · $it" })
            .joinToString("\n")
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(if (isP0) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_MESSAGE)
            .setSound(defaultSound).setSilent(false)
            .apply { if (vibrate) setVibrate(pattern(isP0)) }
            .setOnlyAlertOnce(false)
            .setContentText(summary).setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(pending).setAutoCancel(true).build()
        manager.notify("alert_$id", id.toInt(), notification)
        return true
    }

    fun cancel(messageId: Long) {
        manager.cancel("alert_$messageId", messageId.toInt())
        manager.cancel(messageId.toString(), 0) // Alerts posted before 0.2.2.
    }

    fun cancelAll() = manager.cancelAll()
}
