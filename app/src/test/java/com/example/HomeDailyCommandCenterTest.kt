package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.Exam
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.GroupDayMapper
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.LessonCalendarEngine
import com.example.core.model.LessonPayment
import com.example.core.model.LessonSession
import com.example.core.model.PendingRecitationNotificationDto
import com.example.core.model.Recitation
import com.example.core.model.Student
import com.example.core.model.SystemMonitoringAlert
import com.example.core.model.Teacher
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.local.AppDatabase
import com.example.data.local.DatabaseProvider
import com.example.data.local.entity.OutboxEntity
import com.example.data.repository.LessonSessionRemoteDataSource
import com.example.data.repository.LessonSessionRepository
import com.example.data.repository.MockAttendanceRepository
import com.example.data.repository.MockExamRepository
import com.example.data.repository.MockGradeRepository
import com.example.data.repository.MockGroupRepository
import com.example.data.repository.MockHomeworkRepository
import com.example.data.repository.MockNotificationEventRepository
import com.example.data.repository.MockPaymentRepository
import com.example.data.repository.MockRecitationRepository
import com.example.data.repository.MockStudentRepository
import com.example.data.repository.MockTeacherRepository
import com.example.data.repository.SystemMonitoringRepository
import com.example.data.security.FinancialPrivacyPinManager
import com.example.ui.home.ConnectivityBadgeState
import com.example.ui.home.DailyTaskCategory
import com.example.ui.home.DailyTaskEngine
import com.example.ui.home.DailyTaskPriority
import com.example.ui.home.DailyTasksInput
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeTaskDestination
import com.example.ui.home.HomeViewModel
import com.example.ui.home.TodayGroupAttendanceStatus
import com.example.ui.monitoring.SystemMonitoringViewModel
import com.example.ui.theme.StudentManagerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import javax.crypto.spec.SecretKeySpec

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h780dp-xhdpi", sdk = [36])
class HomeDailyCommandCenterTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private val fixedDate = LocalDate.of(2026, 9, 14) // Monday
    private val fixedMorning = LocalTime.of(9, 30)
    private val fixedEvening = LocalTime.of(17, 15)
    private val todayCanonical = GroupDayMapper.canonicalEnglishForCalendarDay(
        LessonCalendarEngine.dayOffsetForCalendar(fixedDate)
    )!!

    private val teacher = Teacher(
        id = "teacher_cmd_1",
        email = "ahmad@madar.edu",
        fullName = "أحمد منصور",
        subject = "الرياضيات",
        centerName = "سنتر النور",
        accountStatus = "active"
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        runBlocking { AccountSessionManager.onSessionTerminated() }
        SupabaseClientProvider.mockTeacherId = null
        DatabaseProvider.resetForTesting()
    }

    @Test
    fun greetingAndHeader_changeWithTimeAndFallbackSafelyWhenBlank() {
        assertEquals("صباح الخير", DailyTaskEngine.greetingForHour(7))
        assertEquals("مساء الخير", DailyTaskEngine.greetingForHour(15))

        val gradeRepo = MockGradeRepository()
        val blankTeacherVm = HomeViewModel(
            studentRepository = MockStudentRepository(gradeRepo, emptyList()),
            gradeRepository = gradeRepo,
            attendanceRepository = MockAttendanceRepository(),
            recitationRepository = MockRecitationRepository(),
            examRepository = MockExamRepository(),
            homeworkRepository = MockHomeworkRepository(),
            groupRepository = MockGroupRepository(),
            teacherRepository = MockTeacherRepository(Teacher(id = "t1", fullName = "", email = "")),
            paymentRepository = MockPaymentRepository(emptyList()),
            notificationEventRepository = MockNotificationEventRepository(),
            pinManager = null,
            outboxDaoProvider = { null },
            cairoDateProvider = { fixedDate },
            cairoTimeProvider = { fixedEvening }
        )
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("مساء الخير", blankTeacherVm.uiState.value.greetingText)
        assertTrue(blankTeacherVm.uiState.value.currentDate.contains("2026"))

        val alertsVm = emptyAlertsViewModel()
        composeTestRule.setContent {
            StudentManagerTheme {
                HomeScreen(
                    onNavigateToAddStudent = {},
                    onNavigateToStudents = {},
                    onNavigateToSearch = {},
                    viewModel = blankTeacherVm,
                    monitoringViewModel = alertsVm
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("مساء الخير، أستاذي الفاضل").assertIsDisplayed()
    }

    @Test
    fun dailyTasksEngine_zeroTasksDoesNotShowFakeHundredPercent() {
        val summary = DailyTaskEngine.buildDailyTasks(
            DailyTasksInput(
                todayGroups = emptyList(),
                followUpResult = DailyTaskEngine.calculateFollowUpStudents(
                    students = emptyList(),
                    attendance = emptyList(),
                    recitations = emptyList(),
                    exams = emptyList(),
                    homework = emptyList(),
                    today = fixedDate
                ),
                pendingRecitations = emptyList(),
                homework = emptyList(),
                activeStudentIds = emptySet(),
                studentNamesById = emptyMap(),
                monthlyPayments = emptyList(),
                isFinancialPinConfigured = false,
                openSystemAlertsCount = 0,
                failedOutboxCount = 0,
                isOnline = true
            )
        )

        assertFalse(summary.hasAnyTasks)
        assertFalse(summary.hasProgressToShow)
        assertEquals(0, summary.pendingTasksCount)
        assertEquals(0f, summary.completionProgress, 0.001f)
    }

    @Test
    fun dailyTasksEngine_computesTasksPriorityProgressAndRespectsHomeworkAndPaymentsRules() {
        val gradeRepo = MockGradeRepository()
        val g1 = Group("g1", teacher.id, "grade_prep_1", "مجموعة الصباح", active = true, startTime = "09:00", endTime = "10:30")
        val g2 = Group("g2", teacher.id, "grade_prep_1", "مجموعة المساء", active = true, startTime = "18:00", endTime = "19:30")
        val gCancelled = Group("g_cancel", teacher.id, "grade_prep_1", "مجموعة ملغاة", active = true, startTime = "11:00", endTime = "12:00")

        val students = listOf(
            Student("s1", "C1", "عمر خالد", "grade_prep_1", "0101", teacherId = teacher.id, groupId = "g1"),
            Student("s2", "C2", "منة طارق", "grade_prep_1", "0102", teacherId = teacher.id, groupId = "g2"),
            Student("s3", "C3", "محمود سامي", "grade_prep_1", "0103", teacherId = teacher.id, groupId = "g2"),
            Student("s_del", "C4", "طالب محذوف", "grade_prep_1", "0104", teacherId = teacher.id, groupId = "g1", deletedAt = "2026-09-01T00:00:00Z")
        )
        val groupDays = listOf(
            GroupDay(teacher.id, "g1", todayCanonical),
            GroupDay(teacher.id, "g2", todayCanonical),
            GroupDay(teacher.id, "g_cancel", todayCanonical)
        )
        val sessions = listOf(
            LessonSession(
                id = "sess_cancel",
                teacherId = teacher.id,
                groupId = "g_cancel",
                sessionDate = fixedDate.toString(),
                startTime = "11:00",
                endTime = "12:00",
                status = LessonSession.STATUS_CANCELLED
            )
        )
        // g1 is completed (s1 present), g2 has 1 of 2 recorded (IN_PROGRESS)
        val attendance = listOf(
            Attendance(attendanceId = "a1", studentId = "s1", teacherId = teacher.id, groupId = "g1", date = fixedDate.toString(), status = AttendanceStatus.PRESENT),
            Attendance(attendanceId = "a2", studentId = "s2", teacherId = teacher.id, groupId = "g2", date = fixedDate.toString(), status = AttendanceStatus.PRESENT)
        )
        val todayGroups = DailyTaskEngine.buildTodayGroups(
            teacherId = teacher.id,
            groups = listOf(g1, g2, gCancelled),
            groupDays = groupDays,
            lessonSessions = sessions,
            students = students,
            attendance = attendance,
            grades = emptyList(),
            today = fixedDate,
            nowTime = fixedMorning
        )

        // Cancelled group excluded
        assertEquals(2, todayGroups.size)
        val grp2 = todayGroups.first { it.id == "g2" }
        val grp1 = todayGroups.first { it.id == "g1" }
        assertEquals(TodayGroupAttendanceStatus.IN_PROGRESS, grp2.attendanceStatus)
        assertEquals(1, grp2.recordedCount)
        assertEquals(2, grp2.studentCount)
        assertEquals(TodayGroupAttendanceStatus.COMPLETED, grp1.attendanceStatus)

        // Homework: PENDING triggers review; NOT_COMPLETED only triggers follow-up if >=2; COMPLETED ignored
        val homeworks = listOf(
            Homework("hw1", "s2", teacher.id, fixedDate.toString(), "واجب الجبر", HomeworkStatus.PENDING),
            Homework("hw2", "s1", teacher.id, fixedDate.toString(), "واجب منتهي", HomeworkStatus.COMPLETED),
            Homework("hw3", "s3", teacher.id, fixedDate.toString(), "واجب فائت 1", HomeworkStatus.NOT_COMPLETED),
            Homework("hw4", "s_del", teacher.id, fixedDate.toString(), "واجب محذوف", HomeworkStatus.PENDING)
        )
        val pendingRecs = listOf(
            PendingRecitationNotificationDto("rec1", "ev1", "s1", "عمر خالد", "سورة النبأ", teacherApproved = false),
            PendingRecitationNotificationDto("rec2", "ev2", "s2", "منة طارق", "سورة الملك", teacherApproved = true)
        )
        val payments = listOf(
            LessonPayment("p1", "s1", teacher.id, fixedDate.year, fixedDate.monthValue, amount = 400.0, paidAmount = 0.0, isPaid = false),
            LessonPayment("p2", "s2", teacher.id, fixedDate.year, fixedDate.monthValue, amount = 400.0, paidAmount = 200.0, isPaid = false),
            LessonPayment("p3", "s3", teacher.id, fixedDate.year, fixedDate.monthValue, amount = 400.0, paidAmount = 400.0, isPaid = true)
        )
        val followUp = DailyTaskEngine.calculateFollowUpStudents(
            students = students,
            attendance = listOf(
                Attendance(attendanceId = "a_old1", studentId = "s3", teacherId = teacher.id, groupId = "g2", date = fixedDate.minusDays(2).toString(), status = AttendanceStatus.ABSENT),
                Attendance(attendanceId = "a_old2", studentId = "s3", teacherId = teacher.id, groupId = "g2", date = fixedDate.minusDays(5).toString(), status = AttendanceStatus.ABSENT)
            ),
            recitations = emptyList(),
            exams = emptyList(),
            homework = homeworks,
            today = fixedDate
        )
        // Student with 2 consecutive absences caught once
        assertEquals(1, followUp.totalCount)
        assertEquals("s3", followUp.displayedStudents.first().studentId)

        val summary = DailyTaskEngine.buildDailyTasks(
            DailyTasksInput(
                todayGroups = todayGroups,
                followUpResult = followUp,
                pendingRecitations = pendingRecs,
                homework = homeworks,
                activeStudentIds = setOf("s1", "s2", "s3"),
                studentNamesById = mapOf("s1" to "عمر خالد", "s2" to "منة طارق", "s3" to "محمود سامي"),
                monthlyPayments = payments,
                isFinancialPinConfigured = true,
                openSystemAlertsCount = 1,
                failedOutboxCount = 0,
                isOnline = true
            )
        )

        // Critical alert must come first
        assertEquals(DailyTaskCategory.SYSTEM_SYNC_ALERT, summary.tasks.first().category)
        assertEquals(DailyTaskPriority.CRITICAL, summary.tasks.first().priority)

        // Check individual tasks and financial privacy (no "400" or currency text leaked)
        val hwTask = summary.tasks.first { it.category == DailyTaskCategory.HOMEWORK_REVIEW }
        assertEquals(1, hwTask.count)
        assertEquals(HomeTaskDestination.StudentDetail("s2"), hwTask.destination)

        val recTask = summary.tasks.first { it.category == DailyTaskCategory.PENDING_RECITATION }
        assertEquals(1, recTask.count)
        assertEquals(HomeTaskDestination.StudentDetail("s1"), recTask.destination)

        val payTask = summary.tasks.first { it.category == DailyTaskCategory.MONTHLY_PAYMENTS }
        assertEquals(2, payTask.count)
        assertFalse("Financial amounts must never appear on Home", payTask.subtitle.contains("400"))
        assertTrue(payTask.subtitle.contains("رمز الخصوصية"))

        // 1 completed group out of (1 pending attendance + 1 alert + 1 rec + 1 hw + 1 followUp + 1 payment + 1 completed group = 7 steps)
        assertEquals(1, summary.completedStepsCount)
        assertEquals(7, summary.totalStepsCount)
        assertTrue(summary.completionProgress in 0.1f..0.2f)
    }

    @Test
    fun followUpRules_deduplicatePerStudentAndDoNotPenalizeMissingRecords() {
        val students = (1..7).map { idx ->
            Student("st_$idx", "S-$idx", "طالب $idx", "grade_prep_1", "010000000$idx", teacherId = teacher.id)
        }
        // st_1 hits BOTH Rule A (3 absences) and Rule E (low exam) -> must appear only ONCE!
        val attendance = listOf(
            Attendance(attendanceId = "a1", studentId = "st_1", teacherId = teacher.id, groupId = null, date = fixedDate.minusDays(1).toString(), status = AttendanceStatus.ABSENT),
            Attendance(attendanceId = "a2", studentId = "st_1", teacherId = teacher.id, groupId = null, date = fixedDate.minusDays(4).toString(), status = AttendanceStatus.ABSENT),
            Attendance(attendanceId = "a3", studentId = "st_1", teacherId = teacher.id, groupId = null, date = fixedDate.minusDays(8).toString(), status = AttendanceStatus.ABSENT)
        ) + (2..7).flatMap { idx ->
            listOf(
                Attendance(attendanceId = "ax_${idx}_1", studentId = "st_$idx", teacherId = teacher.id, groupId = null, date = fixedDate.minusDays(1).toString(), status = AttendanceStatus.ABSENT),
                Attendance(attendanceId = "ax_${idx}_2", studentId = "st_$idx", teacherId = teacher.id, groupId = null, date = fixedDate.minusDays(3).toString(), status = AttendanceStatus.ABSENT)
            )
        }
        val exams = listOf(
            Exam("ex1", "st_1", teacher.id, fixedDate.minusDays(2).toString(), "امتحان", score = 10.0, maxScore = 100.0)
        )
        // Student st_new has NO recitations/exams/attendance -> must NOT be added to follow-up!
        val newStudent = Student("st_new", "S-NEW", "طالب جديد", "grade_prep_1", "01099", teacherId = teacher.id)

        val result = DailyTaskEngine.calculateFollowUpStudents(
            students = students + newStudent,
            attendance = attendance,
            recitations = listOf(Recitation(recitationId = "r1", studentId = "st_new", teacherId = teacher.id, date = fixedDate.minusDays(1).toString(), title = "تسميع", content = "الجزء الثلاثون", score = 10.0, maxScore = 10.0)),
            exams = exams,
            homework = emptyList(),
            today = fixedDate,
            displayLimit = 5
        )

        assertEquals(7, result.totalCount)
        assertEquals(5, result.displayedStudents.size)
        assertEquals(1, result.displayedStudents.count { it.studentId == "st_1" })
        assertTrue(result.displayedStudents.none { it.studentId == "st_new" })
    }

    @Test
    fun ui_expandTasks_navigationCallbacks_andSystemAlertsRetryWorkEndToEnd() = runTest(testDispatcher) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setTransactionExecutor(Runnable::run)
            .setQueryExecutor(Runnable::run)
            .build()
        DatabaseProvider.setDatabase(db, context)
        SupabaseClientProvider.mockTeacherId = teacher.id
        AccountSessionManager.setActiveTeacherId(teacher.id)

        // Insert 1 failed outbox operation to verify connectivity + failed alert banner
        db.outboxDao().insertOperation(
            OutboxEntity(
                id = "op_fail_1",
                teacherId = teacher.id,
                entityType = "ATTENDANCE",
                entityId = "a_1",
                operationType = "UPSERT",
                payload = "{}",
                createdAt = System.currentTimeMillis(),
                status = "FAILED",
                retryCount = 3,
                lastError = "Network timeout"
            )
        )

        val gradeRepo = MockGradeRepository()
        val g1 = Group("g_due", teacher.id, "grade_prep_1", "مجموعة الصباح", active = true, startTime = "08:00", endTime = "09:30", location = "قاعة 1")
        val groupRepo = MockGroupRepository(
            initialGroups = listOf(g1),
            initialGroupDays = listOf(GroupDay(teacher.id, g1.id, todayCanonical))
        )
        val students = listOf(
            Student("s1", "101", "سارة أحمد", "grade_prep_1", "0101", teacherId = teacher.id, groupId = g1.id),
            Student("s2", "102", "يوسف علي", "grade_prep_1", "0102", teacherId = teacher.id, groupId = g1.id)
        )
        val studentRepo = MockStudentRepository(gradeRepo, students)
        val attendanceRepo = MockAttendanceRepository().apply {
            recordOrUpdateAttendance("s1", fixedDate.minusDays(1).toString(), AttendanceStatus.ABSENT)
            recordOrUpdateAttendance("s1", fixedDate.minusDays(3).toString(), AttendanceStatus.ABSENT)
        }
        val homeworkRepo = MockHomeworkRepository(
            listOf(Homework("hw1", "s2", teacher.id, fixedDate.toString(), "تمرين هندسة", HomeworkStatus.PENDING))
        )
        val paymentRepo = MockPaymentRepository(
            listOf(LessonPayment("p1", "s1", teacher.id, fixedDate.year, fixedDate.monthValue, amount = 350.0, paidAmount = 0.0, isPaid = false))
        )
        val notifRepo = MockNotificationEventRepository().apply {
            setPendingRecitations(
                listOf(PendingRecitationNotificationDto("r_p1", "ev_p1", "s1", "سارة أحمد", "تسميع البقرة", teacherApproved = false))
            )
        }
        val lessonRepo = LessonSessionRepository(
            databaseProvider = { db },
            remote = object : LessonSessionRemoteDataSource {
                override suspend fun fetchSessions(teacherId: String, fromDate: String, toDate: String) = emptyList<LessonSession>()
                override suspend fun upsertSession(session: LessonSession) = session
                override suspend fun deleteSession(teacherId: String, sessionId: String) = Unit
            },
            teacherIdProvider = { teacher.id },
            sessionChecker = { it == teacher.id },
            scheduleReminders = {}
        )

        var alertLoads = 0
        val alertsRepo = object : SystemMonitoringRepository {
            override suspend fun getOpenAlerts(): Result<List<SystemMonitoringAlert>> {
                alertLoads += 1
                return Result.success(
                    listOf(
                        SystemMonitoringAlert(
                            id = "alt_1",
                            teacherId = teacher.id,
                            alertType = "whatsapp_worker",
                            status = "OPEN",
                            message = "فشل إرسال إشعارات واتساب في الجلسة السابقة",
                            failureCount = 2
                        )
                    )
                )
            }
        }
        val monitoringVm = SystemMonitoringViewModel(repository = alertsRepo)
        val onlineFlow = MutableStateFlow(true)
        val pinManager = FinancialPrivacyPinManager(
            context = context,
            prefsName = "test_home_pin_prefs_${System.nanoTime()}",
            keyProvider = FinancialPrivacyPinManager.HmacKeyProvider {
                SecretKeySpec(ByteArray(32) { 7 }, "HmacSHA256")
            },
            teacherIdProvider = { teacher.id }
        )

        val homeVm = HomeViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            attendanceRepository = attendanceRepo,
            recitationRepository = MockRecitationRepository(),
            examRepository = MockExamRepository(),
            homeworkRepository = homeworkRepo,
            groupRepository = groupRepo,
            teacherRepository = MockTeacherRepository(teacher),
            paymentRepository = paymentRepo,
            notificationEventRepository = notifRepo,
            lessonSessionRepository = lessonRepo,
            pinManager = pinManager,
            outboxDaoProvider = { db.outboxDao() },
            isOnlineFlow = onlineFlow,
            cairoDateProvider = { fixedDate },
            cairoTimeProvider = { fixedMorning }
        )

        testDispatcher.scheduler.advanceUntilIdle()

        var navigatedFastAttGroup: String? = null
        var navigatedStudent: String? = null
        var navigatedPayments = false
        var navigatedStartLesson = false

        composeTestRule.setContent {
            StudentManagerTheme {
                HomeScreen(
                    onNavigateToAddStudent = {},
                    onNavigateToStudents = {},
                    onNavigateToSearch = {},
                    onNavigateToFastAttendance = { _, gid -> navigatedFastAttGroup = gid },
                    onNavigateToStartLesson = { navigatedStartLesson = true },
                    onNavigateToStudentDetail = { sid -> navigatedStudent = sid },
                    onNavigateToPayments = { navigatedPayments = true },
                    viewModel = homeVm,
                    monitoringViewModel = monitoringVm
                )
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 3_000) {
            homeVm.uiState.value.dailyTasksSummary.tasks.size >= 6
        }
        composeTestRule.waitForIdle()
        testDispatcher.scheduler.advanceUntilIdle()
        composeTestRule.waitForIdle()

        // 6 tasks generated -> Expand button must be displayed after scrolling to it
        composeTestRule.onNodeWithTag("system_monitoring_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_daily_tasks_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_tasks_progress_bar").assertIsDisplayed()
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("home_tasks_expand_btn"))
        composeTestRule.onNodeWithTag("home_tasks_expand_btn").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        // Click Monthly Payments task -> navigates to Payments route
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("daily_task_item_task_monthly_payments"))
        composeTestRule.onNodeWithTag("daily_task_item_task_monthly_payments").assertIsDisplayed().performClick()
        assertTrue(navigatedPayments)

        // Click Homework Review task -> navigates to StudentDetail("s2")
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("daily_task_item_task_homework_review"))
        composeTestRule.onNodeWithTag("daily_task_item_task_homework_review").assertIsDisplayed().performClick()
        assertEquals("s2", navigatedStudent)

        // Click Retry on system monitoring alert -> triggers alerts reload again
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("home_system_alert_retry_btn"))
        val loadsBeforeRetry = alertLoads
        composeTestRule.onNodeWithTag("home_system_alert_retry_btn").performClick()
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue(alertLoads > loadsBeforeRetry)

        // Hero Start Lesson CTA
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("home_primary_start_lesson_btn"))
        composeTestRule.onNodeWithTag("home_primary_start_lesson_btn").performClick()
        assertTrue(navigatedStartLesson)

        // Today Group card -> navigates to FastAttendance(g_due)
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("today_group_card_g_due"))
        composeTestRule.onNodeWithTag("today_group_card_g_due").performClick()
        assertEquals("g_due", navigatedFastAttGroup)

        // Scroll to Footer and assert real BuildConfig version + failed outbox state -> then go offline
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("home_connectivity_footer"))
        composeTestRule.onNodeWithTag("home_version_label").assertIsDisplayed()
        composeTestRule.onNodeWithText("مدار • v${BuildConfig.VERSION_NAME}").assertIsDisplayed()
        assertEquals(ConnectivityBadgeState.UNSYNCED_FAILED, homeVm.uiState.value.connectivityState)

        onlineFlow.value = false
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(ConnectivityBadgeState.OFFLINE, homeVm.uiState.value.connectivityState)

        db.close()
    }

    @Test
    fun ui_emptyState_hidesAlertsAndFollowUp_andShowsEmptyTasksAndGroups() = runTest(testDispatcher) {
        val gradeRepo = MockGradeRepository()
        val homeVm = HomeViewModel(
            studentRepository = MockStudentRepository(gradeRepo, emptyList()),
            gradeRepository = gradeRepo,
            attendanceRepository = MockAttendanceRepository(),
            recitationRepository = MockRecitationRepository(),
            examRepository = MockExamRepository(),
            homeworkRepository = MockHomeworkRepository(),
            groupRepository = MockGroupRepository(),
            teacherRepository = MockTeacherRepository(teacher),
            paymentRepository = MockPaymentRepository(emptyList()),
            notificationEventRepository = MockNotificationEventRepository(),
            pinManager = null,
            outboxDaoProvider = { null },
            cairoDateProvider = { fixedDate },
            cairoTimeProvider = { fixedMorning }
        )
        testDispatcher.scheduler.advanceUntilIdle()

        var openedCalendar = false
        var openedGroups = false

        composeTestRule.setContent {
            StudentManagerTheme {
                HomeScreen(
                    onNavigateToAddStudent = {},
                    onNavigateToStudents = {},
                    onNavigateToSearch = {},
                    onNavigateToGroups = { openedGroups = true },
                    onNavigateToCalendar = { openedCalendar = true },
                    viewModel = homeVm,
                    monitoringViewModel = emptyAlertsViewModel()
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("system_monitoring_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("home_follow_up_section").assertDoesNotExist()
        composeTestRule.onNodeWithTag("home_tasks_progress_bar").assertDoesNotExist()
        composeTestRule.onNodeWithTag("home_tasks_empty_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("ممتاز! لا توجد مهام عاجلة عليك الآن.").assertIsDisplayed()

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("home_groups_empty_card"))
        composeTestRule.onNodeWithTag("home_groups_empty_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_empty_calendar_btn").performClick()
        assertTrue(openedCalendar)
        composeTestRule.onNodeWithTag("home_empty_add_group_btn").performClick()
        assertTrue(openedGroups)
    }

    private fun emptyAlertsViewModel(): SystemMonitoringViewModel = SystemMonitoringViewModel(
        repository = object : SystemMonitoringRepository {
            override suspend fun getOpenAlerts(): Result<List<SystemMonitoringAlert>> =
                Result.success(emptyList())
        }
    )
}
