package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.Exam
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.Homework
import com.example.core.model.HomeworkSubmission
import com.example.core.model.LessonPayment
import com.example.core.model.Recitation
import com.example.core.model.Student
import com.example.core.model.SupabaseExamDto
import com.example.core.model.SupabaseHomeworkDto
import com.example.core.model.SupabaseRecitationDto
import com.example.core.model.SupabaseStudentInsertDto
import com.example.core.model.UpdateStudentOnlineDto
import com.example.core.model.UpsertAttendanceRequest
import com.example.core.model.UpsertLessonPaymentRequest
import com.example.data.auth.AccountSessionManager
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.local.entity.OutboxEntity
import com.example.data.repository.AttendanceRemoteDataSource
import com.example.data.repository.ExamRemoteDataSource
import com.example.data.repository.GradeRemoteDataSource
import com.example.data.repository.GroupRemoteDataSource
import com.example.data.repository.HomeworkRemoteDataSource
import com.example.data.repository.PaymentRemoteDataSource
import com.example.data.repository.RecitationRemoteDataSource
import com.example.data.repository.StudentRemoteDataSource
import com.example.data.sync.DefaultSyncManager
import com.example.data.sync.NetworkMonitor
import com.example.data.sync.OutboxErrorKind
import com.example.data.sync.OutboxRemoteDependencies
import com.example.data.sync.OutboxSyncErrorClassifier
import com.example.data.sync.OutboxSyncWorker
import com.example.data.sync.SyncState
import com.example.data.sync.toSafeUiItem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OutboxSyncAlertFixTest {

    private lateinit var db: AppDatabase
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor(Runnable::run)
            .setQueryExecutor(Runnable::run)
            .build()
        DatabaseProvider.setDatabase(db, context)
        AccountSessionManager.setActiveTeacherId("teacher_A")
    }

    @After
    fun tearDown() {
        AccountSessionManager.setActiveTeacherId(null)
        db.close()
        DatabaseProvider.resetForTesting()
    }

    @Test
    fun failedOpForTeacherBDoesNotShowAlertForTeacherA() = runBlocking {
        db.outboxDao().insertOperation(
            OutboxEntity(
                id = "op_b_failed",
                operationType = "INSERT",
                entityType = "GRADE",
                entityId = "grade_b",
                payload = json.encodeToString(Grade(id = "grade_b", name = "G-B", displayOrder = 1, teacherId = "teacher_B")),
                createdAt = 100L,
                status = "FAILED",
                retryCount = 10,
                lastError = "timeout",
                teacherId = "teacher_B"
            )
        )

        assertEquals(0, db.outboxDao().observeFailedCount("teacher_A").first())
        assertEquals(0, db.outboxDao().observePendingCount("teacher_A").first())
        assertTrue(db.outboxDao().observeUnsyncedOperationsForTeacher("teacher_A").first().isEmpty())

        assertEquals(1, db.outboxDao().observeFailedCount("teacher_B").first())
        assertEquals(1, db.outboxDao().observeUnsyncedOperationsForTeacher("teacher_B").first().size)
    }

    @Test
    fun failedOpForTeacherAShowsRightAlertAndDetails() = runBlocking {
        db.outboxDao().insertOperation(
            OutboxEntity(
                id = "op_a_failed",
                operationType = "UPSERT",
                entityType = "ATTENDANCE",
                entityId = "st_1_2026-12-15",
                payload = "{}",
                createdAt = 200L,
                status = "FAILED",
                retryCount = 10,
                lastError = "SocketTimeoutException: timed out",
                teacherId = "teacher_A"
            )
        )

        assertEquals(1, db.outboxDao().observeFailedCount("teacher_A").first())
        val items = db.outboxDao().observeUnsyncedOperationsForTeacher("teacher_A").first().map { it.toSafeUiItem() }
        assertEquals(1, items.size)
        assertEquals("FAILED", items[0].status)
        assertEquals("الحضور والغياب", items[0].entityTypeLabelAr)
        assertEquals("حفظ", items[0].operationTypeLabelAr)
        assertEquals(10, items[0].retryCount)
        assertEquals(OutboxErrorKind.NETWORK, items[0].errorSummary?.kind)
        assertTrue(items[0].canRetry)
    }

    @Test
    fun manualRetryAfterMaxRetriesResetsCounterPreservesIdentityAndSyncsToClearAlert() = runBlocking {
        val originalPayload = json.encodeToString(
            Grade(id = "grade_retry", name = "الصف الأول", displayOrder = 1, teacherId = "teacher_A")
        )
        val originalCreatedAt = 123456789L
        db.outboxDao().insertOperation(
            OutboxEntity(
                id = "op_max_retries",
                operationType = "INSERT",
                entityType = "GRADE",
                entityId = "grade_retry",
                payload = originalPayload,
                createdAt = originalCreatedAt,
                status = "FAILED",
                retryCount = OutboxSyncWorker.MAX_RETRIES,
                lastError = "timeout",
                teacherId = "teacher_A"
            )
        )

        // Cannot retry across teachers
        assertEquals(0, db.outboxDao().retryFailedOperationForTeacher("op_max_retries", "teacher_B"))
        assertEquals("FAILED", db.outboxDao().getOperationById("op_max_retries")?.status)

        // Safe manual retry moves to PENDING with retryCount = 0; NEVER marks SYNCED directly
        assertEquals(1, db.outboxDao().retryFailedOperationForTeacher("op_max_retries", "teacher_A"))
        val requeued = db.outboxDao().getOperationById("op_max_retries")
        assertNotNull(requeued)
        assertEquals("PENDING", requeued!!.status)
        assertEquals(0, requeued.retryCount)
        assertEquals("op_max_retries", requeued.id)
        assertEquals("grade_retry", requeued.entityId)
        assertEquals(originalPayload, requeued.payload)
        assertEquals(originalCreatedAt, requeued.createdAt)
        assertEquals(0, db.outboxDao().observeFailedCount("teacher_A").first())
        assertEquals(1, db.outboxDao().observePendingCount("teacher_A").first())

        // Worker runs and succeeds -> alert cleared automatically
        val report = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = buildFakeRemotes(),
            sessionChecker = { it == "teacher_A" }
        )
        assertEquals(1, report.syncedCount)
        assertEquals("SYNCED", db.outboxDao().getOperationById("op_max_retries")?.status)
        assertEquals(0, db.outboxDao().observeFailedCount("teacher_A").first())
        assertEquals(0, db.outboxDao().observePendingCount("teacher_A").first())
    }

    @Test
    fun operationFailingAgainUpdatesWithNewSanitizedError() = runBlocking {
        db.outboxDao().insertOperation(
            OutboxEntity(
                id = "op_refail",
                operationType = "INSERT",
                entityType = "GRADE",
                entityId = "grade_refail",
                payload = json.encodeToString(Grade(id = "grade_refail", name = "G", displayOrder = 1, teacherId = "teacher_A")),
                createdAt = 500L,
                status = "FAILED",
                retryCount = 10,
                lastError = "timeout",
                teacherId = "teacher_A"
            )
        )

        assertEquals(1, db.outboxDao().retryFailedOperationForTeacher("op_refail", "teacher_A"))

        val remotes = buildFakeRemotes(
            onInsertGrade = {
                throw SecurityException("""42501 permission denied {"phone":"01012345678","amount":250.50,"email":"a@b.com"}""")
            }
        )
        val report = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { true }
        )

        assertEquals(1, report.permanentFailureCount)
        val updated = db.outboxDao().getOperationById("op_refail")!!
        assertEquals("FAILED", updated.status)
        assertEquals(1, updated.retryCount)
        assertFalse(updated.lastError.orEmpty().contains("01012345678"))
        assertFalse(updated.lastError.orEmpty().contains("250.50"))
        assertFalse(updated.lastError.orEmpty().contains("a@b.com"))

        val uiItem = updated.toSafeUiItem()
        assertEquals(OutboxErrorKind.PERMISSION, uiItem.errorSummary?.kind)
        assertTrue(uiItem.errorSummary?.isManualRetryBlocked == true)
        assertFalse(uiItem.canRetry)
    }

    @Test
    fun pendingAndSyncingAreNotCountedAsFailed() = runBlocking {
        db.outboxDao().insertOperations(
            listOf(
                OutboxEntity(
                    id = "op_pending",
                    operationType = "INSERT",
                    entityType = "GRADE",
                    entityId = "g1",
                    payload = "{}",
                    createdAt = 1L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                ),
                OutboxEntity(
                    id = "op_syncing",
                    operationType = "INSERT",
                    entityType = "GRADE",
                    entityId = "g2",
                    payload = "{}",
                    createdAt = 2L,
                    status = "SYNCING",
                    teacherId = "teacher_A"
                )
            )
        )

        assertEquals(0, db.outboxDao().observeFailedCount("teacher_A").first())
        assertEquals(2, db.outboxDao().observePendingCount("teacher_A").first())
    }

    @Test
    fun retryingPaymentAndAttendanceDoesNotDuplicateOperationsOrRecords() = runBlocking {
        val log = mutableListOf<String>()
        val paymentReq = UpsertLessonPaymentRequest(
            teacherId = "teacher_A",
            studentId = "st_dup",
            year = 2026,
            month = 12,
            amount = 150.0,
            isPaid = true,
            paidAt = "2026-12-15T10:00:00Z"
        )
        val attReq = UpsertAttendanceRequest(
            teacherId = "teacher_A",
            studentId = "st_dup",
            groupId = "grp_dup",
            date = "2026-12-15",
            status = "PRESENT",
            note = null
        )

        db.outboxDao().insertOperations(
            listOf(
                OutboxEntity(
                    id = "op_pay_dup",
                    operationType = "UPSERT",
                    entityType = "PAYMENT",
                    entityId = "st_dup_2026_12",
                    payload = json.encodeToString(paymentReq),
                    createdAt = 100L,
                    status = "FAILED",
                    retryCount = 10,
                    lastError = "timeout",
                    teacherId = "teacher_A"
                ),
                OutboxEntity(
                    id = "op_att_dup",
                    operationType = "UPSERT",
                    entityType = "ATTENDANCE",
                    entityId = "st_dup_2026-12-15",
                    payload = json.encodeToString(attReq),
                    createdAt = 200L,
                    status = "FAILED",
                    retryCount = 10,
                    lastError = "timeout",
                    teacherId = "teacher_A"
                )
            )
        )

        assertEquals(1, db.outboxDao().retryFailedOperationForTeacher("op_pay_dup", "teacher_A"))
        assertEquals(1, db.outboxDao().retryFailedOperationForTeacher("op_att_dup", "teacher_A"))
        // Still exactly 2 rows (no duplicated operations)
        assertEquals(2, db.outboxDao().observeUnsyncedOperationsForTeacher("teacher_A").first().size)

        val report = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = buildFakeRemotes(log),
            sessionChecker = { true }
        )
        assertEquals(2, report.syncedCount)
        assertEquals(1, log.count { it == "PAYMENT:UPSERT" })
        assertEquals(1, log.count { it == "ATTENDANCE:UPSERT" })
    }

    @Test
    fun accountSwitchingIsolatesSyncManagerAndInterruptedSyncRecovery() = runBlocking {
        db.outboxDao().insertOperations(
            listOf(
                OutboxEntity(
                    id = "op_syncing_a",
                    operationType = "INSERT",
                    entityType = "GRADE",
                    entityId = "ga",
                    payload = "{}",
                    createdAt = 1L,
                    status = "SYNCING",
                    teacherId = "teacher_A"
                ),
                OutboxEntity(
                    id = "op_failed_b",
                    operationType = "INSERT",
                    entityType = "GRADE",
                    entityId = "gb",
                    payload = "{}",
                    createdAt = 2L,
                    status = "FAILED",
                    retryCount = 10,
                    lastError = "timeout",
                    teacherId = "teacher_B"
                )
            )
        )

        val teacherFlow = MutableStateFlow<String?>("teacher_A")
        val fakeNetwork = object : NetworkMonitor {
            override val isOnline = MutableStateFlow(true)
        }
        val testScope = TestScope(UnconfinedTestDispatcher())
        val syncManager = DefaultSyncManager(
            networkMonitor = fakeNetwork,
            outboxDao = db.outboxDao(),
            scope = testScope,
            teacherIdFlow = teacherFlow
        )

        // Wait for teacher_A status
        val statusA = syncManager.syncStatus.first { it.state != SyncState.IDLE }
        assertEquals(SyncState.SYNCING, statusA.state)
        assertEquals(1, statusA.pendingCount)
        assertEquals(0, statusA.failedCount)

        // Switch to teacher_B
        teacherFlow.value = "teacher_B"
        val statusB = syncManager.syncStatus.first { it.state == SyncState.FAILED }
        assertEquals(1, statusB.failedCount)
        assertEquals(0, statusB.pendingCount)

        // Logout clears sync alerts
        teacherFlow.value = null
        val statusLoggedOut = syncManager.syncStatus.first { it.state == SyncState.SYNCED }
        assertEquals(0, statusLoggedOut.failedCount)
        assertEquals(0, statusLoggedOut.pendingCount)

        // Recovering teacher_A only recovers teacher_A's interrupted SYNCING op
        assertEquals(1, db.outboxDao().recoverInterruptedOperationsForTeacher("teacher_A"))
        assertEquals("PENDING", db.outboxDao().getOperationById("op_syncing_a")?.status)
        assertEquals("FAILED", db.outboxDao().getOperationById("op_failed_b")?.status)
    }

    @Test
    fun permissionAndValidationErrorsBlockManualRetryWithSafeArabicMessage() {
        val perm = OutboxSyncErrorClassifier.classify("42501 permission denied for table students", 1)
        assertEquals(OutboxErrorKind.PERMISSION, perm.kind)
        assertTrue(perm.isManualRetryBlocked)
        assertTrue(perm.messageAr.contains("الصلاحيات"))

        val validation = OutboxSyncErrorClassifier.classify("P0001 paid_amount cannot reduce below 100.00", 1)
        assertEquals(OutboxErrorKind.VALIDATION, validation.kind)
        assertTrue(validation.isManualRetryBlocked)
        assertFalse(validation.messageAr.contains("100.00"))
        assertFalse(validation.messageAr.contains("P0001"))

        val sanitized = OutboxSyncWorker.sanitizeErrorMessage(
            IOException("""failed for {"student":"secret","phone":"01099887766","paid":300.00}""")
        )
        assertFalse(sanitized.contains("secret"))
        assertFalse(sanitized.contains("01099887766"))
        assertFalse(sanitized.contains("300.00"))
    }

    @Test
    fun recordPaymentResponseIgnoresUnknownServerColumnsAndClassifiesSerializationErrors() {
        val rawRpcJson = """
            {
              "transaction": {
                "id": "tx-1",
                "teacher_id": "teacher-1",
                "student_id": "student-1",
                "monthly_payment_id": "pay-1",
                "organization_id": "org-1",
                "year": 2026,
                "month": 12,
                "amount": 250.0,
                "payment_method": "cash",
                "note": "دفعة أولى",
                "idempotency_key": "tx-1",
                "paid_at": "2026-12-14T19:36:00Z",
                "created_at": "2026-12-14T19:36:00Z"
              },
              "payment": {
                "id": "pay-1",
                "teacher_id": "teacher-1",
                "student_id": "student-1",
                "organization_id": "org-1",
                "year": 2026,
                "month": 12,
                "amount": 500.0,
                "paid_amount": 250.0,
                "is_paid": false,
                "paid_at": null
              }
            }
        """.trimIndent()

        val result = com.example.data.repository.SupabasePaymentRemoteDataSource
            .parseRecordLessonPaymentResponse(rawRpcJson)
        assertEquals("tx-1", result.transaction.transactionId)
        assertEquals(250.0, result.transaction.amount, 0.001)
        assertEquals(250.0, result.payment.paidAmount, 0.001)
        assertEquals(500.0, result.payment.amount, 0.001)

        val classified = OutboxSyncErrorClassifier.classify(
            "Encountered an unknown key 'organization_id' at offset 42",
            retryCount = 1
        )
        assertFalse(classified.isManualRetryBlocked)
        assertTrue(classified.messageAr.contains("رد الخادم"))
        assertFalse(classified.messageAr.contains("تحقق من الاتصال"))
    }

    private fun buildFakeRemotes(
        log: MutableList<String> = mutableListOf(),
        onInsertGrade: (String) -> Unit = {}
    ): OutboxRemoteDependencies {
        return OutboxRemoteDependencies(
            gradeRemote = object : GradeRemoteDataSource {
                override suspend fun fetchTeacherProfile(teacherId: String) = null
                override suspend fun fetchGrades(teacherId: String) = emptyList<Grade>()
                override suspend fun fetchGradeById(teacherId: String, gradeId: String) = null
                override suspend fun insertGrade(teacherId: String, id: String, name: String, displayOrder: Int): Grade {
                    onInsertGrade(id)
                    log.add("GRADE:INSERT")
                    return Grade(id = id, name = name, displayOrder = displayOrder, teacherId = teacherId)
                }
                override suspend fun updateGrade(teacherId: String, id: String, name: String, displayOrder: Int) =
                    Grade(id = id, name = name, displayOrder = displayOrder, teacherId = teacherId)
                override suspend fun updateGradeName(teacherId: String, id: String, name: String) {}
                override suspend fun hasStudentsInGrade(teacherId: String, gradeId: String) = false
                override suspend fun hasGroupsInGrade(teacherId: String, gradeId: String) = false
                override suspend fun deleteGrade(teacherId: String, id: String) {}
            },
            groupRemote = object : GroupRemoteDataSource {
                override suspend fun fetchGroups(teacherId: String) = emptyList<Group>()
                override suspend fun fetchGroupById(teacherId: String, groupId: String) = null
                override suspend fun fetchGroupDays(teacherId: String) = emptyList<GroupDay>()
                override suspend fun fetchGroupDaysForGroup(teacherId: String, groupId: String) = emptyList<GroupDay>()
                override suspend fun createGroup(group: Group) = group
                override suspend fun updateGroup(group: Group) = group
                override suspend fun setGroupActive(teacherId: String, groupId: String, active: Boolean) = null
                override suspend fun hasStudentsInGroup(teacherId: String, groupId: String) = false
                override suspend fun hasAttendanceInGroup(teacherId: String, groupId: String) = false
                override suspend fun deleteGroupDays(teacherId: String, groupId: String) {}
                override suspend fun insertGroupDays(days: List<GroupDay>) {}
                override suspend fun deleteGroupRow(teacherId: String, groupId: String) {}
                override suspend fun fetchStudentById(teacherId: String, studentId: String) = null
                override suspend fun updateStudentGroup(teacherId: String, studentId: String, groupId: String?) = Student()
            },
            studentRemote = object : StudentRemoteDataSource {
                override suspend fun fetchStudents(teacherId: String) = emptyList<Student>()
                override suspend fun fetchStudentById(teacherId: String, studentId: String) = null
                override suspend fun fetchStudentByCode(teacherId: String, studentCode: String) = null
                override suspend fun insertStudent(dto: SupabaseStudentInsertDto) = Student(studentId = dto.id, teacherId = dto.teacherId)
                override suspend fun updateStudent(teacherId: String, studentId: String, request: UpdateStudentOnlineDto) = Student(studentId = studentId, teacherId = teacherId)
                override suspend fun softDeleteStudent(teacherId: String, studentId: String, deletedAtIso: String) {}
                override suspend fun restoreStudent(teacherId: String, studentId: String) {}
            },
            attendanceRemote = object : AttendanceRemoteDataSource {
                override suspend fun fetchAttendanceForStudent(teacherId: String, studentId: String) = emptyList<Attendance>()
                override suspend fun fetchAttendanceForStudentByMonth(teacherId: String, studentId: String, startDate: String, endDate: String) = emptyList<Attendance>()
                override suspend fun fetchAllAttendanceForTeacher(teacherId: String) = emptyList<Attendance>()
                override suspend fun fetchTodayCountByStatus(teacherId: String, date: String, status: AttendanceStatus) = 0
                override suspend fun fetchStudentGroupId(teacherId: String, studentId: String) = null
                override suspend fun upsertAttendance(request: UpsertAttendanceRequest): Attendance {
                    log.add("ATTENDANCE:UPSERT")
                    return Attendance(
                        attendanceId = "${request.studentId}_${request.date}",
                        studentId = request.studentId,
                        teacherId = request.teacherId,
                        groupId = request.groupId,
                        date = request.date,
                        status = AttendanceStatus.fromString(request.status),
                        note = request.note
                    )
                }
                override suspend fun upsertBatchAttendance(requests: List<UpsertAttendanceRequest>) = emptyList<Attendance>()
                override suspend fun deleteAttendanceByStudentAndDate(teacherId: String, studentId: String, date: String) {}
                override suspend fun deleteAttendanceById(teacherId: String, attendanceId: String) {}
                override suspend fun fetchAttendanceByDate(teacherId: String, studentId: String, date: String) = null
                override suspend fun fetchAttendanceForDate(teacherId: String, date: String) = emptyList<Attendance>()
            },
            recitationRemote = object : RecitationRemoteDataSource {
                override suspend fun fetchRecitationsForStudent(teacherId: String, studentId: String) = emptyList<Recitation>()
                override suspend fun fetchRecitationsForStudentByMonth(teacherId: String, studentId: String, startDate: String, endDate: String) = emptyList<Recitation>()
                override suspend fun fetchRecitationsCountThisMonth(teacherId: String, startDate: String, endDate: String) = 0
                override suspend fun fetchAllRecitationsForTeacher(teacherId: String) = emptyList<Recitation>()
                override suspend fun insertRecitation(dto: SupabaseRecitationDto) = dto.toRecitation()
                override suspend fun updateRecitation(teacherId: String, dto: SupabaseRecitationDto) = dto.toRecitation()
                override suspend fun deleteRecitation(teacherId: String, recitationId: String) {}
                override suspend fun fetchRecitationById(teacherId: String, recitationId: String) = null
            },
            examRemote = object : ExamRemoteDataSource {
                override suspend fun fetchExamsForStudent(teacherId: String, studentId: String) = emptyList<Exam>()
                override suspend fun fetchExamsForStudentByMonth(teacherId: String, studentId: String, startDate: String, endDate: String) = emptyList<Exam>()
                override suspend fun fetchExamsCountThisMonth(teacherId: String, startDate: String, endDate: String) = 0
                override suspend fun fetchAllExamsForTeacher(teacherId: String) = emptyList<Exam>()
                override suspend fun insertExam(dto: SupabaseExamDto) = dto.toExam()
                override suspend fun updateExam(teacherId: String, dto: SupabaseExamDto) = dto.toExam()
                override suspend fun deleteExam(teacherId: String, examId: String) {}
                override suspend fun fetchExamById(teacherId: String, examId: String) = null
            },
            homeworkRemote = object : HomeworkRemoteDataSource {
                override suspend fun fetchHomeworkForStudent(teacherId: String, studentId: String) = emptyList<Homework>()
                override suspend fun fetchHomeworkForStudentByMonth(teacherId: String, studentId: String, startDate: String, endDate: String) = emptyList<Homework>()
                override suspend fun fetchHomeworkForTeacher(teacherId: String) = emptyList<Homework>()
                override suspend fun insertHomework(dto: SupabaseHomeworkDto) = dto.toHomework()
                override suspend fun updateHomework(teacherId: String, dto: SupabaseHomeworkDto) = dto.toHomework()
                override suspend fun deleteHomework(teacherId: String, homeworkId: String) {}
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
                override suspend fun upsertPayment(request: UpsertLessonPaymentRequest): LessonPayment {
                    log.add("PAYMENT:UPSERT")
                    return LessonPayment(
                        paymentId = "${request.studentId}_${request.year}_${request.month}",
                        studentId = request.studentId,
                        teacherId = request.teacherId,
                        year = request.year,
                        month = request.month,
                        amount = request.amount,
                        isPaid = request.isPaid,
                        paidAt = request.paidAt
                    )
                }
            }
        )
    }
}
