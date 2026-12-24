package com.jarvis.wakeword

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/** Alerts from JARVIS: reminders, briefings and "tap to continue" prompts. */
object Notify {
    private const val CHANNEL = "jarvis_alerts"

    fun allowed(context: Context) = Build.VERSION.SDK_INT < 33 ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

    /** Shows an alert. Tapping it runs [open], or opens JARVIS when [open] is null. */
    fun show(context: Context, id: Int, title: String, text: String, open: Intent? = null): Boolean {
        if (!allowed(context)) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Reminders and alerts", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val target = open ?: context.packageManager.getLaunchIntentForPackage(context.packageName)
        val tap = target?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            PendingIntent.getActivity(
                context, id, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL)
        else @Suppress("DEPRECATION") Notification.Builder(context)
        val notification = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setShowWhen(true)
            .build()
        return runCatching { manager.notify(id, notification) }.isSuccess
    }
}
