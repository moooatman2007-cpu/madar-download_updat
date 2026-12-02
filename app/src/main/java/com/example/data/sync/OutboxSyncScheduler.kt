package com.example.data.sync

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.SupabaseClientProvider
import com.example.data.local.DatabaseProvider
import io.github.jan.supabase.auth.auth
import java.util.concurrent.TimeUnit

object OutboxSyncScheduler {
    fun scheduleSync() {
        enqueue(ExistingWorkPolicy.KEEP)
    }

    suspend fun reconcilePendingOperations(teacherId: String) {
        if (teacherId.isBlank()) return
        try {
            val pending = DatabaseProvider.getDatabase().outboxDao().getPendingOperationsForTeacher(teacherId)
            if (pending.isNotEmpty()) {
                scheduleSync()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun retryNow() {
        enqueue(ExistingWorkPolicy.REPLACE)
    }

    private fun enqueue(policy: ExistingWorkPolicy) {
        try {
            val user = try { SupabaseClientProvider.client.auth.currentUserOrNull() } catch (_: Exception) { null }
            val teacherId = SupabaseClientProvider.mockTeacherId ?: user?.id
            if (teacherId.isNullOrBlank()) {
                // Prevent scheduling sync when no teacher is authenticated
                return
            }

            val context = DatabaseProvider.context
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<OutboxSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "outbox_sync",
                policy,
                request
            )
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun cancelSync() {
        try {
            val context = DatabaseProvider.context
            WorkManager.getInstance(context).cancelUniqueWork("outbox_sync")
        } catch (e: Throwable) {
            // Ignored in unit tests or if WorkManager is unavailable
        }
    }
}
