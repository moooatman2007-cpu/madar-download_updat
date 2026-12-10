package com.example.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.local.DatabaseProvider
import com.example.data.auth.AccountSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LessonReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val teacherId = inputData.getString(KEY_TEACHER_ID).orEmpty()
        val groupId = inputData.getString(KEY_GROUP_ID).orEmpty()
        val sessionId = inputData.getString(KEY_SESSION_ID).orEmpty()
        val groupName = inputData.getString(KEY_GROUP_NAME).orEmpty()
        val startTime = inputData.getString(KEY_START_TIME).orEmpty()
        val sessionDate = inputData.getString(KEY_SESSION_DATE).orEmpty()
        if (teacherId.isBlank() || groupId.isBlank() || sessionId.isBlank()) return@withContext Result.success()
        val activeTeacherId = AccountSessionManager.getActiveTeacherId()
        if (activeTeacherId != teacherId || !AccountSessionManager.isSessionActive(teacherId)) {
            return@withContext Result.success()
        }

        try {
            DatabaseProvider.init(applicationContext)
            val db = DatabaseProvider.getDatabase()
            val group = db.groupDao().getGroupById(teacherId, groupId) ?: return@withContext Result.success()
            if (!group.active) return@withContext Result.success()

            val saved = db.lessonSessionDao().getById(teacherId, sessionId)
            if (saved != null && saved.status != "SCHEDULED") return@withContext Result.success()

            MadarNotificationHelper.show(
                context = applicationContext,
                title = "تذكير بموعد الحصة",
                body = "موعد مجموعة $groupName يوم $sessionDate الساعة $startTime. افتح مدار لتسجيل بيانات الحصة.",
                notificationId = sessionId.hashCode(),
                data = mapOf("screen" to "lesson_calendar", "session_id" to sessionId)
            )
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val KEY_TEACHER_ID = "teacher_id"
        const val KEY_GROUP_ID = "group_id"
        const val KEY_SESSION_ID = "session_id"
        const val KEY_GROUP_NAME = "group_name"
        const val KEY_START_TIME = "start_time"
        const val KEY_SESSION_DATE = "session_date"
    }
}
