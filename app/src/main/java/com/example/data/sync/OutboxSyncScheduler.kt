package com.example.data.sync

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.local.DatabaseProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

object OutboxSyncScheduler {
    private const val TAG = "OutboxSyncScheduler"
    private const val UNIQUE_WORK_NAME = "midar_outbox_sync"

    @Volatile
    private var appContext: Context? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun scheduleSync() {
        val ctx = appContext ?: return
        try {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<OutboxSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(ctx).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        } catch (e: Exception) {
            Log.w(TAG, "Unable to enqueue OutboxSyncWorker: ${e.message}")
        }
    }

    fun reconcilePendingOperations(teacherId: String) {
        if (teacherId.isBlank()) return
        scope.launch {
            try {
                val pending = DatabaseProvider.getDatabase()
                    .outboxDao()
                    .getUnsyncedOperationsForTeacher(teacherId)
                if (pending.isNotEmpty()) {
                    scheduleSync()
                }
            } catch (e: Exception) {
                Log.w(TAG, "reconcilePendingOperations skipped: ${e.message}")
            }
        }
    }

    fun cancelSync() {
        val ctx = appContext ?: return
        try {
            WorkManager.getInstance(ctx).cancelUniqueWork(UNIQUE_WORK_NAME)
        } catch (e: Exception) {
            Log.w(TAG, "cancelSync failed: ${e.message}")
        }
    }
}
