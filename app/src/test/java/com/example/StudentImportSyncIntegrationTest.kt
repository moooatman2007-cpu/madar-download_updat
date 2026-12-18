package com.example

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.Exam
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.Homework
import com.example.core.model.HomeworkSubmission
import com.example.core.model.HomeworkStatus
import com.example.core.model.InsertStudentRequest
import com.example.core.model.LessonPayment
import com.example.core.model.Recitation
import com.example.core.model.Student
import com.example.core.model.SupabaseExamDto
import com.example.core.model.SupabaseGroupDto
import com.example.core.model.SupabaseHomeworkDto
import com.example.core.model.SupabaseRecitationDto
import com.example.core.model.SupabaseStudentInsertDto
import com.example.core.model.UpdateStudentOnlineDto
import com.example.core.model.UpsertAttendanceRequest
import com.example.core.model.UpsertLessonPaymentRequest
import com.example.data.auth.AccountSessionManager
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.local.mapper.toDomain
import com.example.data.repository.AttendanceRemoteDataSource
import com.example.data.repository.ExamRemoteDataSource
import com.example.data.repository.GradeRemoteDataSource
import com.example.data.repository.GroupRemoteDataSource
import com.example.data.repository.HomeworkRemoteDataSource
import com.example.data.repository.PaymentRemoteDataSource
import com.example.data.repository.RecitationRemoteDataSource
import com.example.data.repository.StudentRemoteDataSource
import com.example.data.repository.SupabaseStudentRepository
import com.example.data.sync.OutboxRemoteDependencies
import com.example.data.sync.OutboxSyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StudentImportSyncIntegrationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private val teacherId = "teacher-import-1"
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor(Runnable::run)
            .setQueryExecutor(Runnable::run)
            .build()
        DatabaseProvider.setDatabase(db, context)
        AccountSessionManager.setActiveTeacherId(teacherId)
    }

    @After
    fun tearDown() {
        AccountSessionManager.setActiveTeacherId(null)
        db.close()
        DatabaseProvider.resetForTesting()
    }

    @Test
    fun bulkImportSavesStudentsAndOutboxOpsAtomicallyWithCorrectTeacherAndGroupIds() = runBlocking {
        var schedulerCalls = 0
        val repo = buildRepo(
            remote = FakeStudentRemote(),
            scheduler = { schedulerCalls++ }
        )

        val drafts = listOf(
            Student(fullName = "أحمد خالد", gradeId = "grade-1", parentPhone = "01012345678", hasWhatsApp = true, alternativePhone = "01112345678", groupId = "group-sat"),
            Student(fullName = "مريم طارق", gradeId = "grade-1", parentPhone = "01298765432", hasWhatsApp = false, groupId = null),
            Student(fullName = "يوسف سمير", gradeId = "grade-2", parentPhone = "01555556666", hasWhatsApp = true, groupId = "group-sun")
        )

        val result = repo.addStudentsBulk(drafts)

        assertTrue(result.isSuccess)
        assertEquals(3, result.getOrThrow())
        assertEquals(1, schedulerCalls)

        val saved = db.studentDao().getAllStudentsSync(teacherId)
        assertEquals(3, saved.size)
        assertEquals(3, saved.map { it.studentId }.toSet().size)
        assertTrue(saved.all { it.teacherId == teacherId && it.studentId.isNotBlank() })

        val ahmed = saved.first { it.fullName == "أحمد خالد" }
        assertEquals("group-sat", ahmed.groupId)
        assertEquals("01112345678", ahmed.alternativePhone)
        assertTrue(ahmed.hasWhatsApp)

        val outboxOps = db.outboxDao().getUnsyncedOperationsForTeacher(teacherId)
        assertEquals(3, outboxOps.size)
        assertTrue(outboxOps.all { it.operationType == "INSERT" && it.entityType == "STUDENT" && it.status == "PENDING" && it.teacherId == teacherId })

        val ahmedReq = json.decodeFromString<InsertStudentRequest>(outboxOps.first { it.entityId == ahmed.studentId }.payload)
        assertEquals(teacherId, ahmedReq.teacherId)
        assertEquals("grade-1", ahmedReq.gradeId)
        assertEquals("group-sat", ahmedReq.groupId)
        assertEquals("01012345678", ahmedReq.parentPhone)
        assertEquals("01112345678", ahmedReq.alternativePhone)
    }

    @Test
    fun bulkImportTransactionFailureRollsBackBothStudentsAndOutboxWithZeroPartialState() = runBlocking {
        var schedulerCalls = 0
        val realOutboxDao = db.outboxDao()
        val failingOutboxDao = object : com.example.data.local.dao.OutboxDao by realOutboxDao {
            override suspend fun insertOperations(ops: List<com.example.data.local.entity.OutboxEntity>) {
                throw IllegalStateException("Simulated outbox write failure after student insert")
            }
        }
        val midTransactionFailRepo = SupabaseStudentRepository(
            remoteDataSource = FakeStudentRemote(),
            teacherIdProvider = { teacherId },
            sessionActiveChecker = { it == teacherId },
            ioDispatcher = Dispatchers.Unconfined,
            studentDaoProvider = { db.studentDao() },
            outboxDaoProvider = { failingOutboxDao },
            transactionRunner = { block -> db.withTransaction { block() } },
            outboxScheduler = { schedulerCalls++ }
        )

        val drafts = listOf(
            Student(fullName = "طالب 1", gradeId = "grade-1", parentPhone = "01011111111"),
            Student(fullName = "طالب 2", gradeId = "grade-1", parentPhone = "01022222222")
        )

        val failResult = midTransactionFailRepo.addStudentsBulk(drafts)
        assertTrue(failResult.isFailure)

        assertEquals(0, schedulerCalls)
        assertTrue(db.studentDao().getAllStudentsSync(teacherId).isEmpty())
        assertTrue(db.outboxDao().getUnsyncedOperationsForTeacher(teacherId).isEmpty())
    }

    @Test
    fun bulkImportRejectsCrossTeacherOwnershipViolation() = runBlocking {
        val repo = buildRepo(FakeStudentRemote())
        val drafts = listOf(
            Student(fullName = "طالب سليم", gradeId = "grade-1", parentPhone = "01011111111", teacherId = teacherId),
            Student(fullName = "طالب معلم آخر", gradeId = "grade-1", parentPhone = "01022222222", teacherId = "other-teacher")
        )

        val result = repo.addStudentsBulk(drafts)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is SecurityException)
        assertTrue(db.studentDao().getAllStudentsSync(teacherId).isEmpty())
        assertTrue(db.outboxDao().getUnsyncedOperationsForTeacher(teacherId).isEmpty())
    }

    @Test
    fun outboxWorkerSyncsImportedStudentsRetriesOfflineFailuresAndRecoversDuplicateKeyWithoutDuplicates() = runBlocking {
        val remote = FakeStudentRemote(shouldFail = true)
        val repo = buildRepo(remote)
        val drafts = listOf(
            Student(fullName = "رامي نبيل", gradeId = "grade-1", parentPhone = "01011112222", hasWhatsApp = true, groupId = "group-sat"),
            Student(fullName = "دينا سامح", gradeId = "grade-2", parentPhone = "01133334444", hasWhatsApp = false)
        )

        val savedCount = repo.addStudentsBulk(drafts).getOrThrow()
        assertEquals(2, savedCount)

        // Phase 1: Offline when worker first runs -> operations remain PENDING and retriable
        val remotes = buildOutboxRemotes(remote)
        val offlineReport = OutboxSyncWorker.syncPendingOperations(
            teacherId = teacherId,
            db = db,
            remotes = remotes,
            sessionChecker = { it == teacherId }
        )
        assertEquals(0, offlineReport.syncedCount)
        assertEquals(2, offlineReport.retryableFailureCount)
        assertEquals(0, remote.remoteStudents.size)
        val stillPending = db.outboxDao().getUnsyncedOperationsForTeacher(teacherId)
        assertEquals(2, stillPending.size)
        assertTrue(stillPending.all { it.status == "PENDING" && it.retryCount == 1 })

        // Phase 2: Back online -> worker syncs both students with group_id/has_whatsapp and updates local Room codes
        remote.shouldFail = false
        val onlineReport = OutboxSyncWorker.syncPendingOperations(
            teacherId = teacherId,
            db = db,
            remotes = remotes,
            sessionChecker = { it == teacherId }
        )
        assertEquals(2, onlineReport.syncedCount)
        assertEquals(0, onlineReport.retryableFailureCount)
        assertEquals(2, remote.remoteStudents.size)
        assertTrue(db.outboxDao().getUnsyncedOperationsForTeacher(teacherId).isEmpty())

        val syncedRami = db.studentDao().getAllStudentsSync(teacherId).first { it.fullName == "رامي نبيل" }
        assertTrue(syncedRami.studentCode.startsWith("ST-"))
        assertEquals("group-sat", syncedRami.groupId)
        assertNotEquals("", syncedRami.studentCode)

        // Phase 3: Simulate mid-flight ack loss where remote already stored the row and retry hits 23505 duplicate key
        val extraDraft = listOf(Student(fullName = "هند علاء", gradeId = "grade-1", parentPhone = "01255556666"))
        repo.addStudentsBulk(extraDraft).getOrThrow()
        val hendLocal = db.studentDao().getAllStudentsSync(teacherId).first { it.fullName == "هند علاء" }
        remote.remoteStudents.add(
            hendLocal.toDomain().copy(studentCode = "ST-9003")
        )
        remote.simulateDuplicateKeyOnInsert = true

        val retryReport = OutboxSyncWorker.syncPendingOperations(
            teacherId = teacherId,
            db = db,
            remotes = remotes,
            sessionChecker = { it == teacherId }
        )
        assertEquals(1, retryReport.syncedCount)
        assertEquals(3, remote.remoteStudents.size)
        assertTrue(db.outboxDao().getUnsyncedOperationsForTeacher(teacherId).isEmpty())
        assertEquals("ST-9003", db.studentDao().getStudentByIdSync(teacherId, hendLocal.studentId)?.studentCode)
    }

    private fun buildRepo(
        remote: FakeStudentRemote,
        scheduler: () -> Unit = {}
    ) = SupabaseStudentRepository(
        remoteDataSource = remote,
        teacherIdProvider = { teacherId },
        sessionActiveChecker = { it == teacherId },
        ioDispatcher = Dispatchers.Unconfined,
        studentDaoProvider = { db.studentDao() },
        outboxDaoProvider = { db.outboxDao() },
        transactionRunner = { block -> db.withTransaction { block() } },
        outboxScheduler = scheduler
    )

    private class FakeStudentRemote(
        var shouldFail: Boolean = false,
        var simulateDuplicateKeyOnInsert: Boolean = false,
        val remoteStudents: MutableList<Student> = mutableListOf()
    ) : StudentRemoteDataSource {
        private var seq = 100

        override suspend fun fetchStudents(teacherId: String): List<Student> {
            if (shouldFail) throw IOException("Offline")
            return remoteStudents.filter { it.teacherId == teacherId }
        }

        override suspend fun fetchStudentById(teacherId: String, studentId: String): Student? {
            if (shouldFail) throw IOException("Offline")
            return remoteStudents.firstOrNull { it.teacherId == teacherId && it.studentId == studentId }
        }

        override suspend fun fetchStudentByCode(teacherId: String, studentCode: String): Student? {
            if (shouldFail) throw IOException("Offline")
            return remoteStudents.firstOrNull { it.teacherId == teacherId && it.studentCode == studentCode }
        }

        override suspend fun insertStudent(dto: SupabaseStudentInsertDto): Student {
            if (shouldFail) throw IOException("Offline")
            if (simulateDuplicateKeyOnInsert && remoteStudents.any { it.studentId == dto.id }) {
                throw IllegalStateException("duplicate key value violates unique constraint (23505)")
            }
            seq++
            val created = Student(
                studentId = dto.id,
                studentCode = "ST-$seq",
                teacherId = dto.teacherId,
                gradeId = dto.gradeId,
                fullName = dto.fullName,
                parentPhone = dto.parentPhone,
                hasWhatsApp = dto.hasWhatsApp,
                alternativePhone = dto.alternativePhone,
                groupId = dto.groupId
            )
            remoteStudents.add(created)
            return created
        }

        override suspend fun updateStudent(teacherId: String, studentId: String, request: UpdateStudentOnlineDto) =
            throw UnsupportedOperationException()

        override suspend fun softDeleteStudent(teacherId: String, studentId: String, deletedAtIso: String) =
            throw UnsupportedOperationException()
    }

    private fun buildOutboxRemotes(studentRemote: StudentRemoteDataSource) = OutboxRemoteDependencies(
        studentRemote = studentRemote,
        gradeRemote = object : GradeRemoteDataSource {
            override suspend fun fetchTeacherProfile(teacherId: String) = null
            override suspend fun fetchGrades(teacherId: String) = emptyList<Grade>()
            override suspend fun fetchGradeById(teacherId: String, gradeId: String) = null
            override suspend fun insertGrade(teacherId: String, id: String, name: String, displayOrder: Int) =
                Grade(id = id, teacherId = teacherId, name = name, displayOrder = displayOrder)
            override suspend fun updateGrade(teacherId: String, id: String, name: String, displayOrder: Int) =
                Grade(id = id, teacherId = teacherId, name = name, displayOrder = displayOrder)
            override suspend fun updateGradeName(teacherId: String, id: String, name: String) = Unit
            override suspend fun hasStudentsInGrade(teacherId: String, gradeId: String) = false
            override suspend fun hasGroupsInGrade(teacherId: String, gradeId: String) = false
            override suspend fun deleteGrade(teacherId: String, id: String) = Unit
        },
        groupRemote = object : GroupRemoteDataSource {
            override suspend fun fetchGroups(teacherId: String) = emptyList<Group>()
            override suspend fun fetchGroupDays(teacherId: String) = emptyList<GroupDay>()
            override suspend fun fetchGroupById(teacherId: String, groupId: String) = null
            override suspend fun fetchGroupDaysForGroup(teacherId: String, groupId: String) = emptyList<GroupDay>()
            override suspend fun createGroup(group: Group) = group
            override suspend fun updateGroup(group: Group) = group
            override suspend fun setGroupActive(teacherId: String, groupId: String, active: Boolean) = null
            override suspend fun hasStudentsInGroup(teacherId: String, groupId: String) = false
            override suspend fun hasAttendanceInGroup(teacherId: String, groupId: String) = false
            override suspend fun deleteGroupDays(teacherId: String, groupId: String) = Unit
            override suspend fun insertGroupDays(days: List<GroupDay>) = Unit
            override suspend fun deleteGroupRow(teacherId: String, groupId: String) = Unit
            override suspend fun fetchStudentById(teacherId: String, studentId: String) = null
            override suspend fun updateStudentGroup(teacherId: String, studentId: String, groupId: String?) = Student()
        },
        attendanceRemote = object : AttendanceRemoteDataSource {
            override suspend fun fetchAttendanceForStudent(teacherId: String, studentId: String) = emptyList<Attendance>()
            override suspend fun fetchAttendanceForStudentByMonth(teacherId: String, studentId: String, startDate: String, endDate: String) = emptyList<Attendance>()
            override suspend fun fetchAllAttendanceForTeacher(teacherId: String) = emptyList<Attendance>()
            override suspend fun fetchTodayCountByStatus(teacherId: String, date: String, status: AttendanceStatus) = 0
            override suspend fun fetchStudentGroupId(teacherId: String, studentId: String) = null
            override suspend fun upsertAttendance(request: UpsertAttendanceRequest) =
                Attendance(attendanceId = "${request.studentId}_${request.date}", studentId = request.studentId, teacherId = request.teacherId, date = request.date, status = AttendanceStatus.PRESENT)
            override suspend fun upsertBatchAttendance(requests: List<UpsertAttendanceRequest>) = emptyList<Attendance>()
            override suspend fun deleteAttendanceById(teacherId: String, attendanceId: String) = Unit
            override suspend fun deleteAttendanceByStudentAndDate(teacherId: String, studentId: String, date: String) = Unit
            override suspend fun fetchAttendanceByDate(teacherId: String, studentId: String, date: String) = null
            override suspend fun fetchAttendanceForDate(teacherId: String, date: String) = emptyList<Attendance>()
        },
        recitationRemote = object : RecitationRemoteDataSource {
            override suspend fun fetchRecitationsForStudent(teacherId: String, studentId: String) = emptyList<Recitation>()
            override suspend fun fetchRecitationsForStudentByMonth(teacherId: String, studentId: String, startDate: String, endDate: String) = emptyList<Recitation>()
            override suspend fun fetchRecitationsCountThisMonth(teacherId: String, startDate: String, endDate: String) = 0
            override suspend fun fetchAllRecitationsForTeacher(teacherId: String) = emptyList<Recitation>()
            override suspend fun insertRecitation(dto: SupabaseRecitationDto) = throw UnsupportedOperationException()
            override suspend fun updateRecitation(teacherId: String, dto: SupabaseRecitationDto) = throw UnsupportedOperationException()
            override suspend fun deleteRecitation(teacherId: String, recitationId: String) = Unit
            override suspend fun fetchRecitationById(teacherId: String, recitationId: String) = null
        },
        examRemote = object : ExamRemoteDataSource {
            override suspend fun fetchExamsForStudent(teacherId: String, studentId: String) = emptyList<Exam>()
            override suspend fun fetchExamsForStudentByMonth(teacherId: String, studentId: String, startDate: String, endDate: String) = emptyList<Exam>()
            override suspend fun fetchExamsCountThisMonth(teacherId: String, startDate: String, endDate: String) = 0
            override suspend fun fetchAllExamsForTeacher(teacherId: String) = emptyList<Exam>()
            override suspend fun insertExam(dto: SupabaseExamDto) = throw UnsupportedOperationException()
            override suspend fun updateExam(teacherId: String, dto: SupabaseExamDto) = throw UnsupportedOperationException()
            override suspend fun deleteExam(teacherId: String, examId: String) = Unit
            override suspend fun fetchExamById(teacherId: String, examId: String) = null
        },
        homeworkRemote = object : HomeworkRemoteDataSource {
            override suspend fun fetchHomeworkForStudent(teacherId: String, studentId: String) = emptyList<Homework>()
            override suspend fun fetchHomeworkForStudentByMonth(teacherId: String, studentId: String, startDate: String, endDate: String) = emptyList<Homework>()
            override suspend fun fetchHomeworkForTeacher(teacherId: String) = emptyList<Homework>()
            override suspend fun insertHomework(dto: SupabaseHomeworkDto) = throw UnsupportedOperationException()
            override suspend fun updateHomework(teacherId: String, dto: SupabaseHomeworkDto) = throw UnsupportedOperationException()
            override suspend fun deleteHomework(teacherId: String, homeworkId: String) = Unit
            override suspend fun fetchHomeworkById(teacherId: String, homeworkId: String) = null
            override suspend fun fetchHomeworkSubmissionsForStudent(teacherId: String, studentId: String) = emptyList<HomeworkSubmission>()
            override suspend fun reviewHomeworkSubmission(
                submissionId: String,
                score: Double?,
                maxScore: Double?,
                feedback: String?,
                returnToStudent: Boolean
            ) = Unit
        },
        paymentRemote = object : PaymentRemoteDataSource {
            override suspend fun fetchMonthlyPayments(teacherId: String, year: Int, month: Int) = emptyList<LessonPayment>()
            override suspend fun fetchPaymentsForStudent(teacherId: String, studentId: String) = emptyList<LessonPayment>()
            override suspend fun fetchPaymentForStudent(teacherId: String, studentId: String, year: Int, month: Int) = null
            override suspend fun upsertPayment(request: UpsertLessonPaymentRequest) = throw UnsupportedOperationException()
        }
    )
}
