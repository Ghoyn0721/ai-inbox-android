package com.aiinbox.assistant.notification

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import com.aiinbox.assistant.MainActivity
import com.aiinbox.assistant.NotificationAccessHelper
import com.aiinbox.assistant.R
import com.aiinbox.core.database.MessageAnalysisEntity

class PriorityAlertNotifier(private val context: Context) {
    companion object {
        const val CHANNEL_ID = "p0_urgent_alerts"
        const val EXTRA_OPEN_MESSAGE_ID = "open_message_id"
    }

    private val manager = checkNotNull(context.getSystemService(NotificationManager::class.java))

    @SuppressLint("MissingPermission")
    fun send(result: MessageAnalysisEntity): Boolean {
        if (!NotificationAccessHelper.isPostNotificationsGranted(context) || !manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "P0 紧急消息", NotificationManager.IMPORTANCE_HIGH))
        if (manager.getNotificationChannel(CHANNEL_ID).importance == NotificationManager.IMPORTANCE_NONE) return false
        val id = result.messageId
        val intent = Intent(context, MainActivity::class.java)
            .setData(Uri.parse("aiinbox://message/$id")).putExtra(EXTRA_OPEN_MESSAGE_ID, id)
        val pending = PendingIntent.getActivity(context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val details = listOfNotNull(result.summary, result.suggestedAction?.let { "建议 · $it" },
            result.deadline?.let { "截止 · $it" }).joinToString("\n")
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("P0 · 紧急消息")
            .setContentText(result.summary).setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(pending).setAutoCancel(true).build()
        manager.notify(id.toString(), 0, notification)
        return true
    }

    fun cancel(messageId: Long) = manager.cancel(messageId.toString(), 0)
    fun cancelAll() = manager.cancelAll()
}
