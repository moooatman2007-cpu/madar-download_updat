package com.example.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** Retries token registration whenever Android reports a usable network. */
class MadarPushTokenSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result {
        if (!MadarPushTokenManager.hasActiveAuthenticatedSession()) return Result.success()
        return if (MadarPushTokenManager.syncCurrentToken()) Result.success() else Result.retry()
    }
}