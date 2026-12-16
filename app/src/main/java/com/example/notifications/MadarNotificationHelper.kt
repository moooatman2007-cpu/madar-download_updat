package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object MadarNotificationHelper {
    const val CHANNEL_ID = "midar_admin_broadcasts_v1"
    const val CHANNEL_CHAT_ID = "midar_chat_messages_v1"
    const val CHANNEL_LESSON_REMINDERS_ID = "midar_lesson_reminders_v1"

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "إشعارات مدار",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "إشعارات حساب المدرّس والتحديثات المهمة في مدار"
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_CHAT_ID,
                "رسائل ومحادثات مدار",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "تنبيهات فورية للرسائل الجديدة من أولياء الأمور والطلاب"
                setShowBadge(true)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_LESSON_REMINDERS_ID,
                "تذكيرات الحصص",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "تذكير قبل مواعيد الحصص ومواعيد المجموعات"
            }
        )
    }

    fun channelFor(data: Map<String, String>): String {
        val destination = data["destination"].orEmpty().uppercase()
        val type = data["type"].orEmpty().uppercase()
        val eventType = data["event_type"].orEmpty().uppercase()
        val screen = data["screen"].orEmpty().lowercase()
        val deepLink = data["deep_link"].orEmpty().lowercase()

        val isChat = destination == "TEACHER_MESSAGES" ||
            screen.contains("message") ||
            deepLink.contains("/messages") ||
            type.contains("CHAT") ||
            eventType.contains("CHAT") ||
            !data["thread_id"].isNullOrBlank()
        if (isChat) return CHANNEL_CHAT_ID

        val isLesson = screen == "lesson_calendar" ||
            destination.contains("LESSON") ||
            type.contains("LESSON") ||
            eventType.contains("LESSON")
        if (isLesson) return CHANNEL_LESSON_REMINDERS_ID

        return CHANNEL_ID
    }

    fun show(
        context: Context,
        title: String,
        body: String,
        notificationId: Int,
        data: Map<String, String> = emptyMap(),
        channelId: String? = null
    ) {
        val appContext = context.applicationContext
        createChannel(appContext)

        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data.forEach { (key, value) -> putExtra("fcm_$key", value) }
            val deepLink = data["deep_link"] ?: (if (data["screen"] == "lesson_calendar") {
                "madar://teacher/lessons"
            } else null)
            deepLink?.let { link ->
                runCatching { Uri.parse(link) }.getOrNull()?.let { this.data = it }
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val resolvedChannel = channelId?.takeIf { it.isNotBlank() } ?: channelFor(data)
        val isChat = resolvedChannel == CHANNEL_CHAT_ID
        val notification = NotificationCompat.Builder(appContext, resolvedChannel)
            .setSmallIcon(R.drawable.ic_notification_madar)
            .setContentTitle(title.ifBlank { "إشعار من مدار" })
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(if (isChat) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()

        try {
            if (NotificationManagerCompat.from(appContext).areNotificationsEnabled()) {
                NotificationManagerCompat.from(appContext).notify(notificationId, notification)
            }
        } catch (_: SecurityException) {
            // Notification permission can be revoked while the app process is alive.
        }
    }
}