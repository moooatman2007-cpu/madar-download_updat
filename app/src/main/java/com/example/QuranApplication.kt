package com.example

import android.app.Application
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.DatabaseProvider
import com.example.data.repository.RepositoryProvider
import com.example.data.sync.OutboxSyncScheduler

class QuranApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DatabaseProvider.init(this)
        OutboxSyncScheduler.init(this)
        RepositoryProvider.init(this)
        SupabaseClientProvider.init(this)
        // Requeue pending and interrupted Outbox operations after process recreation.
        AccountSessionManager.getActiveTeacherId()?.let(OutboxSyncScheduler::reconcilePendingOperations)
    }
}
