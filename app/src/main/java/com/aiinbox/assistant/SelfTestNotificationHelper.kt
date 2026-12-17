package com.aiinbox.assistant

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import kotlinx.coroutines.delay

object SelfTestNotificationHelper {
    private const val CHANNEL = "self_test_channel"

    @SuppressLint("MissingPermission")
    suspend fun post(context: Context) {
        check(NotificationAccessHelper.isPostNotificationsGranted(context))
        val manager = checkNotNull(context.getSystemService(NotificationManager::class.java))
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "本地自测", NotificationManager.IMPORTANCE_DEFAULT))
        check(manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL).importance > 0)
        fun builder() = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification).setOnlyAlertOnce(true)
        fun send(id: Int, title: String, text: String) {
            manager.notify(id, builder().setContentTitle(title).setContentText(text).build())
        }
        repeat(2) {
            send(101, "测试联系人", "明天上午 10:00 交实验报告")
            delay(450)
        }
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName("我").build())
            .setConversationTitle("测试课程群").setGroupConversation(true)
            .addMessage("紧急：考试确认将在 10 分钟后截止，请立即填表，否则无法参加考试。",
                System.currentTimeMillis(), Person.Builder().setName("助教").build())
        manager.notify(102, builder().setStyle(style).build())
        delay(400)
        send(103, "测试联系人", "[图片]")
        delay(400)
        send(104, "微信", "你收到了一条消息")
    }
}
