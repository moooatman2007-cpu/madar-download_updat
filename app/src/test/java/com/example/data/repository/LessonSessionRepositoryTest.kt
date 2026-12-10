package com.example.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.Group
import com.example.core.model.LessonSession
import com.example.data.local.AppDatabase
import com.example.data.local.mapper.toEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LessonSessionRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var remote: FakeLessonSessionRemote
    private lateinit var repository: LessonSessionRepository
    private val teacherId = "teacher-calendar-test"
    private val groupId = "10000000-0000-0000-0000-000000000001"

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor(Runnable::run)
            .build()
        remote = FakeLessonSessionRemote()
        repository = LessonSessionRepository(
            databaseProvider = { db },
            remote = remote,
            teacherIdProvider = { teacherId },
            sessionChecker = { it == teacherId },
            scheduleReminders = {}
        )
        runBlocking {
            db.groupDao().insertGroup(
                Group(
                    id = groupId,
                    teacherId = teacherId,
                    gradeId = "grade-1",
                    name = "مجموعة اختبار",
                    startTime = "15:00",
                    endTime = "16:00"
                ).toEntity()
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun saveStoresSessionAndOutboxAtomicallyForOfflineSync() = runBlocking {
        val lesson = sampleSession()
        val result = repository.saveSession(lesson)

        assertTrue(result.isSuccess)
        assertEquals(lesson.id, db.lessonSessionDao().getById(teacherId, lesson.id)?.id)
        val pending = db.outboxDao().getPendingOperationsForTeacher(teacherId)
        assertEquals(1, pending.size)
        assertEquals("LESSON_SESSION", pending.single().entityType)
        assertEquals("UPSERT", pending.single().operationType)
        assertEquals(lesson.id, pending.single().entityId)
        assertEquals(lesson.id, repository.observeSessions(teacherId).first().single().id)
    }

    @Test
    fun savingPostponedAndMakeupRowsCreatesBothOutboxItems() = runBlocking {
        val original = sampleSession().copy(status = LessonSession.STATUS_POSTPONED)
        val makeup = original.copy(
            id = "20000000-0000-0000-0000-000000000002",
            sessionDate = "2026-12-15",
            sessionType = LessonSession.TYPE_MAKEUP,
            status = LessonSession.STATUS_SCHEDULED,
            sourceSessionId = original.id
        )
        val result = repository.saveSessionsAtomically(listOf(original, makeup))

        assertTrue(result.isSuccess)
        assertNotNull(db.lessonSessionDao().getById(teacherId, original.id))
        assertNotNull(db.lessonSessionDao().getById(teacherId, makeup.id))
        assertEquals(2, db.outboxDao().getPendingOperationsForTeacher(teacherId).size)
    }

    @Test
    fun rejectsCrossTeacherSessionAndUnknownGroup() = runBlocking {
        val crossTeacher = sampleSession().copy(teacherId = "other-teacher")
        assertTrue(repository.saveSession(crossTeacher).isFailure)

        val unknownGroup = sampleSession().copy(
            id = "30000000-0000-0000-0000-000000000003",
            groupId = "40000000-0000-0000-0000-000000000004"
        )
        assertTrue(repository.saveSession(unknownGroup).isFailure)
        assertTrue(db.outboxDao().getPendingOperationsForTeacher(teacherId).isEmpty())
    }

    @Test
    fun refreshNeverOverwritesLocallyQueuedChanges() = runBlocking {
        val local = sampleSession().copy(status = LessonSession.STATUS_COMPLETED)
        repository.saveSession(local).getOrThrow()
        remote.rows += local.copy(status = LessonSession.STATUS_CANCELLED)
        remote.rows += sampleSession().copy(
            id = "50000000-0000-0000-0000-000000000005",
            status = LessonSession.STATUS_COMPLETED
        )

        repository.refreshSessions(teacherId, "2026-12-01", "2026-12-31").getOrThrow()

        assertEquals(
            LessonSession.STATUS_COMPLETED,
            db.lessonSessionDao().getById(teacherId, local.id)?.status
        )
        assertNotNull(db.lessonSessionDao().getById(teacherId, "50000000-0000-0000-0000-000000000005"))
    }

    private fun sampleSession() = LessonSession(
        id = "10000000-0000-0000-0000-000000000010",
        teacherId = teacherId,
        groupId = groupId,
        sessionDate = "2026-12-14",
        startTime = "15:00",
        endTime = "16:00",
        status = LessonSession.STATUS_SCHEDULED
    )

    private class FakeLessonSessionRemote : LessonSessionRemoteDataSource {
        val rows = mutableListOf<LessonSession>()
        override suspend fun fetchSessions(teacherId: String, fromDate: String, toDate: String) =
            rows.filter { it.teacherId == teacherId && it.sessionDate in fromDate..toDate }

        override suspend fun upsertSession(session: LessonSession): LessonSession {
            rows.removeAll { it.id == session.id && it.teacherId == session.teacherId }
            rows += session
            return session
        }

        override suspend fun deleteSession(teacherId: String, sessionId: String) {
            rows.removeAll { it.id == sessionId && it.teacherId == teacherId }
        }
    }
}
