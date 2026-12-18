package com.example

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.CreateTeacherLearningMaterialRequest
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.HomeworkSubmission
import com.example.data.local.AppDatabase
import com.example.data.local.entity.HomeworkSubmissionEntity
import com.example.data.repository.HomeworkRemoteDataSource
import com.example.data.repository.SupabaseHomeworkRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfflineHomeworkActionsTest {
    private lateinit var db: AppDatabase
    private lateinit var remote: FakeHomeworkRemote
    private var syncScheduled = false

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor(Runnable::run)
            .setQueryExecutor(Runnable::run)
            .build()
        remote = FakeHomeworkRemote()
        syncScheduled = false
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun repository() = SupabaseHomeworkRepository(
        remoteDataSource = remote,
        teacherIdProvider = { "teacher_A" },
        sessionActiveChecker = { it == "teacher_A" },
        ioDispatcher = Dispatchers.Unconfined,
        homeworkDaoProvider = { db.homeworkDao() },
        submissionDaoProvider = { db.homeworkSubmissionDao() },
        outboxDaoProvider = { db.outboxDao() },
        transactionRunner = { block -> db.withTransaction { block() } },
        outboxScheduler = { syncScheduled = true },
    )

    private fun sampleSubmission() = HomeworkSubmission(
        id = "submission_1",
        homeworkId = "homework_1",
        familyStudentId = "family_student_1",
        teacherStudentId = "student_1",
        teacherId = "teacher_A",
        organizationId = "org_1",
        fileName = "answer.pdf",
        storageBucket = "family-homework-submissions",
        storagePath = "family_student_1/answer.pdf",
        mimeType = "application/pdf",
        byteSize = 1024,
        note = "حل الواجب",
        status = "SUBMITTED",
        score = null,
        maxScore = null,
        feedback = null,
        submittedAt = "2026-12-18T10:00:00Z",
        reviewedAt = null,
    )

    @Test
    fun dashboardPrefetchCachesSubmissionsAndOfflineFetchReturnsSameTenantCache() = runBlocking {
        remote.teacherSubmissions = listOf(sampleSubmission())

        val first = repository().refreshHomeworkSubmissionsForTeacher()
        assertTrue(first.isSuccess)
        assertEquals(1, db.homeworkSubmissionDao().getForTeacher("teacher_A").size)

        remote.failSubmissionFetch = true
        val offline = repository().fetchHomeworkSubmissionsForStudent("student_1")

        assertTrue(offline.isSuccess)
        assertEquals(listOf("submission_1"), offline.getOrThrow().map { it.id })
        assertEquals("teacher_A", offline.getOrThrow().single().teacherId)
    }

    @Test
    fun refreshingSubmissionsPreservesPreviouslyDownloadedAttachmentBytes() = runBlocking {
        val initial = sampleSubmission()
        db.homeworkSubmissionDao().upsert(
            HomeworkSubmissionEntity(
                submissionId = initial.id,
                teacherId = initial.teacherId,
                studentId = initial.teacherStudentId,
                payload = Json.encodeToString(initial),
                cachedAt = 100L,
                attachmentBytesBase64 = "encrypted-by-sqlcipher-cache",
            )
        )
        remote.teacherSubmissions = listOf(initial)

        val result = repository().refreshHomeworkSubmissionsForTeacher()

        assertTrue(result.isSuccess)
        assertEquals(
            "encrypted-by-sqlcipher-cache",
            db.homeworkSubmissionDao().getById("teacher_A", initial.id)?.attachmentBytesBase64,
        )
    }

    @Test
    fun offlineReviewUpdatesEncryptedRoomCacheAndEnqueuesOneScopedOperation() = runBlocking {
        val initial = sampleSubmission()
        db.homeworkSubmissionDao().upsert(
            HomeworkSubmissionEntity(
                submissionId = initial.id,
                teacherId = initial.teacherId,
                studentId = initial.teacherStudentId,
                payload = Json.encodeToString(initial),
                cachedAt = 100L,
            )
        )

        val result = repository().reviewHomeworkSubmission(
            submissionId = initial.id,
            score = 8.0,
            maxScore = 10.0,
            feedback = "أحسنت",
            returnToStudent = false,
        )

        assertTrue(result.isSuccess)
        assertTrue(syncScheduled)
        val saved = Json.decodeFromString<HomeworkSubmission>(
            db.homeworkSubmissionDao().getById("teacher_A", initial.id)!!.payload
        )
        assertEquals("REVIEWED", saved.status)
        assertEquals(8.0, saved.score!!, 0.001)
        val pending = db.outboxDao().getUnsyncedOperationsForTeacher("teacher_A")
        assertEquals(1, pending.size)
        assertEquals("HOMEWORK_SUBMISSION", pending.single().entityType)
        assertEquals("REVIEW", pending.single().operationType)
        assertEquals(initial.id, pending.single().entityId)
    }

    @Test
    fun offlineLearningMaterialIsQueuedWithStableClientRequestIdentity() = runBlocking {
        val result = repository().publishLearningMaterial(
            studentId = "student_1",
            title = "مراجعة الدرس",
            content = "اقرأ الملخص ثم حل الأسئلة.",
            resourceUrl = null,
            shareWithGroup = true,
        )

        assertTrue(result.isSuccess)
        assertTrue(syncScheduled)
        val pending = db.outboxDao().getUnsyncedOperationsForTeacher("teacher_A")
        assertEquals(1, pending.size)
        assertEquals("LEARNING_MATERIAL", pending.single().entityType)
        assertEquals("CREATE", pending.single().operationType)
        val payload = Json.decodeFromString<CreateTeacherLearningMaterialRequest>(pending.single().payload)
        assertEquals("student_1", payload.studentId)
        assertEquals("مراجعة الدرس", payload.title)
        assertTrue(payload.shareWithGroup)
        assertEquals(payload.clientRequestId, pending.single().entityId)
        assertFalse(payload.clientRequestId.isBlank())
    }

    private class FakeHomeworkRemote : HomeworkRemoteDataSource {
        var teacherSubmissions: List<HomeworkSubmission> = emptyList()
        var failSubmissionFetch: Boolean = false

        override suspend fun fetchHomeworkForStudent(teacherId: String, studentId: String) = emptyList<Homework>()
        override suspend fun fetchHomeworkForStudentByMonth(
            teacherId: String, studentId: String, startDate: String, endDate: String
        ) = emptyList<Homework>()
        override suspend fun fetchHomeworkForTeacher(teacherId: String) = emptyList<Homework>()
        override suspend fun insertHomework(dto: com.example.core.model.SupabaseHomeworkDto) = dto.toHomework()
        override suspend fun updateHomework(teacherId: String, dto: com.example.core.model.SupabaseHomeworkDto) = dto.toHomework()
        override suspend fun deleteHomework(teacherId: String, homeworkId: String) = Unit
        override suspend fun fetchHomeworkById(teacherId: String, homeworkId: String): Homework? = null
        override suspend fun fetchHomeworkSubmissionsForTeacher(teacherId: String): List<HomeworkSubmission> {
            if (failSubmissionFetch) throw IOException("offline")
            return teacherSubmissions.filter { it.teacherId == teacherId }
        }
        override suspend fun fetchHomeworkSubmissionsForStudent(teacherId: String, studentId: String): List<HomeworkSubmission> {
            if (failSubmissionFetch) throw IOException("offline")
            return teacherSubmissions.filter { it.teacherStudentId == studentId && it.teacherId == teacherId }
        }
        override suspend fun reviewHomeworkSubmission(
            submissionId: String, score: Double?, maxScore: Double?, feedback: String?, returnToStudent: Boolean
        ) = Unit
    }
}
