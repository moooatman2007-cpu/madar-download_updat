package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.ApplyGradeFeeResult
import com.example.core.model.CreateTeacherLearningMaterialRequest
import com.example.core.model.HomeworkSubmissionReviewRequest
import com.example.core.model.ApplyGradeMonthlyFeeToPeriodRpcRequest
import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.Exam
import com.example.core.model.Grade
import com.example.core.model.GradeMonthlyFee
import com.example.core.model.GradeMonthlyFeeSyncStatus
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.Homework
import com.example.core.model.HomeworkSubmission
import com.example.core.model.HomeworkStatus
import com.example.core.model.InsertStudentRequest
import com.example.core.model.LessonPayment
import com.example.core.model.SupabaseMonthlyReportDto
import com.example.core.model.Recitation
import com.example.core.model.RestoreStudentRequest
import com.example.core.model.SetGradeMonthlyFeeRpcRequest
import com.example.core.model.SoftDeleteStudentRequest
import com.example.core.model.Student
import com.example.core.model.Teacher
import com.example.core.model.SupabaseExamDto
import com.example.core.model.SupabaseGroupDayDto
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
import com.example.data.local.entity.OutboxEntity
import com.example.data.repository.AttendanceRemoteDataSource
import com.example.data.repository.ExamRemoteDataSource
import com.example.data.repository.GradeRemoteDataSource
import com.example.data.repository.GroupRemoteDataSource
import com.example.data.repository.HomeworkRemoteDataSource
import com.example.data.repository.MonthlyReportRemoteDataSource
import com.example.data.repository.PaymentRemoteDataSource
import com.example.data.repository.RecitationRemoteDataSource
import com.example.data.repository.StudentRemoteDataSource
import com.example.data.repository.TeacherProfileOutboxRemoteDataSource
import com.example.data.sync.OutboxRemoteDependencies
import com.example.data.sync.OutboxSyncWorker
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OutboxSyncWorkerTest {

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
    fun outboxClaimIsAtomicAndInterruptedClaimCanBeRecovered() = runBlocking {
        val op = outbox("claim-test", "INSERT", "GRADE", "grade-1", 100L)
        db.outboxDao().insertOperations(listOf(op))

        assertEquals(1, db.outboxDao().claimOperation(op.id, "teacher_A"))
        assertEquals("SYNCING", db.outboxDao().getOperationById(op.id)?.status)
        assertEquals(1, db.outboxDao().observePendingCount("teacher_A").first())
        // A second worker cannot claim the same row while it is in progress.
        assertEquals(0, db.outboxDao().claimOperation(op.id, "teacher_A"))

        assertEquals(1, db.outboxDao().recoverInterruptedOperationsForTeacher("teacher_A"))
        assertEquals("PENDING", db.outboxDao().getOperationById(op.id)?.status)

        // Recovery requeues the active teacher's interrupted work but never crosses tenants.
        val interruptedA = op.copy(id = "interrupted-a", status = "SYNCING")
        val interruptedB = op.copy(id = "interrupted-b", teacherId = "teacher_B", status = "SYNCING")
        db.outboxDao().insertOperations(listOf(interruptedA, interruptedB))
        // App startup must discover even a SYNCING-only teacher so recovery can run.
        assertTrue(db.outboxDao().getTeachersWithUnsyncedOperations().contains("teacher_B"))
        assertTrue(
            db.outboxDao().getUnsyncedOperationsForTeacher("teacher_B")
                .any { it.id == "interrupted-b" && it.status == "SYNCING" }
        )
        assertEquals(1, db.outboxDao().recoverInterruptedOperationsForTeacher("teacher_A"))
        assertEquals("PENDING", db.outboxDao().getOperationById("interrupted-a")?.status)
        assertEquals("SYNCING", db.outboxDao().getOperationById("interrupted-b")?.status)
    }

    @Test
    fun dependencyPriorityOrdersParentsBeforeChildrenAndWritesBeforeDeletes() {
        val ops = listOf(
            outbox("d_grade", "DELETE", "GRADE", "g1", 1),
            outbox("d_fee", "DELETE", "GRADE_MONTHLY_FEE", "g1", 2),
            outbox("d_group", "DELETE", "GROUP", "grp1", 3),
            outbox("d_student", "DELETE", "STUDENT", "s1", 4),
            outbox("d_pay", "DELETE", "PAYMENT", "p1", 5),
            outbox("w_pay", "UPSERT", "PAYMENT", "p2", 6),
            outbox("w_hw", "INSERT", "HOMEWORK", "h1", 7),
            outbox("w_exam", "INSERT", "EXAM", "e1", 8),
            outbox("w_rec", "INSERT", "RECITATION", "r1", 9),
            outbox("w_att", "UPSERT", "ATTENDANCE", "a1", 10),
            outbox("w_student", "INSERT", "STUDENT", "s2", 11),
            outbox("w_days", "REPLACE", "GROUP_DAYS", "grp2", 12),
            outbox("w_group", "INSERT", "GROUP", "grp2", 13),
            outbox("w_fee", "SET_FEE", "GRADE_MONTHLY_FEE", "g2", 14),
            outbox("w_grade", "INSERT", "GRADE", "g2", 15)
        )

        val sortedIds = ops.sortedWith(
            compareBy<OutboxEntity> { OutboxSyncWorker.dependencyPriority(it) }.thenBy { it.createdAt }
        ).map { it.id }

        assertEquals(
            listOf(
                "w_grade", "w_fee", "w_group", "w_days", "w_student",
                "w_att", "w_rec", "w_exam", "w_hw", "w_pay",
                "d_pay", "d_student", "d_group", "d_fee", "d_grade"
            ),
            sortedIds
        )
    }

    @Test
    fun syncPendingGradeMonthlyFeeCallsRpcUpdatesRoomAndEnsuresDuesOnlyWhenDepsClear() = runBlocking {
        val log = mutableListOf<String>()
        var ensuredCount = 0
        val baseRemotes = buildFakeRemotes(log = log)
        val remotes = baseRemotes.copy(
            paymentRemote = object : PaymentRemoteDataSource {
                override suspend fun fetchMonthlyPayments(teacherId: String, year: Int, month: Int) = emptyList<LessonPayment>()
                override suspend fun fetchPaymentsForStudent(teacherId: String, studentId: String) = emptyList<LessonPayment>()
                override suspend fun fetchPaymentForStudent(teacherId: String, studentId: String, year: Int, month: Int) = null
                override suspend fun upsertPayment(request: UpsertLessonPaymentRequest) =
                    baseRemotes.paymentRemote.upsertPayment(request)

                override suspend fun setGradeMonthlyFee(
                    teacherId: String,
                    gradeId: String,
                    monthlyFee: Double
                ): GradeMonthlyFee {
                    log.add("GRADE_MONTHLY_FEE:SET_FEE:$gradeId:$monthlyFee")
                    return GradeMonthlyFee(
                        teacherId = teacherId,
                        gradeId = gradeId,
                        monthlyFee = monthlyFee,
                        syncStatus = GradeMonthlyFeeSyncStatus.SYNCED
                    )
                }

                override suspend fun ensureTeacherMonthlyPaymentDues(
                    teacherId: String,
                    year: Int,
                    month: Int
                ): Int {
                    ensuredCount++
                    log.add("ENSURE_DUES:$teacherId:$year:$month")
                    return 3
                }
            }
        )

        db.gradeMonthlyFeeDao().upsertFee(
            com.example.data.local.entity.GradeMonthlyFeeEntity(
                teacherId = "teacher_A",
                gradeId = "grade_1",
                monthlyFee = 180.0,
                syncStatus = "PENDING",
                lastError = null,
                createdAt = 100L,
                updatedAt = 100L
            )
        )
        db.outboxDao().insertOperations(
            listOf(
                OutboxEntity(
                    id = "op_fee_1",
                    operationType = "SET_FEE",
                    entityType = "GRADE_MONTHLY_FEE",
                    entityId = "grade_1",
                    payload = json.encodeToString(SetGradeMonthlyFeeRpcRequest("teacher_A", "grade_1", 180.0)),
                    createdAt = 100L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                ),
                OutboxEntity(
                    id = "op_grade_1",
                    operationType = "INSERT",
                    entityType = "GRADE",
                    entityId = "grade_1",
                    payload = json.encodeToString(Grade(id = "grade_1", name = "الأول الإعدادي", displayOrder = 1, teacherId = "teacher_A")),
                    createdAt = 200L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                )
            )
        )

        val report = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { true }
        )

        assertEquals(2, report.syncedCount)
        assertEquals(0, report.retryableFailureCount)
        assertEquals(0, report.permanentFailureCount)
        assertEquals("GRADE:INSERT", log[0])
        assertEquals("GRADE_MONTHLY_FEE:SET_FEE:grade_1:180.0", log[1])
        assertEquals(1, ensuredCount)
        val localFee = db.gradeMonthlyFeeDao().getFeeSync("teacher_A", "grade_1")
        assertEquals("SYNCED", localFee?.syncStatus)
        assertEquals(180.0, localFee?.monthlyFee ?: 0.0, 0.001)
    }

    @Test
    fun failedGradeMonthlyFeeMarksRoomFailedAndSkipsEnsureDues() = runBlocking {
        var ensuredCount = 0
        val baseRemotes = buildFakeRemotes()
        val remotes = baseRemotes.copy(
            paymentRemote = object : PaymentRemoteDataSource {
                override suspend fun fetchMonthlyPayments(teacherId: String, year: Int, month: Int) = emptyList<LessonPayment>()
                override suspend fun fetchPaymentsForStudent(teacherId: String, studentId: String) = emptyList<LessonPayment>()
                override suspend fun fetchPaymentForStudent(teacherId: String, studentId: String, year: Int, month: Int) = null
                override suspend fun upsertPayment(request: UpsertLessonPaymentRequest) =
                    baseRemotes.paymentRemote.upsertPayment(request)

                override suspend fun setGradeMonthlyFee(
                    teacherId: String,
                    gradeId: String,
                    monthlyFee: Double
                ): GradeMonthlyFee? {
                    throw SecurityException("unauthorized teacher grade")
                }

                override suspend fun ensureTeacherMonthlyPaymentDues(teacherId: String, year: Int, month: Int): Int {
                    ensuredCount++
                    return 0
                }
            }
        )

        db.gradeMonthlyFeeDao().upsertFee(
            com.example.data.local.entity.GradeMonthlyFeeEntity(
                teacherId = "teacher_A",
                gradeId = "grade_sec",
                monthlyFee = 200.0,
                syncStatus = "PENDING",
                lastError = null,
                createdAt = 100L,
                updatedAt = 100L
            )
        )
        db.outboxDao().insertOperation(
            OutboxEntity(
                id = "op_fee_sec",
                operationType = "SET_FEE",
                entityType = "GRADE_MONTHLY_FEE",
                entityId = "grade_sec",
                payload = json.encodeToString(SetGradeMonthlyFeeRpcRequest("teacher_A", "grade_sec", 200.0)),
                createdAt = 100L,
                status = "PENDING",
                teacherId = "teacher_A"
            )
        )

        val report = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { true }
        )

        assertEquals(0, report.syncedCount)
        assertEquals(1, report.permanentFailureCount)
        assertEquals(0, ensuredCount)
        val feeEntity = db.gradeMonthlyFeeDao().getFeeSync("teacher_A", "grade_sec")
        assertEquals("FAILED", feeEntity?.syncStatus)
        assertTrue(feeEntity?.lastError?.contains("unauthorized") == true)
    }

    @Test
    fun restoreStudentOutboxOperationIsDeliveredToRemote() = runBlocking {
        val log = mutableListOf<String>()
        val remotes = buildFakeRemotes(log = log)
        val operation = OutboxEntity(
            id = "STUDENT_ARCHIVE_STATE_teacher_A_s-restore",
            operationType = "RESTORE",
            entityType = "STUDENT",
            entityId = "s-restore",
            payload = json.encodeToString(RestoreStudentRequest()),
            createdAt = 10L,
            status = "PENDING",
            teacherId = "teacher_A"
        )
        db.outboxDao().insertOperation(operation)

        val report = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { true }
        )

        assertEquals(1, report.syncedCount)
        assertEquals(0, report.retryableFailureCount)
        assertEquals(listOf("STUDENT:RESTORE"), log)
        assertEquals("SYNCED", db.outboxDao().getOperationById(operation.id)?.status)
    }

    @Test
    fun studentArchiveAndRestoreAreSyncedInCreatedAtOrder() = runBlocking {
        val log = mutableListOf<String>()
        val remotes = buildFakeRemotes(log = log)
        db.outboxDao().insertOperations(
            listOf(
                OutboxEntity(
                    id = "student-delete-before-restore",
                    operationType = "DELETE",
                    entityType = "STUDENT",
                    entityId = "student-order",
                    payload = json.encodeToString(SoftDeleteStudentRequest("2026-12-10T07:00:00Z")),
                    createdAt = 100L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                ),
                OutboxEntity(
                    id = "student-restore-after-delete",
                    operationType = "RESTORE",
                    entityType = "STUDENT",
                    entityId = "student-order",
                    payload = json.encodeToString(RestoreStudentRequest()),
                    createdAt = 200L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                )
            )
        )

        val report = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { true }
        )

        assertEquals(2, report.syncedCount)
        assertEquals(0, report.retryableFailureCount)
        assertEquals(listOf("STUDENT:DELETE", "STUDENT:RESTORE"), log)
        assertEquals("SYNCED", db.outboxDao().getOperationById("student-delete-before-restore")?.status)
        assertEquals("SYNCED", db.outboxDao().getOperationById("student-restore-after-delete")?.status)
    }

    @Test
    fun syncPendingOperationsDispatchesInFkDependencyOrderAndUpdatesLocalRoom() = runBlocking {
        val log = mutableListOf<String>()
        val remotes = buildFakeRemotes(log = log)

        db.outboxDao().insertOperations(
            listOf(
                OutboxEntity(
                    id = "op_pay",
                    operationType = "UPSERT",
                    entityType = "PAYMENT",
                    entityId = "s1_2026_9",
                    payload = json.encodeToString(
                        UpsertLessonPaymentRequest("teacher_A", "s1", 2026, 9, 200.0, true, "2026-09-18T10:00:00Z")
                    ),
                    createdAt = 100L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                ),
                OutboxEntity(
                    id = "op_att",
                    operationType = "UPSERT",
                    entityType = "ATTENDANCE",
                    entityId = "s1_2026-09-18",
                    payload = json.encodeToString(
                        UpsertAttendanceRequest("teacher_A", "s1", "grp_1", "2026-09-18", "PRESENT", null)
                    ),
                    createdAt = 200L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                ),
                OutboxEntity(
                    id = "op_student",
                    operationType = "INSERT",
                    entityType = "STUDENT",
                    entityId = "s1",
                    payload = json.encodeToString(
                        InsertStudentRequest("s1", "teacher_A", "grade_1", "أحمد محمد", "01012345678", true, null)
                    ),
                    createdAt = 300L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                ),
                OutboxEntity(
                    id = "op_group",
                    operationType = "INSERT",
                    entityType = "GROUP",
                    entityId = "grp_1",
                    payload = json.encodeToString(
                        SupabaseGroupDto("grp_1", "teacher_A", "grade_1", "مجموعة السبت", true, "14:00", "15:30")
                    ),
                    createdAt = 400L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                ),
                OutboxEntity(
                    id = "op_grade",
                    operationType = "INSERT",
                    entityType = "GRADE",
                    entityId = "grade_1",
                    payload = json.encodeToString(
                        Grade(id = "grade_1", name = "الأول الثانوي", displayOrder = 1, teacherId = "teacher_A")
                    ),
                    createdAt = 500L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                )
            )
        )

        val report = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { true }
        )

        assertEquals(5, report.syncedCount)
        assertEquals(0, report.retryableFailureCount)
        assertEquals(0, report.permanentFailureCount)
        assertEquals(
            listOf("GRADE:INSERT", "GROUP:INSERT", "STUDENT:INSERT", "ATTENDANCE:UPSERT", "PAYMENT:UPSERT"),
            log
        )
        assertTrue(db.outboxDao().getUnsyncedOperationsForTeacher("teacher_A").isEmpty())
        val syncedStudent = db.studentDao().getStudentByIdSync("teacher_A", "s1")
        assertNotNull(syncedStudent)
        assertEquals("ST-00001", syncedStudent?.studentCode)
    }

    @Test
    fun syncPendingOperationsTracksTransientRetriesAndPermanentSecurityFailures() = runBlocking {
        var shouldThrowTransient = true
        val remotes = buildFakeRemotes(
            onInsertGrade = { id ->
                if (id == "grade_transient" && shouldThrowTransient) {
                    throw IOException("timeout")
                }
                if (id == "grade_forbidden") {
                    throw SecurityException("RLS denied")
                }
            }
        )

        db.outboxDao().insertOperations(
            listOf(
                OutboxEntity(
                    id = "op_transient",
                    operationType = "INSERT",
                    entityType = "GRADE",
                    entityId = "grade_transient",
                    payload = json.encodeToString(Grade(id = "grade_transient", name = "G1", displayOrder = 1, teacherId = "teacher_A")),
                    createdAt = 100L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                ),
                OutboxEntity(
                    id = "op_security",
                    operationType = "INSERT",
                    entityType = "GRADE",
                    entityId = "grade_forbidden",
                    payload = json.encodeToString(Grade(id = "grade_forbidden", name = "G2", displayOrder = 2, teacherId = "teacher_A")),
                    createdAt = 200L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                )
            )
        )

        val firstPass = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { true }
        )

        assertEquals(0, firstPass.syncedCount)
        assertEquals(1, firstPass.retryableFailureCount)
        assertEquals(1, firstPass.permanentFailureCount)

        val transientOp = db.outboxDao().getOperationById("op_transient")!!
        assertEquals("PENDING", transientOp.status)
        assertEquals(1, transientOp.retryCount)
        assertTrue(transientOp.lastError?.contains("timeout") == true)

        val securityOp = db.outboxDao().getOperationById("op_security")!!
        assertEquals("FAILED", securityOp.status)
        assertEquals(1, securityOp.retryCount)

        shouldThrowTransient = false
        val secondPass = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { true }
        )

        assertEquals(1, secondPass.syncedCount)
        assertEquals(0, secondPass.retryableFailureCount)
        assertEquals(1, secondPass.permanentFailureCount) // securityOp remains FAILED & retried < MAX_RETRIES
        assertEquals("SYNCED", db.outboxDao().getOperationById("op_transient")?.status)
    }

    @Test
    fun syncPendingOperationsStrictlyIsolatesTeachers() = runBlocking {
        val log = mutableListOf<String>()
        val remotes = buildFakeRemotes(log = log)

        db.outboxDao().insertOperations(
            listOf(
                OutboxEntity(
                    id = "op_teacher_a",
                    operationType = "INSERT",
                    entityType = "GRADE",
                    entityId = "grade_a",
                    payload = json.encodeToString(Grade(id = "grade_a", name = "Grade A", displayOrder = 1, teacherId = "teacher_A")),
                    createdAt = 100L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                ),
                OutboxEntity(
                    id = "op_teacher_b",
                    operationType = "INSERT",
                    entityType = "GRADE",
                    entityId = "grade_b",
                    payload = json.encodeToString(Grade(id = "grade_b", name = "Grade B", displayOrder = 1, teacherId = "teacher_B")),
                    createdAt = 50L,
                    status = "PENDING",
                    teacherId = "teacher_B"
                )
            )
        )

        val report = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { it == "teacher_A" }
        )

        assertEquals(1, report.syncedCount)
        assertEquals("SYNCED", db.outboxDao().getOperationById("op_teacher_a")?.status)
        assertEquals("PENDING", db.outboxDao().getOperationById("op_teacher_b")?.status)
        assertEquals(1, log.size)
    }

    @Test
    fun gradeFeeApplyDefersWithoutBurningRetriesWhenParentFailsThenSyncsOnceDepsClearAndMarksPermanentErrorsFailed() = runBlocking {
        val log = mutableListOf<String>()
        var failGradeTemporarily = true
        var permanentRejectApply = false
        val baseRemotes = buildFakeRemotes(
            log = log,
            onInsertGrade = { id ->
                if (id == "grade_dep" && failGradeTemporarily) {
                    throw IOException("temporary timeout")
                }
            }
        )
        val remotes = baseRemotes.copy(
            paymentRemote = object : PaymentRemoteDataSource {
                override suspend fun fetchMonthlyPayments(teacherId: String, year: Int, month: Int): List<LessonPayment> {
                    log.add("FETCH_MONTHLY:$year:$month")
                    return listOf(
                        LessonPayment(
                            paymentId = "p_synced",
                            studentId = "st_dep",
                            teacherId = teacherId,
                            year = year,
                            month = month,
                            amount = 200.0,
                            paidAmount = 0.0,
                            isPaid = false
                        )
                    )
                }

                override suspend fun fetchPaymentsForStudent(teacherId: String, studentId: String) = emptyList<LessonPayment>()
                override suspend fun fetchPaymentForStudent(teacherId: String, studentId: String, year: Int, month: Int) = null
                override suspend fun upsertPayment(request: UpsertLessonPaymentRequest) = baseRemotes.paymentRemote.upsertPayment(request)

                override suspend fun applyGradeMonthlyFeeToPeriod(
                    teacherId: String,
                    gradeId: String,
                    year: Int,
                    month: Int,
                    monthlyFee: Double
                ): ApplyGradeFeeResult {
                    if (permanentRejectApply) {
                        throw IllegalArgumentException("paid_amount أكبر من الاشتراك الجديد")
                    }
                    log.add("APPLY_GRADE_FEE:$gradeId:$year:$month:$monthlyFee")
                    return ApplyGradeFeeResult(year, month, 1, 0, 0, true)
                }
            }
        )

        db.outboxDao().insertOperations(
            listOf(
                OutboxEntity(
                    id = "op_grade_dep",
                    operationType = "INSERT",
                    entityType = "GRADE",
                    entityId = "grade_dep",
                    payload = json.encodeToString(Grade(id = "grade_dep", name = "الأول الإعدادي", displayOrder = 1, teacherId = "teacher_A")),
                    createdAt = 100L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                ),
                OutboxEntity(
                    id = "op_apply_dep",
                    operationType = "APPLY_TO_PERIOD",
                    entityType = "GRADE_FEE_APPLY",
                    entityId = "grade_dep_2026_11",
                    payload = json.encodeToString(ApplyGradeMonthlyFeeToPeriodRpcRequest("teacher_A", "grade_dep", 2026, 11, 200.0)),
                    createdAt = 200L,
                    status = "PENDING",
                    teacherId = "teacher_A"
                )
            )
        )

        // Pass 1: parent GRADE fails transiently -> GRADE_FEE_APPLY MUST be deferred without burning retryCount!
        val pass1 = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { true }
        )
        assertEquals(0, pass1.syncedCount)
        assertEquals(1, pass1.retryableFailureCount)
        assertTrue(log.none { it.startsWith("APPLY_GRADE_FEE") })
        val deferredApply = db.outboxDao().getOperationById("op_apply_dep")!!
        assertEquals("PENDING", deferredApply.status)
        assertEquals(0, deferredApply.retryCount)

        // Pass 2: parent GRADE succeeds -> GRADE_FEE_APPLY invokes RPC once and refreshes Room
        failGradeTemporarily = false
        val pass2 = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { true }
        )
        assertEquals(2, pass2.syncedCount)
        assertEquals(listOf("GRADE:INSERT", "APPLY_GRADE_FEE:grade_dep:2026:11:200.0", "FETCH_MONTHLY:2026:11"), log)
        assertEquals("SYNCED", db.outboxDao().getOperationById("op_apply_dep")?.status)
        assertEquals(200.0, db.paymentDao().getPaymentSync("teacher_A", "st_dep", 2026, 11)?.amount ?: 0.0, 0.001)

        // Pass 3: permanent validation rejection marks GRADE_FEE_APPLY as FAILED cleanly
        permanentRejectApply = true
        db.outboxDao().insertOperation(
            OutboxEntity(
                id = "op_apply_fail",
                operationType = "APPLY_TO_PERIOD",
                entityType = "GRADE_FEE_APPLY",
                entityId = "grade_dep_2026_12",
                payload = json.encodeToString(ApplyGradeMonthlyFeeToPeriodRpcRequest("teacher_A", "grade_dep", 2026, 12, 50.0)),
                createdAt = 300L,
                status = "PENDING",
                teacherId = "teacher_A"
            )
        )
        val pass3 = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { true }
        )
        assertEquals(1, pass3.permanentFailureCount)
        assertEquals("FAILED", db.outboxDao().getOperationById("op_apply_fail")?.status)
    }

    @Test
    fun monthlyReportOutboxRetriesUseExistingServerRowInsteadOfDuplicating() = runBlocking {
        var serverRow: SupabaseMonthlyReportDto? = null
        var insertCalls = 0
        var updateCalls = 0
        val monthlyRemote = object : MonthlyReportRemoteDataSource {
            override suspend fun fetchMonthlyReport(
                teacherId: String,
                studentId: String,
                year: Int,
                month: Int
            ): SupabaseMonthlyReportDto? = serverRow

            override suspend fun updateMonthlyReport(
                teacherId: String,
                reportId: String,
                dto: SupabaseMonthlyReportDto
            ): com.example.core.model.MonthlyReport {
                updateCalls++
                val updated = dto.copy(id = reportId, teacherId = teacherId)
                serverRow = updated
                return updated.toMonthlyReport()
            }

            override suspend fun insertMonthlyReport(dto: SupabaseMonthlyReportDto): com.example.core.model.MonthlyReport {
                insertCalls++
                val inserted = dto.copy(id = dto.id ?: "server-generated-report-id", teacherId = "teacher_A")
                serverRow = inserted
                return inserted.toMonthlyReport()
            }

            override suspend fun fetchStudentMonthlyPerformance(
                studentId: String,
                year: Int,
                month: Int
            ) = null

            override suspend fun fetchGradeMonthlyPerformanceList(
                gradeId: String?,
                year: Int,
                month: Int
            ) = emptyList<com.example.core.model.StudentMonthlyPerformance>()
        }

        val dto = SupabaseMonthlyReportDto(
            id = "stable-report-id",
            teacherId = "teacher_A",
            studentId = "student_A",
            year = 2026,
            month = 12,
            teacherNote = "ملاحظة محفوظة أوفلاين"
        )
        val remotes = buildFakeRemotes().copy(monthlyReportRemote = monthlyRemote)

        db.outboxDao().insertOperation(
            outbox(
                id = "monthly-report-first-attempt",
                op = "UPSERT",
                entity = "MONTHLY_REPORT",
                entityId = "student_A::2026::12",
                createdAt = 100L
            ).copy(payload = json.encodeToString(dto))
        )

        val first = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { true }
        )
        assertEquals(1, first.syncedCount)
        assertEquals(1, insertCalls)
        assertEquals(0, updateCalls)

        // A second delivery for the same month must update the found row, not insert a duplicate.
        db.outboxDao().insertOperation(
            outbox(
                id = "monthly-report-retry-after-lost-ack",
                op = "UPSERT",
                entity = "MONTHLY_REPORT",
                entityId = "student_A::2026::12",
                createdAt = 200L
            ).copy(payload = json.encodeToString(dto.copy(teacherNote = "ملاحظة أحدث")))
        )
        val second = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { true }
        )

        assertEquals(1, second.syncedCount)
        assertEquals(1, insertCalls)
        assertEquals(1, updateCalls)
        val local = db.monthlyReportDao().getReport("teacher_A", "student_A", 2026, 12)
        assertNotNull(local)
        assertEquals("ملاحظة أحدث", local?.teacherNote)
        assertTrue(db.outboxDao().getUnsyncedOperationsForTeacher("teacher_A").isEmpty())
    }

    private fun outbox(id: String, op: String, entity: String, entityId: String, createdAt: Long) =
        OutboxEntity(id = id, operationType = op, entityType = entity, entityId = entityId, payload = "{}", createdAt = createdAt, status = "PENDING", teacherId = "teacher_A")

    @Test
    fun syncsOfflineProfileHomeworkReviewAndLearningMaterialOperations() = runBlocking {
        val events = mutableListOf<String>()
        val base = buildFakeRemotes()
        val homeworkRemote = object : HomeworkRemoteDataSource by base.homeworkRemote {
            override suspend fun reviewHomeworkSubmission(
                submissionId: String,
                score: Double?,
                maxScore: Double?,
                feedback: String?,
                returnToStudent: Boolean,
            ) {
                events.add("review:$submissionId:$score:$returnToStudent")
            }

            override suspend fun createLearningMaterial(request: CreateTeacherLearningMaterialRequest): String {
                events.add("material:${request.clientRequestId}")
                return "material-saved"
            }
        }
        val teacher = Teacher(
            id = "teacher_A",
            email = "offline@madar.test",
            fullName = "مدرس دون إنترنت",
            accountStatus = "active",
        )
        val review = HomeworkSubmissionReviewRequest(
            submissionId = "submission_1",
            score = 8.0,
            maxScore = 10.0,
            feedback = "أحسنت",
            returnToStudent = false,
        )
        val material = CreateTeacherLearningMaterialRequest(
            clientRequestId = "request-material-1",
            studentId = "student_1",
            title = "مراجعة",
            content = "محتوى المادة",
            resourceUrl = null,
            shareWithGroup = true,
        )
        db.outboxDao().insertOperations(
            listOf(
                outbox("profile-offline", "UPSERT", "TEACHER_PROFILE", "teacher_A", 100L)
                    .copy(payload = json.encodeToString(teacher)),
                outbox("review-offline", "REVIEW", "HOMEWORK_SUBMISSION", "submission_1", 200L)
                    .copy(payload = json.encodeToString(review)),
                outbox("material-offline", "CREATE", "LEARNING_MATERIAL", material.clientRequestId, 300L)
                    .copy(payload = json.encodeToString(material)),
            )
        )
        val remotes = base.copy(
            homeworkRemote = homeworkRemote,
            teacherProfileRemote = object : TeacherProfileOutboxRemoteDataSource {
                override suspend fun upsertProfile(teacher: Teacher) {
                    events.add("profile:${teacher.id}:${teacher.fullName}")
                }
            },
        )

        val report = OutboxSyncWorker.syncPendingOperations(
            teacherId = "teacher_A",
            db = db,
            remotes = remotes,
            sessionChecker = { true },
        )

        assertEquals(3, report.syncedCount)
        assertEquals(0, report.retryableFailureCount)
        assertEquals(0, report.permanentFailureCount)
        assertTrue(events.contains("profile:teacher_A:مدرس دون إنترنت"))
        assertTrue(events.contains("review:submission_1:8.0:false"))
        assertTrue(events.contains("material:request-material-1"))
        assertTrue(db.outboxDao().getUnsyncedOperationsForTeacher("teacher_A").isEmpty())
        assertTrue(listOf("profile-offline", "review-offline", "material-offline").all { id ->
            db.outboxDao().getOperationById(id)?.status == "SYNCED"
        })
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
                    Grade(id = id, name = name, displayOrder = displayOrder, teacherId = teacherId).also { log.add("GRADE:UPDATE") }
                override suspend fun updateGradeName(teacherId: String, id: String, name: String) {}
                override suspend fun hasStudentsInGrade(teacherId: String, gradeId: String) = false
                override suspend fun hasGroupsInGrade(teacherId: String, gradeId: String) = false
                override suspend fun deleteGrade(teacherId: String, id: String) { log.add("GRADE:DELETE") }
            },
            groupRemote = object : GroupRemoteDataSource {
                override suspend fun fetchGroups(teacherId: String) = emptyList<Group>()
                override suspend fun fetchGroupById(teacherId: String, groupId: String) = null
                override suspend fun fetchGroupDays(teacherId: String) = emptyList<GroupDay>()
                override suspend fun fetchGroupDaysForGroup(teacherId: String, groupId: String) = emptyList<GroupDay>()
                override suspend fun createGroup(group: Group) = group.also { log.add("GROUP:INSERT") }
                override suspend fun updateGroup(group: Group) = group.also { log.add("GROUP:UPDATE") }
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
                override suspend fun insertStudent(dto: SupabaseStudentInsertDto): Student {
                    log.add("STUDENT:INSERT")
                    return Student(
                        studentId = dto.id,
                        studentCode = "ST-00001",
                        fullName = dto.fullName,
                        gradeId = dto.gradeId,
                        parentPhone = dto.parentPhone,
                        hasWhatsApp = dto.hasWhatsApp,
                        alternativePhone = dto.alternativePhone,
                        teacherId = dto.teacherId,
                        groupId = dto.groupId
                    )
                }
                override suspend fun updateStudent(teacherId: String, studentId: String, request: UpdateStudentOnlineDto) =
                    Student(studentId = studentId, teacherId = teacherId, fullName = request.fullName, gradeId = request.gradeId, parentPhone = request.parentPhone)
                override suspend fun softDeleteStudent(teacherId: String, studentId: String, deletedAtIso: String) {
                    log.add("STUDENT:DELETE")
                }
                override suspend fun restoreStudent(teacherId: String, studentId: String) {
                    log.add("STUDENT:RESTORE")
                }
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
