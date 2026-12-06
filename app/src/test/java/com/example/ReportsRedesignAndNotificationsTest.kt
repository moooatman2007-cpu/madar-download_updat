package com.example

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.core.model.*
import com.example.data.repository.*
import com.example.ui.reports.*
import com.example.ui.theme.StudentManagerTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReportsRedesignAndNotificationsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()

    private val teacher = Teacher(
        id = "teacher-1",
        fullName = "أ. عبد الرحمن",
        phoneNumber = "01000000001",
        subject = "القرآن الكريم",
        educationalStage = EducationalStages.PREPARATORY
    )

    private lateinit var gradeRepo: MockGradeRepository
    private lateinit var groupRepo: MockGroupRepository
    private lateinit var studentRepo: MockStudentRepository
    private lateinit var attendanceRepo: MockAttendanceRepository
    private lateinit var recitationRepo: MockRecitationRepository
    private lateinit var examRepo: MockExamRepository
    private lateinit var homeworkRepo: MockHomeworkRepository
    private lateinit var monthlyRepo: MockMonthlyReportRepository
    private lateinit var teacherRepo: MockTeacherRepository

    private class FakeNotificationRepo(
        var rpcHandler: (Triple<String, String, String>) -> Result<ManualNotificationRequestResult> = { (_, src, _) ->
            Result.success(ManualNotificationRequestResult.Requested("evt-$src", "PENDING"))
        },
        var workerHandler: suspend (String?) -> NotificationWorkerResult = {
            NotificationWorkerResult.Success("OK", claimedCount = 1, successCount = 1, failedCount = 0)
        }
    ) : NotificationEventRepository {
        val rpcCalls = mutableListOf<Triple<String, String, String>>()
        val batchCalls = mutableListOf<List<ManualNotificationBatchRequest>>()
        val workerTriggers = mutableListOf<String?>()

        override suspend fun createNotificationEvent(event: NotificationEvent): NotificationEventCreationResult =
            NotificationEventCreationResult.Created(event)

        override suspend fun requestManualNotification(
            eventType: String,
            sourceId: String,
            requestKey: String
        ): Result<ManualNotificationRequestResult> {
            val call = Triple(eventType, sourceId, requestKey)
            rpcCalls += call
            return rpcHandler(call)
        }

        override suspend fun requestManualNotificationBatch(
            items: List<ManualNotificationBatchRequest>
        ): Result<ManualNotificationBatchRequestResult> {
            batchCalls += items.toList()
            if (items.isEmpty() || items.size > 500) {
                return Result.failure(IllegalArgumentException("Invalid atomic batch size"))
            }
            val unique = items.distinctBy { it.eventType.uppercase() to it.sourceId }
            if (unique.size != items.size) {
                return Result.failure(IllegalArgumentException("Duplicate event in atomic batch"))
            }

            val stagedCalls = mutableListOf<Triple<String, String, String>>()
            val stagedItems = mutableListOf<ManualNotificationBatchItemResult>()
            var requested = 0
            var idempotent = 0
            var alreadySent = 0
            for (item in unique) {
                val call = Triple(item.eventType, item.sourceId, item.requestKey)
                val result = rpcHandler(call).getOrElse { return Result.failure(it) }
                when (result) {
                    is ManualNotificationRequestResult.Requested -> {
                        requested++
                        stagedItems += ManualNotificationBatchItemResult(item.eventType, item.sourceId, result.eventId, result.status, false, false)
                    }
                    is ManualNotificationRequestResult.Idempotent -> {
                        idempotent++
                        stagedItems += ManualNotificationBatchItemResult(item.eventType, item.sourceId, result.eventId, result.status, false, true)
                    }
                    is ManualNotificationRequestResult.AlreadySent -> {
                        alreadySent++
                        stagedItems += ManualNotificationBatchItemResult(item.eventType, item.sourceId, result.eventId, result.status, true, false)
                    }
                    is ManualNotificationRequestResult.Failed -> return Result.failure(result.error)
                }
                stagedCalls += call
            }
            rpcCalls += stagedCalls
            return Result.success(
                ManualNotificationBatchRequestResult(
                    inputCount = items.size,
                    totalCount = stagedItems.size,
                    requestedCount = requested,
                    idempotentCount = idempotent,
                    alreadySentCount = alreadySent,
                    duplicateCount = items.size - stagedItems.size,
                    items = stagedItems
                )
            )
        }

        override suspend fun triggerNotificationWorker(eventType: String?): NotificationWorkerResult {
            workerTriggers += eventType
            return workerHandler(eventType)
        }

        override suspend fun getPendingRecitations(): Result<List<PendingRecitationNotificationDto>> =
            Result.success(emptyList())

        override suspend fun approveRecitation(recitationId: String): Result<ApproveRecitationResult> =
            Result.success(ApproveRecitationResult.Success("evt-rec", recitationId))
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        gradeRepo = MockGradeRepository(initialStage = EducationalStages.PREPARATORY)
        groupRepo = MockGroupRepository()
        studentRepo = MockStudentRepository(gradeRepository = gradeRepo, customStudents = emptyList())
        attendanceRepo = MockAttendanceRepository()
        recitationRepo = MockRecitationRepository()
        examRepo = MockExamRepository()
        homeworkRepo = MockHomeworkRepository()
        teacherRepo = MockTeacherRepository(initialTeacher = teacher)
        monthlyRepo = MockMonthlyReportRepository(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            attendanceRepository = attendanceRepo,
            recitationRepository = recitationRepo,
            examRepository = examRepo
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private suspend fun createGroupRecord(
        name: String,
        gradeId: String,
        teacherId: String = teacher.id
    ): Group {
        val group = Group(
            id = "grp_${UUID.randomUUID().toString().take(8)}",
            teacherId = teacherId,
            gradeId = gradeId,
            name = name,
            active = true,
            startTime = "10:00",
            endTime = "12:00"
        )
        return groupRepo.createGroup(group).getOrThrow()
    }

    private suspend fun addStudentAssigned(
        fullName: String,
        gradeId: String,
        parentPhone: String,
        hasWhatsApp: Boolean = true,
        groupId: String? = null,
        teacherId: String = teacher.id,
        deletedAt: String? = null
    ): Student {
        val created = studentRepo.addStudent(fullName, gradeId, parentPhone, hasWhatsApp, null).getOrThrow().data
        val updated = created.copy(
            groupId = groupId,
            teacherId = teacherId,
            deletedAt = deletedAt
        )
        return studentRepo.updateStudent(updated).getOrThrow()
    }

    private fun buildViewModel(notifRepo: NotificationEventRepository = FakeNotificationRepo()): ReportsViewModel {
        return ReportsViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            attendanceRepository = attendanceRepo,
            recitationRepository = recitationRepo,
            examRepository = examRepo,
            homeworkRepository = homeworkRepo,
            groupRepository = groupRepo,
            teacherRepository = teacherRepo,
            notificationEventRepository = notifRepo,
            ioDispatcher = testDispatcher,
            monthlyReportRepository = monthlyRepo
        )
    }

    @Test
    fun `1_dashboard_counts_and_strict_absence_filtering_exclude_no_record_and_excused`() = runTest {
        val grade = gradeRepo.getGrades().first().first()
        val group = createGroupRecord("مجموعة الفجر", grade.id, teacher.id)
        val today = LocalDate.of(2026, 12, 4)
        val todayStr = today.toString()

        val presentStudent = addStudentAssigned("أحمد الحاضر", grade.id, "01011111111", true, group.id, teacher.id)
        val absentStudent = addStudentAssigned("بلال الغائب", grade.id, "01022222222", true, group.id, teacher.id)
        val excusedStudent = addStudentAssigned("حسام بعذر", grade.id, "01033333333", true, group.id, teacher.id)
        val noRecordStudent = addStudentAssigned("زياد غير مسجل", grade.id, "01044444444", true, group.id, teacher.id)

        attendanceRepo.recordOrUpdateAttendance(presentStudent.studentId, todayStr, AttendanceStatus.PRESENT, null, group.id)
        attendanceRepo.recordOrUpdateAttendance(absentStudent.studentId, todayStr, AttendanceStatus.ABSENT, null, group.id)
        attendanceRepo.recordOrUpdateAttendance(excusedStudent.studentId, todayStr, AttendanceStatus.EXCUSED, "ظرف عائلي", group.id)
        assertNotNull(noRecordStudent.studentId)

        val vm = buildViewModel()
        testDispatcher.scheduler.advanceUntilIdle()
        vm.setSelectedDate(today)
        vm.selectGroup(group.id)
        testDispatcher.scheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(4, state.dashboardSummary.totalStudents)
        assertEquals(1, state.dashboardSummary.totalGroups)
        assertEquals(1, state.dashboardSummary.presentCount)
        assertEquals(1, state.dashboardSummary.absentCount)
        assertEquals(1, state.dashboardSummary.excusedCount)
        assertEquals(1, state.dashboardSummary.noRecordCount)

        // Strict absence notification target list: only ABSENT, never EXCUSED or NO_RECORD
        val absentCases = state.quickActionsData.absentCases
        assertEquals(1, absentCases.size)
        assertEquals(absentStudent.studentId, absentCases.first().student.studentId)
        assertEquals(listOf(absentStudent.studentId), state.groupDailyReport?.absentStudents?.map { it.student.studentId })
    }

    @Test
    fun `2_tenant_isolation_excludes_deleted_and_other_teacher_entities`() = runTest {
        val grade = gradeRepo.getGrades().first().first()
        val myGroup = createGroupRecord("مجموعتي", grade.id, teacher.id)
        createGroupRecord("مجموعة مدرس آخر", grade.id, "other-teacher")

        val myStudent = addStudentAssigned("طالب المعلم", grade.id, "01012345678", true, myGroup.id, teacher.id)
        val deletedStudent = addStudentAssigned(
            "طالب محذوف",
            grade.id,
            "01012345679",
            true,
            myGroup.id,
            teacher.id,
            deletedAt = "2026-12-04T10:00:00Z"
        )
        val otherTeacherStudent = addStudentAssigned("طالب آخر", grade.id, "01012345680", true, myGroup.id, "other-teacher")

        val today = LocalDate.of(2026, 12, 4)
        attendanceRepo.recordOrUpdateAttendance(deletedStudent.studentId, today.toString(), AttendanceStatus.ABSENT, null, myGroup.id)
        attendanceRepo.recordOrUpdateAttendance(otherTeacherStudent.studentId, today.toString(), AttendanceStatus.ABSENT, null, myGroup.id)

        val vm = buildViewModel()
        testDispatcher.scheduler.advanceUntilIdle()
        vm.setSelectedDate(today)
        testDispatcher.scheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(listOf(myStudent.studentId), state.students.map { it.studentId })
        assertEquals(listOf(myGroup.id), state.groups.map { it.id })
        assertTrue(state.quickActionsData.absentCases.isEmpty())
    }

    @Test
    fun `3_incomplete_homework_filters_only_not_completed_and_dispatches_homework_type`() = runTest {
        val grade = gradeRepo.getGrades().first().first()
        val s1 = addStudentAssigned("سعد", grade.id, "01055555551", true, null, teacher.id)
        val s2 = addStudentAssigned("طارق", grade.id, "01055555552", true, null, teacher.id)
        val today = LocalDate.of(2026, 12, 4)
        val todayStr = today.toString()

        val incompleteHw = homeworkRepo.addHomework(s1.studentId, todayStr, "حفظ سورة الملك", HomeworkStatus.NOT_COMPLETED).getOrThrow().data
        homeworkRepo.addHomework(s2.studentId, todayStr, "مراجعة سورة القلم", HomeworkStatus.COMPLETED)
        homeworkRepo.addHomework(s2.studentId, todayStr, "واجب قيد المراجعة", HomeworkStatus.PENDING)

        val notifRepo = FakeNotificationRepo()
        val vm = buildViewModel(notifRepo)
        testDispatcher.scheduler.advanceUntilIdle()
        vm.setSelectedDate(today)
        testDispatcher.scheduler.advanceUntilIdle()

        val hwCases = vm.uiState.value.quickActionsData.incompleteHomeworkCases
        assertEquals(1, hwCases.size)
        assertEquals(incompleteHw.homeworkId, hwCases.first().homework.homeworkId)
        assertEquals(HomeworkStatus.NOT_COMPLETED, hwCases.first().homework.status)

        var summary: NotificationBatchSummary? = null
        vm.sendIncompleteHomeworkNotifications(hwCases) { summary = it }
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, notifRepo.rpcCalls.size)
        assertEquals(NotificationEventType.HOMEWORK.name, notifRepo.rpcCalls.first().first)
        assertEquals(incompleteHw.homeworkId, notifRepo.rpcCalls.first().second)
        assertEquals(listOf<String?>(null), notifRepo.workerTriggers)
        assertEquals(NotificationDeliveryStatus.QUEUED, summary?.deliveryStatus)
    }

    @Test
    fun `4_deduplication_already_sent_skips_worker_and_marks_source_id`() = runTest {
        val grade = gradeRepo.getGrades().first().first()
        val student = addStudentAssigned("عمر", grade.id, "01066666661", true, null, teacher.id)
        val rec = recitationRepo.addRecitation(
            studentId = student.studentId,
            date = "2026-12-04",
            title = "سورة يس",
            content = "من الآية 1 إلى 20",
            score = 19.0,
            maxScore = 20.0,
            note = null
        ).getOrThrow().data

        val notifRepo = FakeNotificationRepo(
            rpcHandler = { (_, _, _) ->
                Result.success(ManualNotificationRequestResult.AlreadySent("evt-rec-1", "SENT"))
            }
        )
        val vm = buildViewModel(notifRepo)
        testDispatcher.scheduler.advanceUntilIdle()

        var summary: NotificationBatchSummary? = null
        vm.sendRecitationNotifications(listOf(StudentDailyRecitation(student, rec))) { summary = it }
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(notifRepo.workerTriggers.isEmpty())
        assertEquals(NotificationDeliveryStatus.QUEUED, summary?.deliveryStatus)
        assertTrue(rec.recitationId in vm.uiState.value.alreadySentSourceIds)
        assertEquals("manual:${teacher.id}:RECITATION:${rec.recitationId}", notifRepo.rpcCalls.first().third)
    }

    @Test
    fun `5_missing_phone_stops_the_complete_batch_and_double_tap_lock_remains_safe`() = runTest {
        val grade = gradeRepo.getGrades().first().first()
        val withPhone = addStudentAssigned("طالب برقم", grade.id, "01077777771", true, null, teacher.id)
        val withoutPhone = addStudentAssigned("طالب بدون رقم", grade.id, "", false, null, teacher.id)

        val ex1 = examRepo.addExam(withPhone.studentId, "2026-12-04", "اختبار نصف الشهر", null, 45.0, 50.0, null).getOrThrow().data
        val ex2 = examRepo.addExam(withoutPhone.studentId, "2026-12-04", "اختبار نصف الشهر", null, 40.0, 50.0, null).getOrThrow().data

        val gate = CompletableDeferred<Unit>()
        val workerCount = AtomicInteger(0)
        val notifRepo = FakeNotificationRepo(
            workerHandler = {
                workerCount.incrementAndGet()
                gate.await()
                NotificationWorkerResult.Success("OK", claimedCount = 1, successCount = 1, failedCount = 0)
            }
        )
        val vm = buildViewModel(notifRepo)
        testDispatcher.scheduler.advanceUntilIdle()

        var summary: NotificationBatchSummary? = null
        val targets = listOf(StudentDailyExam(withPhone, ex1), StudentDailyExam(withoutPhone, ex2))
        vm.sendExamNotifications(targets) { summary = it }
        testDispatcher.scheduler.runCurrent()

        // Second tap while first batch is in flight must be ignored
        vm.sendExamNotifications(targets)
        testDispatcher.scheduler.runCurrent()

        gate.complete(Unit)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(0, workerCount.get())
        assertTrue("No partial notification batch may reach the database", notifRepo.rpcCalls.isEmpty())
        assertTrue(notifRepo.batchCalls.isEmpty())
        assertEquals(2, summary?.skippedCount)
        assertEquals(0, summary?.createdCount)
        assertEquals(0, summary?.workerSuccessCount)
        assertEquals(NotificationDeliveryStatus.NO_PHONE, summary?.deliveryStatus)
        assertTrue(summary!!.message.contains("لم يتم تسجيل أو إرسال أي إشعار"))
    }

    @Test
    fun `6_monthly_reports_require_persisted_report_and_filter_by_month_grade_group`() = runTest {
        val grades = gradeRepo.getGrades().first()
        val g1 = grades[0]
        val g2 = grades[1]
        val grp1 = createGroupRecord("مجموعة أ", g1.id, teacher.id)

        val s1 = addStudentAssigned("مريم", g1.id, "01088888881", true, grp1.id, teacher.id)
        val s2 = addStudentAssigned("سارة", g2.id, "01088888882", true, null, teacher.id)

        // Record activity in November 2026 for s1
        attendanceRepo.recordOrUpdateAttendance(s1.studentId, "2026-11-10", AttendanceStatus.PRESENT, null, grp1.id)
        recitationRepo.addRecitation(s1.studentId, "2026-11-11", "سورة الرحمن", "كاملة", 18.0, 20.0, null)

        val notifRepo = FakeNotificationRepo()
        val vm = buildViewModel(notifRepo)
        testDispatcher.scheduler.advanceUntilIdle()

        vm.setMonthlyReportMode(true)
        vm.selectMonthYear(2026, 11)
        vm.selectMonthlyGradeFilter(g1.id)
        vm.selectMonthlyGroupFilter(grp1.id)
        vm.selectStudent(s1.studentId)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf(s1.studentId), vm.uiState.value.monthlyFilteredStudents.map { it.studentId })
        assertEquals(1, vm.uiState.value.monthlyStudentReport?.presentCount)
        assertEquals(1, vm.uiState.value.monthlyStudentReport?.recitationCount)
        // Must NOT fabricate a MonthlyReport if not saved in repository
        assertNull(vm.uiState.value.currentMonthlyReport)
        assertNotNull(s2.studentId)

        // Now save an actual MonthlyReport and refresh selection
        val saved = monthlyRepo.saveOrUpdateMonthlyReport(s1.studentId, 2026, 11, "أداء ممتاز").getOrThrow()
        vm.fetchMonthlyReportForStudent(s1.studentId, 2026, 11)
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(saved.reportId, vm.uiState.value.currentMonthlyReport?.reportId)

        var sentOk = false
        vm.sendMonthlyReportNotification(s1, saved) { ok, _ -> sentOk = ok }
        testDispatcher.scheduler.advanceUntilIdle()

        assertFalse("Monthly report is not confirmed until WAHA acknowledges device delivery", sentOk)
        assertEquals(NotificationEventType.MONTHLY_REPORT.name, notifRepo.rpcCalls.first().first)
        assertEquals(saved.reportId, notifRepo.rpcCalls.first().second)
    }

    @Test
    fun `7_compose_ui_renders_three_sections_and_contextual_tab_filters_only`() {
        val grade = runBlocking { gradeRepo.getGrades().first().first() }
        runBlocking { addStudentAssigned("طالب العرض", grade.id, "01099999999", true, null, teacher.id) }
        val vm = buildViewModel()

        composeRule.setContent {
            StudentManagerTheme {
                ReportsScreen(
                    onNavigateToStudentDetail = {},
                    viewModel = vm
                )
            }
        }
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()

        // 1. Verify 3 sections are rendered inside reports_main_list
        composeRule.onNodeWithTag("reports_dashboard_section").assertIsDisplayed()

        composeRule.onNodeWithTag("reports_main_list")
            .performScrollToNode(hasTestTag("reports_quick_actions_section"))
        composeRule.onNodeWithTag("reports_quick_actions_section").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_action_absence").assertExists()
        composeRule.onNodeWithTag("quick_action_recitation").assertExists()
        composeRule.onNodeWithTag("quick_action_exam").assertExists()
        composeRule.onNodeWithTag("quick_action_homework").assertExists()
        composeRule.onNodeWithTag("quick_action_monthly").assertExists()

        composeRule.onNodeWithTag("reports_main_list")
            .performScrollToNode(hasTestTag("detailed_reports_section"))
        composeRule.onNodeWithTag("detailed_reports_section").assertIsDisplayed()

        // 2. Default tab GROUP_DAILY shows group dropdown only, NOT grade/student/monthly controls
        composeRule.onNodeWithTag("filter_group_dropdown").assertIsDisplayed()
        composeRule.onNodeWithTag("filter_grade_dropdown").assertDoesNotExist()
        composeRule.onNodeWithTag("filter_student_dropdown").assertDoesNotExist()
        composeRule.onNodeWithTag("monthly_month_year_bar").assertDoesNotExist()

        // 3. Switching to TEACHER_DAILY hides group/grade/student dropdowns and shows daily date bar
        composeRule.onNodeWithTag("tab_teacher_day").performScrollTo().performClick()
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("filter_daily_date_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("filter_group_dropdown").assertDoesNotExist()
        composeRule.onNodeWithTag("filter_grade_dropdown").assertDoesNotExist()

        // 4. Switching to MONTHLY shows month/year bar and student selector
        composeRule.onNodeWithTag("tab_monthly").performScrollTo().performClick()
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("monthly_month_year_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("filter_student_dropdown").assertIsDisplayed()

        // 5. Scrolling back up and clicking Absence Quick Action opens its review sheet
        composeRule.onNodeWithTag("reports_main_list")
            .performScrollToNode(hasTestTag("reports_quick_actions_section"))
        composeRule.onNodeWithTag("quick_action_absence_button").performScrollTo().performClick()
        testDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("quick_action_sheet_absence").assertIsDisplayed()
    }
}
