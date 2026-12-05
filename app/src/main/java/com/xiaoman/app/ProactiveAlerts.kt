package com.xiaoman.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/** 主动说话的「说出来」：本地通知。开关读 设置→更多→系统通知 的 prefs。 */
object ProactiveAlerts {
    private const val CHANNEL_ID = "xiaoman-proactive"

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val prefs = Prefs.of(context)
        val dnd = prefs.getBoolean("notify.dnd", false)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "小满",
            if (dnd) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_HIGH,
        )
        channel.description = "她想找你的时候、出事的时候"
        channel.enableVibration(prefs.getBoolean("notify.vibrate", true))
        if (!prefs.getBoolean("notify.sound", true)) channel.setSound(null, null)
        manager.createNotificationChannel(channel)
    }

    fun isAllowed(context: Context): Boolean = context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() ?: false

    /** 重要的事提醒总开关；新键 notifyImportant，旧数据回退 notify.find（兼容） */
    private fun importantEnabled(context: Context): Boolean {
        val prefs = Prefs.of(context)
        return if (prefs.contains("notifyImportant")) {
            prefs.getBoolean("notifyImportant", true)
        } else {
            prefs.getBoolean("notify.find", true)
        }
    }

    fun notify(context: Context, title: String, text: String, id: Int = 1000, force: Boolean = false): Boolean {
        val prefs = Prefs.of(context)
        if (!force && !importantEnabled(context)) return false
        ensureChannel(context)
        val dnd = prefs.getBoolean("notify.dnd", false)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        builder
            .setSmallIcon(R.drawable.ic_notif_cat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(pending)
        if (!dnd && prefs.getBoolean("notify.vibrate", true)) builder.setVibrate(longArrayOf(0, 120))
        if (!dnd && prefs.getBoolean("notify.sound", true)) builder.setDefaults(Notification.DEFAULT_SOUND)
        return try {
            context.getSystemService(NotificationManager::class.java)?.notify(id, builder.build())
            java.io.File(context.filesDir, "proactive.log").appendText(
                "posted id=" + id + " title=" + title + " allowed=" + isAllowed(context) + System.lineSeparator(),
            )
            true
        } catch (t: Throwable) {
            runCatching {
                java.io.File(context.filesDir, "proactive.log").appendText(
                    "post-fail id=" + id + " " + t.javaClass.simpleName + ": " + t.message + System.lineSeparator(),
                )
            }
            false
        }
    }
}
