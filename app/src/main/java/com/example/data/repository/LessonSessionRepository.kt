package com.example.data.repository

import androidx.room.withTransaction
import com.example.core.model.LessonCalendarEngine
import com.example.core.model.LessonSession
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.local.entity.OutboxEntity
import com.example.data.local.mapper.toDomain
import com.example.data.local.mapper.toEntity
import com.example.data.sync.OutboxSyncScheduler
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class LessonSessionRepository(
    private val databaseProvider: () -> AppDatabase = { DatabaseProvider.getDatabase() },
    private val remote: LessonSessionRemoteDataSource = SupabaseLessonSessionRemoteDataSource(),
    private val teacherIdProvider: () -> String? = {
        SupabaseClientProvider.mockTeacherId
            ?: try { SupabaseClientProvider.client.auth.currentUserOrNull()?.id } catch (_: Exception) { null }
    },
    private val sessionChecker: (String) -> Boolean = { AccountSessionManager.isSessionActive(it) },
    private val scheduleReminders: () -> Unit = {
        AccountSessionManager.getActiveTeacherId()?.let(com.example.notifications.LessonReminderScheduler::scheduleForTeacher)
    }
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun observeSessions(teacherId: String): Flow<List<LessonSession>> =
        databaseProvider().lessonSessionDao().observeForTeacher(teacherId).map { rows ->
            rows.map { it.toDomain() }
        }

    suspend fun saveSession(session: LessonSession): Result<LessonSession> =
        saveSessionsAtomically(listOf(session)).map { it.single() }

    /**
     * A make-up operation changes two records (the original occurrence and its replacement).
     * Persist both records and both outbox operations in one Room transaction, so offline
     * failure cannot leave an orphaned postponed lesson.
     */
    suspend fun saveSessionsAtomically(sessions: List<LessonSession>): Result<List<LessonSession>> =
        withContext(Dispatchers.IO) {
            if (sessions.isEmpty()) return@withContext Result.failure(IllegalArgumentException("لا توجد حصص لحفظها."))
            val requestedTeacher = sessions.first().teacherId
            val authorizedTeacherId = resolveTeacher(requestedTeacher)
                ?: return@withContext Result.failure(SecurityException("انتهت الجلسة أو لا تملك صلاحية تعديل هذه الحصة."))
            try {
                require(sessions.all { it.teacherId == authorizedTeacherId }) {
                    "لا يمكن حفظ حصص لأكثر من حساب مدرس في عملية واحدة."
                }
                val db = databaseProvider()
                val normalized = sessions.map { session ->
                    require(session.id.isNotBlank() && session.groupId.isNotBlank())
                    UUID.fromString(session.id)
                    session.sourceSessionId?.let(UUID::fromString)
                    LocalDate.parse(session.sessionDate)
                    require(session.sessionType in setOf(LessonSession.TYPE_REGULAR, LessonSession.TYPE_MAKEUP))
                    require(session.status in setOf(
                        LessonSession.STATUS_SCHEDULED,
                        LessonSession.STATUS_COMPLETED,
                        LessonSession.STATUS_CANCELLED,
                        LessonSession.STATUS_POSTPONED
                    ))
                    val start = LessonCalendarEngine.normalizeTime(session.startTime)
                        ?: throw IllegalArgumentException("وقت بداية الحصة غير صحيح.")
                    val end = LessonCalendarEngine.normalizeTime(session.endTime)
                        ?: throw IllegalArgumentException("وقت نهاية الحصة غير صحيح.")
                    require(end.isAfter(start)) { "وقت نهاية الحصة يجب أن يكون بعد وقت بدايتها." }
                    val group = db.groupDao().getGroupById(authorizedTeacherId, session.groupId)
                        ?: throw IllegalArgumentException("المجموعة غير موجودة ضمن حساب المدرس الحالي.")
                    require(group.teacherId == authorizedTeacherId) {
                        "لا يمكن تسجيل حصة لمجموعة تخص حساباً آخر."
                    }
                    val now = Instant.now().toString()
                    session.copy(
                        teacherId = authorizedTeacherId,
                        startTime = start.toString(),
                        endTime = end.toString(),
                        createdAt = session.createdAt ?: now,
                        updatedAt = now
                    )
                }
                val baseTimestamp = System.currentTimeMillis()
                db.withTransaction {
                    db.lessonSessionDao().upsertAll(normalized.map { it.toEntity() })
                    db.outboxDao().insertOperations(
                        normalized.mapIndexed { index, session ->
                            OutboxEntity(
                                id = "LESSON_SESSION_${session.id}_${UUID.randomUUID()}",
                                operationType = "UPSERT",
                                entityType = "LESSON_SESSION",
                                entityId = session.id,
                                payload = json.encodeToString(session),
                                createdAt = baseTimestamp + index,
                                status = "PENDING",
                                teacherId = authorizedTeacherId
                            )
                        }
                    )
                }
                OutboxSyncScheduler.scheduleSync()
                scheduleReminders()
                Result.success(normalized)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Result.failure(if (e.isScheduleConflict()) e.toArabicScheduleConflictException() else e)
            }
        }

    suspend fun refreshSessions(teacherId: String, fromDate: String, toDate: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val authorizedTeacherId = resolveTeacher(teacherId)
                ?: return@withContext Result.failure(SecurityException("انتهت الجلسة الحالية."))
            try {
                LocalDate.parse(fromDate)
                LocalDate.parse(toDate)
                val remoteRows = remote.fetchSessions(authorizedTeacherId, fromDate, toDate)
                val db = databaseProvider()
                val pendingIds = db.outboxDao().getUnsyncedOperationsForTeacher(authorizedTeacherId)
                    .filter { it.entityType == "LESSON_SESSION" }
                    .mapTo(mutableSetOf()) { it.entityId }
                val safeRows = remoteRows.filter {
                    it.teacherId == authorizedTeacherId && it.id !in pendingIds
                }
                db.withTransaction {
                    db.lessonSessionDao().upsertAll(safeRows.map { it.toEntity() })
                }
                Result.success(Unit)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun resolveTeacher(requestedTeacherId: String): String? {
        if (requestedTeacherId.isBlank()) return null
        val active = teacherIdProvider()?.takeIf { it.isNotBlank() } ?: return null
        if (active != requestedTeacherId || !sessionChecker(active)) return null
        return active
    }
}
