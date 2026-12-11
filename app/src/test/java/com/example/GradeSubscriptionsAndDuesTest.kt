package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.EducationalStages
import com.example.core.model.Grade
import com.example.core.model.GradeMonthlyFee
import com.example.core.model.GradeMonthlyFeeSyncStatus
import com.example.core.model.Group
import com.example.core.model.LessonPayment
import com.example.core.model.PaymentRecordResult
import com.example.core.model.PaymentTransaction
import com.example.core.model.RecordLessonPaymentRequest
import com.example.core.model.ApplyGradeFeeResult
import com.example.core.model.Student
import com.example.core.model.Teacher
import com.example.core.model.UpsertLessonPaymentRequest
import com.example.data.auth.AccountSessionManager
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.repository.AttendanceRemoteDataSource
import com.example.data.repository.ExamRemoteDataSource
import com.example.data.repository.GradeRemoteDataSource
import com.example.data.repository.GroupRemoteDataSource
import com.example.data.repository.HomeworkRemoteDataSource
import com.example.data.repository.MockGradeRepository
import com.example.data.repository.MockGroupRepository
import com.example.data.repository.MockPaymentRepository
import com.example.data.repository.MockSettingsRepository
import com.example.data.repository.MockStudentRepository
import com.example.data.repository.MockTeacherRepository
import com.example.data.repository.PaymentRemoteDataSource
import com.example.data.repository.RecitationRemoteDataSource
import com.example.data.repository.StudentRemoteDataSource
import com.example.data.repository.SupabasePaymentRepository
import com.example.data.sync.OutboxRemoteDependencies
import com.example.data.sync.OutboxSyncWorker
import com.example.ui.components.deriveTeacherStages
import com.example.ui.components.filterGradesByStage
import com.example.ui.components.filterGroupsByStageAndGrade
import com.example.ui.payments.PaymentManagementViewModel
import com.example.ui.payments.StudentPaymentStatus
import com.example.ui.payments.classifyStudentPayment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.YearMonth
import javax.crypto.spec.SecretKeySpec

/**
 * Tests mandatory scenarios 1-15 & 17 for Grade Monthly Subscriptions,
 * automated dues generation, ledger integrity, multi-teacher isolation,
 * offline-first Room + Outbox sync, and cascading Stage/Grade/Group filtering.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GradeSubscriptionsAndDuesTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        AccountSessionManager.setActiveTeacherId(null)
        DatabaseProvider.resetForTesting()
        Dispatchers.resetMain()
    }

    private fun setupGradesRepo(grades: List<Grade> = listOf(
        Grade("g_prep1", "الأول الإعدادي", 1, teacherId = "t_1"),
        Grade("g_prep2", "الثاني الإعدادي", 2, teacherId = "t_1"),
        Grade("g_sec1", "الأول الثانوي", 3, teacherId = "t_1")
    )): MockGradeRepository {
        return MockGradeRepository(EducationalStages.PREPARATORY).apply {
            runBlocking {
                getGrades().first().forEach { deleteGrade(it.id) }
                grades.forEach { addGrade(it) }
            }
        }
    }

    @Test
    fun `scenarios 1 to 7 - grade fees auto-generate dues for active grouped or ungrouped students without fallback or historical overwrite`() = runTest {
        val gradeRepo = setupGradesRepo()
        val students = listOf(
            Student("s_prep1_grp", "ST-1", "أحمد محمود", "g_prep1", teacherId = "t_1", groupId = "grp_p1"),
            Student("s_prep1_nogrp", "ST-2", "كريم عادل", "g_prep1", teacherId = "t_1", groupId = null),
            Student("s_prep2_unconf", "ST-3", "سارة سامي", "g_prep2", teacherId = "t_1", groupId = "grp_p2"),
            Student("s_sec1_zero", "ST-4", "ياسين طارق", "g_sec1", teacherId = "t_1", groupId = null)
        )
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo, customStudents = students)
        val groupRepo = MockGroupRepository(
            initialGroups = listOf(
                Group("grp_p1", "t_1", "g_prep1", "مجموعة السبت", active = true, startTime = "16:00", endTime = "17:30"),
                Group("grp_p2", "t_1", "g_prep2", "مجموعة الأحد", active = true, startTime = "18:00", endTime = "19:30")
            )
        )
        // Deliberately configure legacy global defaultMonthlyFee=999 -> MUST be ignored in Collections!
        val settingsRepo = MockSettingsRepository().apply { setDefaultMonthlyFee(999.0) }
        val paymentRepo = MockPaymentRepository(studentRepository = studentRepo, teacherIdProvider = { "t_1" })
        val teacherRepo = MockTeacherRepository(Teacher(id = "t_1", fullName = "أ. محمد", educationalStage = EducationalStages.PREPARATORY))

        val vm = PaymentManagementViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            groupRepository = groupRepo,
            paymentRepository = paymentRepo,
            settingsRepository = settingsRepo,
            teacherRepository = teacherRepo
        )
        testDispatcher.scheduler.advanceUntilIdle()

        // Scenario 1 & 2: Save 100 EGP for g_prep1 -> auto-generates 100 EGP dues for active students of g_prep1
        vm.saveGradeMonthlyFee("g_prep1", 100.0)
        // Scenario 4: Save 0 EGP for g_sec1 -> zero subscription
        vm.saveGradeMonthlyFee("g_sec1", 0.0)
        testDispatcher.scheduler.advanceUntilIdle()

        val state1 = vm.uiState.value
        assertEquals(100.0, state1.gradeFees["g_prep1"]?.monthlyFee ?: -1.0, 0.001)
        assertEquals(0.0, state1.gradeFees["g_sec1"]?.monthlyFee ?: -1.0, 0.001)

        // Scenario 2 & 5: Grouped AND ungrouped students in g_prep1 receive 100.0 EGP due
        val rowGrouped = state1.rows.first { it.student.studentId == "s_prep1_grp" }
        val rowUngrouped = state1.rows.first { it.student.studentId == "s_prep1_nogrp" }
        assertEquals(100.0, rowGrouped.dueAmount, 0.001)
        assertEquals(100.0, rowUngrouped.dueAmount, 0.001)
        assertEquals(StudentPaymentStatus.UNPAID, classifyStudentPayment(rowGrouped))
        assertEquals(StudentPaymentStatus.UNPAID, classifyStudentPayment(rowUngrouped))

        // Scenario 3: Unconfigured grade (g_prep2) gets 0 / NO_DUE (never 999 global fallback)
        val rowUnconfigured = state1.rows.first { it.student.studentId == "s_prep2_unconf" }
        assertEquals(0.0, rowUnconfigured.dueAmount, 0.001)
        assertEquals(StudentPaymentStatus.NO_DUE, classifyStudentPayment(rowUnconfigured))

        // Scenario 4: Zero-configured grade (g_sec1) gets ZERO_SUBSCRIPTION
        val rowZero = state1.rows.first { it.student.studentId == "s_sec1_zero" }
        assertEquals(0.0, rowZero.dueAmount, 0.001)
        assertTrue(rowZero.isZeroFeeGrade)
        assertEquals(StudentPaymentStatus.ZERO_SUBSCRIPTION, classifyStudentPayment(rowZero))

        // Scenario 6: Idempotency - repeated ensureMonthlyDues produces zero duplicates
        val period = YearMonth.now()
        val ensureAgain = paymentRepo.ensureMonthlyDues(period.year, period.monthValue).getOrThrow()
        assertEquals(0, ensureAgain.createdCount)
        assertEquals(2, paymentRepo.getMonthlyPaymentsList(period.year, period.monthValue).size)

        // Scenario 7: Record a 40 EGP partial payment, then change g_prep1 fee from 100 to 150
        // -> Existing month dues (100) and recorded receipt (40) MUST NOT change!
        vm.recordPayment(rowGrouped, 40.0, "cash", "دفعة أولى")
        testDispatcher.scheduler.advanceUntilIdle()
        vm.saveGradeMonthlyFee("g_prep1", 150.0)
        testDispatcher.scheduler.advanceUntilIdle()

        val rowAfterFeeUpdate = vm.uiState.value.rows.first { it.student.studentId == "s_prep1_grp" }
        assertEquals(100.0, rowAfterFeeUpdate.dueAmount, 0.001)
        assertEquals(40.0, rowAfterFeeUpdate.paidAmount, 0.001)
        assertEquals(60.0, rowAfterFeeUpdate.remainingAmount, 0.001)

        // Switching to next month generates dues using the NEW 150 EGP rate while prior month retains 60 EGP overdue!
        vm.nextMonth()
        testDispatcher.scheduler.advanceUntilIdle()
        val nextMonthRow = vm.uiState.value.rows.first { it.student.studentId == "s_prep1_grp" }
        assertEquals(150.0, nextMonthRow.dueAmount, 0.001)
        assertEquals(0.0, nextMonthRow.paidAmount, 0.001)
        assertEquals(60.0, nextMonthRow.priorOverdueAmount, 0.001)
    }

    @Test
    fun `scenarios 8 to 11 - partial payment, full payment, and overpayment rejection`() = runTest {
        val gradeRepo = setupGradesRepo()
        val student = Student("s_ledger", "ST-10", "يوسف حسن", "g_prep1", teacherId = "t_1")
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo, customStudents = listOf(student))
        val paymentRepo = MockPaymentRepository(
            initialGradeFees = listOf(
                GradeMonthlyFee("t_1", "g_prep1", monthlyFee = 100.0, syncStatus = GradeMonthlyFeeSyncStatus.SYNCED)
            ),
            studentRepository = studentRepo,
            teacherIdProvider = { "t_1" }
        )
        val vm = PaymentManagementViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            groupRepository = MockGroupRepository(),
            paymentRepository = paymentRepo,
            settingsRepository = MockSettingsRepository(),
            teacherRepository = MockTeacherRepository(Teacher(id = "t_1", fullName = "أ. محمد"))
        )
        testDispatcher.scheduler.advanceUntilIdle()

        // Scenario 8: Due 100, Paid 0 -> Remaining 100, UNPAID
        val row0 = vm.uiState.value.rows.first()
        assertEquals(100.0, row0.dueAmount, 0.001)
        assertEquals(0.0, row0.paidAmount, 0.001)
        assertEquals(100.0, row0.remainingAmount, 0.001)
        assertEquals(StudentPaymentStatus.UNPAID, classifyStudentPayment(row0))

        // Scenario 9: Pay 50 -> PARTIAL, Paid 50, Remaining 50
        vm.recordPayment(row0, 50.0, "cash", null)
        testDispatcher.scheduler.advanceUntilIdle()
        val row50 = vm.uiState.value.rows.first()
        assertEquals(50.0, row50.paidAmount, 0.001)
        assertEquals(50.0, row50.remainingAmount, 0.001)
        assertEquals(StudentPaymentStatus.PARTIAL, classifyStudentPayment(row50))

        // Scenario 11: Overpayment (60 > remaining 50) rejected cleanly
        val period = vm.uiState.value.period
        val overpayRes = paymentRepo.recordPayment("s_ledger", period.year, period.monthValue, 100.0, 60.0, "cash", null)
        assertTrue(overpayRes.isFailure)
        assertEquals(50.0, vm.uiState.value.rows.first().paidAmount, 0.001)

        // Scenario 10: Pay remaining 50 -> PAID, Paid 100, Remaining 0
        vm.recordPayment(row50, 50.0, "bank_transfer", "إتمام السداد")
        testDispatcher.scheduler.advanceUntilIdle()
        val row100 = vm.uiState.value.rows.first()
        assertEquals(100.0, row100.paidAmount, 0.001)
        assertEquals(0.0, row100.remainingAmount, 0.001)
        assertEquals(StudentPaymentStatus.PAID, classifyStudentPayment(row100))
        assertEquals(2, vm.uiState.value.transactions.size)
    }

    @Test
    fun `scenarios 12 to 14 - multi-teacher isolation, offline Room and Outbox queue, sync recovery, and no duplicates`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor(Runnable::run)
            .setQueryExecutor(Runnable::run)
            .build()
        DatabaseProvider.setDatabase(db, context)

        try {
            var activeTeacher = "teacher_1"
            AccountSessionManager.setActiveTeacherId("teacher_1")

            var isOffline = true
            var permanentDenied = false
            val remoteFees = mutableMapOf<Pair<String, String>, GradeMonthlyFee>()
            val remotePayments = mutableListOf<LessonPayment>()
            var ensureRpcCalls = 0
            val rpcLog = mutableListOf<String>()

            val fakePaymentRemote = object : PaymentRemoteDataSource {
                override suspend fun fetchMonthlyPayments(teacherId: String, year: Int, month: Int): List<LessonPayment> {
                    if (isOffline) throw IOException("offline")
                    return remotePayments.filter { it.teacherId == teacherId && it.year == year && it.month == month }
                }

                override suspend fun fetchAllPaymentsForTeacher(teacherId: String): List<LessonPayment> {
                    if (isOffline) throw IOException("offline")
                    return remotePayments.filter { it.teacherId == teacherId }
                }

                override suspend fun fetchPaymentsForStudent(teacherId: String, studentId: String) = emptyList<LessonPayment>()
                override suspend fun fetchPaymentForStudent(teacherId: String, studentId: String, year: Int, month: Int) = null
                override suspend fun upsertPayment(request: UpsertLessonPaymentRequest) =
                    LessonPayment(studentId = request.studentId, teacherId = request.teacherId, year = request.year, month = request.month, amount = request.amount)

                override suspend fun fetchGradeMonthlyFees(teacherId: String): List<GradeMonthlyFee> {
                    if (isOffline) throw IOException("offline")
                    return remoteFees.filterKeys { it.first == teacherId }.values.toList()
                }

                override suspend fun setGradeMonthlyFee(teacherId: String, gradeId: String, monthlyFee: Double): GradeMonthlyFee {
                    if (permanentDenied) throw SecurityException("forbidden grade")
                    if (isOffline) throw IOException("no network")
                    rpcLog.add("set_grade_monthly_fee:$teacherId:$gradeId:$monthlyFee")
                    val saved = GradeMonthlyFee(
                        teacherId = teacherId,
                        gradeId = gradeId,
                        monthlyFee = monthlyFee,
                        syncStatus = GradeMonthlyFeeSyncStatus.SYNCED
                    )
                    remoteFees[teacherId to gradeId] = saved
                    return saved
                }

                override suspend fun ensureTeacherMonthlyPaymentDues(teacherId: String, year: Int, month: Int): Int {
                    if (isOffline) throw IOException("no network")
                    ensureRpcCalls++
                    rpcLog.add("ensure_dues:$teacherId:$year:$month")
                    val fee = remoteFees[teacherId to "g_1"]?.monthlyFee ?: return 0
                    val keyExists = remotePayments.any { it.teacherId == teacherId && it.studentId == "st_t1" && it.year == year && it.month == month }
                    if (keyExists) return 0
                    remotePayments.add(
                        LessonPayment(
                            paymentId = "pay_${teacherId}_${year}_${month}",
                            studentId = "st_t1",
                            teacherId = teacherId,
                            year = year,
                            month = month,
                            amount = fee,
                            paidAmount = 0.0,
                            isPaid = false
                        )
                    )
                    return 1
                }
            }

            val repo = SupabasePaymentRepository(
                remoteDataSource = fakePaymentRemote,
                teacherIdProvider = { activeTeacher },
                sessionActiveChecker = { true },
                ioDispatcher = Dispatchers.Unconfined,
                paymentDaoProvider = { db.paymentDao() },
                outboxDaoProvider = { db.outboxDao() },
                transactionRunner = { block -> block() },
                outboxScheduler = {},
                gradeMonthlyFeeDaoProvider = { db.gradeMonthlyFeeDao() }
            )

            // Scenario 13a: Offline save stores PENDING in Room + 1 deterministic Outbox row
            val offlineResult = repo.saveGradeMonthlyFee("g_1", 120.0).getOrThrow()
            assertEquals(GradeMonthlyFeeSyncStatus.PENDING, offlineResult.syncStatus)
            assertEquals(120.0, db.gradeMonthlyFeeDao().getFeeSync("teacher_1", "g_1")?.monthlyFee ?: 0.0, 0.001)
            assertEquals("PENDING", db.gradeMonthlyFeeDao().getFeeSync("teacher_1", "g_1")?.syncStatus)

            // Scenario 14a: Updating again while offline replaces the SAME deterministic Outbox op (no duplicate outbox rows!)
            repo.saveGradeMonthlyFee("g_1", 140.0).getOrThrow()
            val t1Ops = db.outboxDao().getUnsyncedOperationsForTeacher("teacher_1")
            assertEquals(1, t1Ops.size)
            assertEquals("GRADE_FEE_SET_teacher_1_g_1", t1Ops.first().id)

            // Scenario 13b: Blocking Outbox prevents premature ensureMonthlyDues
            val blockedEnsure = repo.ensureMonthlyDues(2026, 10).getOrThrow()
            assertFalse(blockedEnsure.isSyncedFromCloud)
            assertEquals(0, ensureRpcCalls)

            // Scenario 12: Multi-teacher isolation (teacher_2 cannot see teacher_1 fees or outbox)
            activeTeacher = "teacher_2"
            AccountSessionManager.setActiveTeacherId("teacher_2")
            assertTrue(repo.fetchGradeMonthlyFeesResult().getOrNull().orEmpty().isEmpty())
            assertTrue(db.outboxDao().getUnsyncedOperationsForTeacher("teacher_2").isEmpty())

            // Back to teacher_1: simulate permanent failure -> retry fails, Room marks FAILED with error
            activeTeacher = "teacher_1"
            AccountSessionManager.setActiveTeacherId("teacher_1")
            permanentDenied = true
            isOffline = false
            val failedWorkers = OutboxSyncWorker.syncPendingOperations(
                teacherId = "teacher_1",
                db = db,
                remotes = OutboxRemoteDependencies(paymentRemote = fakePaymentRemote),
                sessionChecker = { true }
            )
            assertEquals(1, failedWorkers.permanentFailureCount)
            assertEquals("FAILED", db.gradeMonthlyFeeDao().getFeeSync("teacher_1", "g_1")?.syncStatus)

            // Scenario 13c & 14b: Resolve error and retryGradeMonthlyFeeSync -> SYNCED, Outbox cleared, repeated ensure does not duplicate
            permanentDenied = false
            val retried = repo.retryGradeMonthlyFeeSync("g_1").getOrThrow()
            assertEquals(GradeMonthlyFeeSyncStatus.SYNCED, retried.syncStatus)
            assertEquals(140.0, retried.monthlyFee, 0.001)
            assertTrue(db.outboxDao().getUnsyncedOperationsForTeacher("teacher_1").isEmpty())

            val firstOnlineEnsure = repo.ensureMonthlyDues(2026, 10).getOrThrow()
            assertTrue(firstOnlineEnsure.isSyncedFromCloud)
            assertEquals(1, firstOnlineEnsure.createdCount)

            val secondOnlineEnsure = repo.ensureMonthlyDues(2026, 10).getOrThrow()
            assertTrue(secondOnlineEnsure.isSyncedFromCloud)
            assertEquals(0, secondOnlineEnsure.createdCount)
            assertEquals(1, db.paymentDao().getPaymentsByMonthSync("teacher_1", 2026, 10).size)

            // Confirm teacher_2 still has zero fees & zero payments
            activeTeacher = "teacher_2"
            AccountSessionManager.setActiveTeacherId("teacher_2")
            assertTrue(db.paymentDao().getPaymentsByMonthSync("teacher_2", 2026, 10).isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun `scenarios 15 and 17 - stage and grade filters use strict gradeId and auto-clear incompatible group`() = runTest {
        val grades = listOf(
            Grade("g_p1", "الأول الابتدائي", 1, teacherId = "t_1"),
            Grade("g_prep1", "الأول الإعدادي", 2, teacherId = "t_1"),
            Grade("g_prep2", "الثاني الإعدادي", 3, teacherId = "t_1")
        )
        val groups = listOf(
            Group("grp_p1", "t_1", "g_p1", "مجموعة أولى إعدادي بالاسم فقط", active = true, startTime = "14:00", endTime = "15:30"),
            Group("grp_prep1", "t_1", "g_prep1", "مجموعة التفوق", active = true, startTime = "16:00", endTime = "17:30"),
            Group("grp_prep2", "t_1", "g_prep2", "مجموعة القمة", active = true, startTime = "18:00", endTime = "19:30")
        )

        // Scenario 15: Strict gradeId filtering (even when grp_p1 name mentions إعدادي!)
        val stages = deriveTeacherStages(grades, null)
        assertEquals(listOf(EducationalStages.PRIMARY, EducationalStages.PREPARATORY), stages)
        val prepGrades = filterGradesByStage(grades, EducationalStages.PREPARATORY)
        assertEquals(listOf("g_prep1", "g_prep2"), prepGrades.map { it.id })
        val prepGroups = filterGroupsByStageAndGrade(groups, grades, EducationalStages.PREPARATORY, null)
        assertEquals(listOf("grp_prep1", "grp_prep2"), prepGroups.map { it.id })
        assertFalse(prepGroups.any { it.id == "grp_p1" })

        // Scenario 17: ViewModel cascades & clears incompatible selectedGroupId when stage or grade changes
        val gradeRepo = setupGradesRepo(grades)
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo, customStudents = emptyList())
        val groupRepo = MockGroupRepository(initialGroups = groups)
        val vm = PaymentManagementViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            groupRepository = groupRepo,
            paymentRepository = MockPaymentRepository(),
            settingsRepository = MockSettingsRepository(),
            teacherRepository = MockTeacherRepository(Teacher(id = "t_1", fullName = "أ. علي"))
        )
        testDispatcher.scheduler.advanceUntilIdle()

        vm.selectStage(EducationalStages.PREPARATORY)
        vm.selectGrade("g_prep1")
        vm.selectGroup("grp_prep1")
        assertEquals("grp_prep1", vm.uiState.value.selectedGroupId)

        // Incompatible group for g_prep1 ignored
        vm.selectGroup("grp_prep2")
        assertNull(vm.uiState.value.selectedGroupId)

        // Re-select grp_prep1, then switch grade to g_prep2 -> selectedGroupId clears automatically
        vm.selectGroup("grp_prep1")
        assertEquals("grp_prep1", vm.uiState.value.selectedGroupId)
        vm.selectGrade("g_prep2")
        assertNull(vm.uiState.value.selectedGroupId)

        // Select grp_prep2, then switch stage to PRIMARY -> grade & group both clear automatically
        vm.selectGroup("grp_prep2")
        assertEquals("grp_prep2", vm.uiState.value.selectedGroupId)
        vm.selectStage(EducationalStages.PRIMARY)
        assertNull(vm.uiState.value.selectedGradeId)
        assertNull(vm.uiState.value.selectedGroupId)
    }

    @Test
    fun `applyGradeMonthlyFeeToPeriod defers cloud RPC when dependent Outbox ops exist and updates local cache honestly`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor(Runnable::run)
            .setQueryExecutor(Runnable::run)
            .build()
        DatabaseProvider.setDatabase(db, context)

        try {
            AccountSessionManager.setActiveTeacherId("teacher_1")
            db.studentDao().upsertStudent(
                Student(
                    studentId = "st_1",
                    studentCode = "ST-1",
                    fullName = "سلمى حسن",
                    gradeId = "g_prep1",
                    parentPhone = "01012345678",
                    teacherId = "teacher_1"
                ).let {
                    com.example.data.local.entity.StudentEntity(
                        studentId = it.studentId,
                        studentCode = it.studentCode,
                        fullName = it.fullName,
                        gradeId = it.gradeId,
                        parentPhone = it.parentPhone,
                        hasWhatsApp = it.hasWhatsApp,
                        alternativePhone = it.alternativePhone,
                        teacherId = it.teacherId ?: "teacher_1",
                        groupId = it.groupId,
                        deletedAt = it.deletedAt,
                        createdAt = 100L,
                        createdAtRaw = null,
                        updatedAtRaw = null
                    )
                }
            )
            // Unsynced STUDENT op must block immediate cloud RPC
            db.outboxDao().insertOperation(
                com.example.data.local.entity.OutboxEntity(
                    id = "STUDENT_INSERT_teacher_1_st_1",
                    operationType = "INSERT",
                    entityType = "STUDENT",
                    entityId = "st_1",
                    payload = "{}",
                    createdAt = 100L,
                    status = "PENDING",
                    teacherId = "teacher_1"
                )
            )

            var applyRpcCalls = 0
            val fakePaymentRemote = object : PaymentRemoteDataSource {
                override suspend fun fetchMonthlyPayments(teacherId: String, year: Int, month: Int) = emptyList<LessonPayment>()
                override suspend fun fetchPaymentsForStudent(teacherId: String, studentId: String) = emptyList<LessonPayment>()
                override suspend fun fetchPaymentForStudent(teacherId: String, studentId: String, year: Int, month: Int) = null
                override suspend fun upsertPayment(request: UpsertLessonPaymentRequest) =
                    LessonPayment(studentId = request.studentId, teacherId = request.teacherId, year = request.year, month = request.month, amount = request.amount)
                override suspend fun setGradeMonthlyFee(teacherId: String, gradeId: String, monthlyFee: Double) =
                    GradeMonthlyFee(teacherId = teacherId, gradeId = gradeId, monthlyFee = monthlyFee, syncStatus = GradeMonthlyFeeSyncStatus.SYNCED)
                override suspend fun applyGradeMonthlyFeeToPeriod(teacherId: String, gradeId: String, year: Int, month: Int, monthlyFee: Double): ApplyGradeFeeResult {
                    applyRpcCalls++
                    return ApplyGradeFeeResult(year, month, 1, 0, 0, true)
                }
            }

            val repo = SupabasePaymentRepository(
                remoteDataSource = fakePaymentRemote,
                teacherIdProvider = { "teacher_1" },
                sessionActiveChecker = { true },
                ioDispatcher = Dispatchers.Unconfined,
                paymentDaoProvider = { db.paymentDao() },
                outboxDaoProvider = { db.outboxDao() },
                transactionRunner = { block -> block() },
                outboxScheduler = {},
                gradeMonthlyFeeDaoProvider = { db.gradeMonthlyFeeDao() },
                studentDaoProvider = { db.studentDao() }
            )

            val res = repo.applyGradeMonthlyFeeToPeriod("g_prep1", 2026, 11, 220.0).getOrThrow()
            assertFalse(res.isSyncedFromCloud)
            assertEquals(0, applyRpcCalls)
            assertEquals(1, res.createdCount)

            val cachedPayment = db.paymentDao().getPaymentSync("teacher_1", "st_1", 2026, 11)
            assertNotNull(cachedPayment)
            assertEquals(220.0, cachedPayment?.amount ?: 0.0, 0.001)
            assertTrue(db.outboxDao().getUnsyncedOperationsForTeacher("teacher_1").any { it.entityType == "GRADE_FEE_APPLY" })
        } finally {
            db.close()
        }
    }

    @Test
    fun `applyGradeFeeForCurrentPeriod rejects reducing fee below paid amount and recordPayment validates null and invalid inputs`() = runTest {
        val gradeRepo = setupGradesRepo()
        val students = listOf(
            Student("s_1", "ST-1", "عمر خالد", "g_prep1", teacherId = "t_1"),
            Student("s_2", "ST-2", "مريم سعيد", "g_prep2", teacherId = "t_1")
        )
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo, customStudents = students)
        val paymentRepo = MockPaymentRepository(
            initialGradeFees = listOf(GradeMonthlyFee(teacherId = "t_1", gradeId = "g_prep1", monthlyFee = 150.0, syncStatus = GradeMonthlyFeeSyncStatus.SYNCED)),
            studentRepository = studentRepo,
            teacherIdProvider = { "t_1" }
        )
        val vm = PaymentManagementViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            groupRepository = MockGroupRepository(),
            paymentRepository = paymentRepo,
            settingsRepository = MockSettingsRepository(),
            teacherRepository = MockTeacherRepository(Teacher(id = "t_1", fullName = "أ. محمد"))
        )
        testDispatcher.scheduler.advanceUntilIdle()

        // Grade g_prep1 starts with 150.00; switching to g_prep2 clears input to empty "" (never retains 150.00)
        assertEquals("150.00", vm.uiState.value.subscriptionFeeInput)
        vm.selectSubscriptionGrade("g_prep2")
        assertEquals("", vm.uiState.value.subscriptionFeeInput)
        vm.selectSubscriptionGrade("g_prep1")
        assertEquals("150.00", vm.uiState.value.subscriptionFeeInput)

        // Pay 80 on s_1 -> remaining 70
        val row1 = vm.uiState.value.rows.first { it.student.studentId == "s_1" }
        vm.recordPayment(row1, 80.0, "cash", null)
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(80.0, vm.uiState.value.rows.first { it.student.studentId == "s_1" }.paidAmount, 0.001)

        // Reject lowering fee to 60 (< paid 80)
        vm.updateSubscriptionFeeInput("60")
        vm.applyGradeFeeForCurrentPeriod()
        testDispatcher.scheduler.advanceUntilIdle()
        assertNotNull(vm.uiState.value.gradeFeesError)
        assertEquals(150.0, vm.uiState.value.rows.first { it.student.studentId == "s_1" }.dueAmount, 0.001)

        // Reject 0 or > remaining on recordPayment
        val row1After = vm.uiState.value.rows.first { it.student.studentId == "s_1" }
        vm.recordPayment(row1After, 0.0, "cash", null)
        assertNotNull(vm.uiState.value.error)
        vm.recordPayment(row1After, 75.0, "cash", null)
        assertNotNull(vm.uiState.value.error)

        // Null (blank) amount collects ONLY remaining 70 -> paid becomes 150, remaining 0
        vm.recordPayment(row1After, null, "cash", null)
        testDispatcher.scheduler.advanceUntilIdle()
        val row1Paid = vm.uiState.value.rows.first { it.student.studentId == "s_1" }
        assertEquals(150.0, row1Paid.paidAmount, 0.001)
        assertEquals(0.0, row1Paid.remainingAmount, 0.001)
    }
}
