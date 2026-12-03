package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.BatchSyncStatus
import com.example.core.model.Student
import com.example.core.model.SupabaseStudentInsertDto
import com.example.core.model.UpdateStudentOnlineDto
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.repository.StudentRemoteDataSource
import com.example.data.repository.SupabaseStudentRepository
import com.example.data.sync.OutboxRemoteDependencies
import com.example.data.sync.OutboxSyncWorker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RepositoryOutboxIntegrationTest {

    private lateinit var db: AppDatabase
    private lateinit var studentRepository: SupabaseStudentRepository
    private var failRemote: Throwable? = UnknownHostException("offline")
    private val serverStudents = linkedMapOf<String, Student>()
    private var nextCode = 1

    private val fakeStudentRemote = object : StudentRemoteDataSource {
        override suspend fun fetchStudents(teacherId: String): List<Student> {
            failRemote?.let { throw it }
            return serverStudents.values.filter { it.teacherId == teacherId && it.deletedAt == null }
        }

        override suspend fun fetchStudentById(teacherId: String, studentId: String): Student? {
            failRemote?.let { throw it }
            return serverStudents[studentId]?.takeIf { it.teacherId == teacherId && it.deletedAt == null }
        }

        override suspend fun fetchStudentByCode(teacherId: String, studentCode: String): Student? {
            failRemote?.let { throw it }
            return serverStudents.values.firstOrNull {
                it.teacherId == teacherId && it.studentCode == studentCode && it.deletedAt == null
            }
        }

        override suspend fun insertStudent(dto: SupabaseStudentInsertDto): Student {
            failRemote?.let { throw it }
            val created = Student(
                studentId = dto.id,
                studentCode = "ST-%05d".format(nextCode++),
                fullName = dto.fullName,
                gradeId = dto.gradeId,
                parentPhone = dto.parentPhone,
                hasWhatsApp = dto.hasWhatsApp,
                alternativePhone = dto.alternativePhone,
                teacherId = dto.teacherId
            )
            serverStudents[created.studentId] = created
            return created
        }

        override suspend fun updateStudent(
            teacherId: String,
            studentId: String,
            request: UpdateStudentOnlineDto
        ): Student {
            failRemote?.let { throw it }
            val current = serverStudents[studentId]?.takeIf { it.teacherId == teacherId }
                ?: throw NoSuchElementException("Not found")
            val updated = current.copy(
                fullName = request.fullName,
                gradeId = request.gradeId,
                parentPhone = request.parentPhone,
                hasWhatsApp = request.hasWhatsApp,
                alternativePhone = request.alternativePhone,
                groupId = request.groupId
            )
            serverStudents[studentId] = updated
            return updated
        }

        override suspend fun softDeleteStudent(teacherId: String, studentId: String, deletedAtIso: String) {
            failRemote?.let { throw it }
            serverStudents[studentId]?.let {
                serverStudents[studentId] = it.copy(deletedAt = deletedAtIso)
            }
        }
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor(Runnable::run)
            .setQueryExecutor(Runnable::run)
            .build()
        DatabaseProvider.setDatabase(db, context)

        SupabaseClientProvider.mockTeacherId = "teacher_x"
        AccountSessionManager.setActiveTeacherId("teacher_x")
        failRemote = UnknownHostException("offline")
        serverStudents.clear()

        studentRepository = SupabaseStudentRepository(
            remoteDataSource = fakeStudentRemote,
            teacherIdProvider = { "teacher_x" },
            sessionActiveChecker = { true }
        )
    }

    @After
    fun tearDown() {
        AccountSessionManager.setActiveTeacherId(null)
        SupabaseClientProvider.mockTeacherId = null
        db.close()
        DatabaseProvider.resetForTesting()
    }

    @Test
    fun testOfflineStudentInsertQueuesInRoomAndOutboxThenSyncsWithServerCode() = runBlocking {
        val result = studentRepository.addStudent(
            fullName = "Ahmad Ali",
            gradeId = "grade_1",
            parentPhone = "01012345678",
            hasWhatsApp = true,
            alternativePhone = null
        )

        assertTrue(result.isSuccess)
        val syncResult = result.getOrThrow()
        assertEquals(BatchSyncStatus.QUEUED_OFFLINE, syncResult.syncStatus)
        val localStudent = syncResult.data
        assertEquals("", localStudent.studentCode)

        val storedLocal = db.studentDao().getStudentByIdSync("teacher_x", localStudent.studentId)
        assertNotNull(storedLocal)
        assertEquals("Ahmad Ali", storedLocal?.fullName)

        val pendingOps = db.outboxDao().getUnsyncedOperationsForTeacher("teacher_x")
        assertEquals(1, pendingOps.size)
        assertEquals("INSERT", pendingOps[0].operationType)
        assertEquals("STUDENT", pendingOps[0].entityType)

        // Restore network -> OutboxSyncWorker syncs and populates server-generated studentCode
        failRemote = null
        val report = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_x",
            db = db,
            remotes = OutboxRemoteDependencies(studentRemote = fakeStudentRemote),
            sessionChecker = { true }
        )

        assertEquals(1, report.syncedCount)
        assertTrue(db.outboxDao().getUnsyncedOperationsForTeacher("teacher_x").isEmpty())
        val syncedLocal = db.studentDao().getStudentByIdSync("teacher_x", localStudent.studentId)
        assertEquals("ST-00001", syncedLocal?.studentCode)
    }

    @Test
    fun testOfflineStudentUpdateQueuesInRoomAndOutboxThenSyncs() = runBlocking {
        serverStudents["s_123"] = Student(
            studentId = "s_123",
            studentCode = "ST-00123",
            fullName = "Old Name",
            gradeId = "grade_1",
            parentPhone = "01000000000",
            teacherId = "teacher_x"
        )

        val updatedInput = serverStudents["s_123"]!!.copy(fullName = "New Offline Name")
        val result = studentRepository.updateStudent(updatedInput)
        assertTrue(result.isSuccess)
        assertEquals("New Offline Name", db.studentDao().getStudentByIdSync("teacher_x", "s_123")?.fullName)
        assertEquals(1, db.outboxDao().getUnsyncedOperationsForTeacher("teacher_x").size)

        failRemote = null
        val report = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_x",
            db = db,
            remotes = OutboxRemoteDependencies(studentRemote = fakeStudentRemote),
            sessionChecker = { true }
        )

        assertEquals(1, report.syncedCount)
        assertEquals("New Offline Name", serverStudents["s_123"]?.fullName)
    }

    @Test
    fun testOfflineStudentDeleteRemovesLocalAndQueuesOutbox() = runBlocking {
        serverStudents["s_del"] = Student(
            studentId = "s_del",
            studentCode = "ST-00999",
            fullName = "Delete Target",
            gradeId = "grade_1",
            parentPhone = "01099999999",
            teacherId = "teacher_x"
        )
        failRemote = null
        assertTrue(studentRepository.refreshStudents().isSuccess)
        assertEquals(1, studentRepository.getStudents().first().size)

        failRemote = UnknownHostException("offline")
        val result = studentRepository.deleteStudent("s_del")
        assertTrue(result.isSuccess)
        assertEquals(BatchSyncStatus.QUEUED_OFFLINE, result.getOrThrow().syncStatus)
        assertNull(db.studentDao().getStudentByIdSync("teacher_x", "s_del"))

        failRemote = null
        val report = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_x",
            db = db,
            remotes = OutboxRemoteDependencies(studentRemote = fakeStudentRemote),
            sessionChecker = { true }
        )

        assertEquals(1, report.syncedCount)
        assertNotNull(serverStudents["s_del"]?.deletedAt)
    }
}
