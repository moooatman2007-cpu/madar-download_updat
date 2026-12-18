package com.example.notifications

import android.content.Context
import android.util.Log
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.WorkManager
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.LessonCalendarEngine
import com.example.core.model.LessonSession
import com.example.data.local.DatabaseProvider
import com.example.data.local.mapper.toDomain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

object LessonReminderScheduler {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Only one rebuild may cancel/recreate tagged requests at a time; calendar navigation,
    // login restoration, and group edits can otherwise race and leave reminders unscheduled.
    private val rebuildMutex = Mutex()
    private const val ZONE = "Africa/Cairo"
    private const val DAYS_AHEAD = 14

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        enqueuePeriodicRefresh(context.applicationContext)
    }

    private fun enqueuePeriodicRefresh(context: Context) {
        try {
            val refreshRequest = PeriodicWorkRequestBuilder<LessonReminderRefreshWorker>(
                12, TimeUnit.HOURS
            ).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "lesson_reminder_refresh",
                ExistingPeriodicWorkPolicy.KEEP,
                refreshRequest
            )
        } catch (e: IllegalStateException) {
            // WorkManagerInitializer is deliberately disabled in some Robolectric tests.
            // The app must still start; retry registration whenever a real schedule is rebuilt.
            Log.w("LessonReminderScheduler", "WorkManager is not ready; periodic refresh will be retried.", e)
        }
    }

    fun scheduleForTeacher(teacherId: String) {
        if (teacherId.isBlank()) return
        val context = appContext ?: return
        scope.launch {
            enqueuePeriodicRefresh(context)
            runCatching { rebuild(context, teacherId) }
        }
    }

    suspend fun rebuild(context: Context, teacherId: String, replaceExistingWork: Boolean = true) = rebuildMutex.withLock {
        val db = DatabaseProvider.getDatabase()
        val today = LocalDate.now(ZoneId.of(ZONE))
        val until = today.plusDays(DAYS_AHEAD.toLong())
        val groupEntities = db.groupDao().observeGroupsByTeacher(teacherId).first().filter { it.active }
        val groups = groupEntities.map {
            Group(
                id = it.id, teacherId = it.teacherId, gradeId = it.gradeId, name = it.name,
                active = it.active, startTime = it.startTime, endTime = it.endTime,
                capacity = it.capacity, location = it.location, createdAt = it.createdAt, updatedAt = it.updatedAt
            )
        }
        val groupIds = groups.mapTo(mutableSetOf()) { it.id }
        val days = db.groupDayDao().getGroupDaysByTeacher(teacherId)
            .filter { it.groupId in groupIds }
            .map { GroupDay(it.teacherId, it.groupId, it.dayOfWeek) }
        val saved = db.lessonSessionDao().getForDateRange(teacherId, today.toString(), until.toString())
            .map { it.toDomain() }
        val sessions = LessonCalendarEngine.applySavedStatuses(
            LessonCalendarEngine.generateRegularSessions(teacherId, groups, days, today, until),
            saved
        )

        val manager = WorkManager.getInstance(context)
        if (replaceExistingWork) {
            runCatching { manager.cancelAllWorkByTag(tagForTeacher(teacherId)).result.get() }
        }
        val now = LocalDateTime.now(ZoneId.of(ZONE))
        sessions.filter { it.status == LessonSession.STATUS_SCHEDULED }.forEach { session ->
            val start = LessonCalendarEngine.normalizeTime(session.startTime) ?: return@forEach
            val beginsAt = LocalDate.parse(session.sessionDate).atTime(start)
            val reminderAt = beginsAt.minusMinutes(15)
            val delay = Duration.between(now, reminderAt).toMillis()
            if (delay <= 0L) return@forEach
            val group = groups.firstOrNull { it.id == session.groupId } ?: return@forEach
            val data = Data.Builder()
                .putString(LessonReminderWorker.KEY_TEACHER_ID, teacherId)
                .putString(LessonReminderWorker.KEY_GROUP_ID, session.groupId)
                .putString(LessonReminderWorker.KEY_SESSION_ID, session.id)
                .putString(LessonReminderWorker.KEY_GROUP_NAME, group.name)
                .putString(LessonReminderWorker.KEY_START_TIME, session.startTime)
                .putString(LessonReminderWorker.KEY_SESSION_DATE, session.sessionDate)
                .build()
            val request = OneTimeWorkRequestBuilder<LessonReminderWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setInputData(data)
                .addTag(tagForTeacher(teacherId))
                .build()
            manager.enqueueUniqueWork(
                "lesson_reminder_${session.id}",
                if (replaceExistingWork) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                request
            )
        }
    }

    private fun tagForTeacher(teacherId: String) = "lesson-reminder-$teacherId"
}
