package com.aiinbox.assistant

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationManagerCompat

data class Permissions(val access: Boolean, val post: Boolean, val unrestricted: Boolean)

object NotificationAccessHelper {
    private fun component(context: Context) = ComponentName(context, InboxNotificationListenerService::class.java)

    fun isNotificationListenerEnabled(context: Context): Boolean =
        runCatching { NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName) }
            .getOrDefault(false) || runCatching {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?.split(':')?.any { ComponentName.unflattenFromString(it) == component(context) } == true
        }.getOrDefault(false)

    fun isPostNotificationsGranted(context: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

    fun isIgnoringBatteryOptimizations(context: Context) = runCatching {
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true
    }.getOrDefault(false)

    fun read(context: Context) = Permissions(isNotificationListenerEnabled(context),
        isPostNotificationsGranted(context), isIgnoringBatteryOptimizations(context))

    private fun open(context: Context, intent: Intent): Boolean {
        val fallback = Intent(Settings.ACTION_SETTINGS)
        return runCatching {
            val target = intent.takeIf { it.resolveActivity(context.packageManager) != null } ?: fallback
            context.startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.recoverCatching { context.startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    fun channelSettings(context: Context, channelId: String): Boolean {
        fun launch(action: String) = runCatching {
            val intent = Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            if (action == Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS) {
                intent.putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
            }
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        return launch(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS) || launch(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    }

    fun listener(context: Context) = open(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    fun details(context: Context) = open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}")))
    fun battery(context: Context) = open(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))

    fun requestRebind(context: Context): Result<Unit> = runCatching {
        check(isNotificationListenerEnabled(context))
        NotificationListenerService.requestRebind(component(context))
    }
}
