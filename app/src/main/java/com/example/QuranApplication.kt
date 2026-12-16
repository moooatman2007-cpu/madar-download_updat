package com.example

import android.app.Application
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.DatabaseProvider
import com.example.data.repository.RepositoryProvider
import com.example.data.sync.OutboxSyncScheduler
import com.example.notifications.MadarNotificationHelper
import com.example.notifications.LessonReminderScheduler
import com.example.notifications.MadarPushTokenManager

class QuranApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AccountSessionManager.init(this)
        DatabaseProvider.init(this)
        OutboxSyncScheduler.init(this)
        LessonReminderScheduler.init(this)
        RepositoryProvider.init(this)
        SupabaseClientProvider.init(this)
        MadarPushTokenManager.init(this)
        MadarNotificationHelper.createChannel(this)
        // Requeue pending and interrupted Outbox operations after process recreation
        // using the encrypted local snapshot without blocking on Supabase client auth state.
        AccountSessionManager.getRestorableLocalSession()?.teacherId?.let { teacherId ->
            OutboxSyncScheduler.reconcilePendingOperations(teacherId)
            LessonReminderScheduler.scheduleForTeacher(teacherId)
            MadarPushTokenManager.scheduleSyncForCurrentSession()
        }
    }
}
