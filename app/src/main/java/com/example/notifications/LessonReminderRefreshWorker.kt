package com.example.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.auth.AccountSessionManager

/**
 * Keeps the rolling 14-day reminder horizon populated even when a teacher does not
 * open the app every day. WorkManager may defer execution under battery restrictions.
 */
class LessonReminderRefreshWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        val teacherId = AccountSessionManager.getActiveTeacherId()
            ?.takeIf { it.isNotBlank() && AccountSessionManager.isSessionActive(it) }
            ?: return Result.success()
        return try {
            LessonReminderScheduler.rebuild(applicationContext, teacherId, replaceExistingWork = false)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
