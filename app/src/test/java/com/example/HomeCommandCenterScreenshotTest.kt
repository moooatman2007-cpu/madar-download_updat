package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.core.model.Attendance
import com.example.core.model.AttendanceStatus
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.GroupDay
import com.example.core.model.GroupDayMapper
import com.example.core.model.Homework
import com.example.core.model.HomeworkStatus
import com.example.core.model.LessonCalendarEngine
import com.example.core.model.LessonPayment
import com.example.core.model.PendingRecitationNotificationDto
import com.example.core.model.Student
import com.example.core.model.SystemMonitoringAlert
import com.example.core.model.Teacher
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
import com.example.data.repository.ThemeMode
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeViewModel
import com.example.ui.monitoring.SystemMonitoringViewModel
import com.example.ui.navigation.BottomNavTab
import com.example.ui.navigation.MadarBottomNavigationBar
import com.example.ui.navigation.Screen
import com.example.ui.theme.StudentManagerTheme
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xhdpi", sdk = [36])
class HomeCommandCenterScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val fixedDate = LocalDate.of(2026, 9, 14)
    private val fixedMorning = LocalTime.of(10, 15)
    private val todayCanonical = GroupDayMapper.canonicalEnglishForCalendarDay(
        LessonCalendarEngine.dayOffsetForCalendar(fixedDate)
    )!!

    private fun buildRichHomeViewModel(emptyMode: Boolean = false): HomeViewModel {
        val teacher = Teacher(
            id = "t_screen_1",
            email = "teacher@madar.edu",
            fullName = "أحمد منصور",
            subject = "الرياضيات",
            centerName = "سنتر التميز",
            accountStatus = "active"
        )
        val gradeRepo = MockGradeRepository().apply {
            runBlocking { addGrade(Grade("grade_sec_1", "الأول الثانوي", displayOrder = 4)) }
        }
        if (emptyMode) {
            return HomeViewModel(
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
                isOnlineFlow = flowOf(true),
                cairoDateProvider = { fixedDate },
                cairoTimeProvider = { fixedMorning }
            )
        }

        val g1 = Group("g1", teacher.id, "grade_prep_1", "مجموعة التفوق - صباحي", active = true, startTime = "09:00", endTime = "10:30", location = "قاعة النور")
        val g2 = Group("g2", teacher.id, "grade_sec_1", "مجموعة الأوائل - مسائي", active = true, startTime = "16:30", endTime = "18:00", location = "القاعة الكبرى")
        val groupRepo = MockGroupRepository(
            initialGroups = listOf(g1, g2),
            initialGroupDays = listOf(
                GroupDay(teacher.id, g1.id, todayCanonical),
                GroupDay(teacher.id, g2.id, todayCanonical)
            )
        )
        val students = listOf(
            Student("st1", "M-101", "عمر خالد محمود", "grade_prep_1", "01011111111", teacherId = teacher.id, groupId = g1.id),
            Student("st2", "M-102", "سلمى طارق علي", "grade_prep_1", "01022222222", teacherId = teacher.id, groupId = g1.id),
            Student("st3", "M-103", "يوسف عماد حسن", "grade_sec_1", "01033333333", teacherId = teacher.id, groupId = g2.id),
            Student("st4", "M-104", "مريم سامي فؤاد", "grade_sec_1", "01044444444", teacherId = teacher.id, groupId = g2.id)
        )
        val attendanceRepo = MockAttendanceRepository().apply {
            runBlocking {
                // Today's attendance: g1 partially recorded (1 of 2), g2 completed (2 of 2)
                recordOrUpdateAttendance("st1", fixedDate.toString(), AttendanceStatus.PRESENT, groupId = g1.id)
                recordOrUpdateAttendance("st3", fixedDate.toString(), AttendanceStatus.PRESENT, groupId = g2.id)
                recordOrUpdateAttendance("st4", fixedDate.toString(), AttendanceStatus.ABSENT, groupId = g2.id)
                // Historical absences for follow-up
                recordOrUpdateAttendance("st2", fixedDate.minusDays(2).toString(), AttendanceStatus.ABSENT, groupId = g1.id)
                recordOrUpdateAttendance("st2", fixedDate.minusDays(4).toString(), AttendanceStatus.ABSENT, groupId = g1.id)
                recordOrUpdateAttendance("st2", fixedDate.minusDays(6).toString(), AttendanceStatus.ABSENT, groupId = g1.id)
            }
        }
        val hwRepo = MockHomeworkRepository(
            listOf(Homework("hw1", "st1", teacher.id, fixedDate.toString(), "مراجعة المعادلات الخطية", HomeworkStatus.PENDING))
        )
        val payRepo = MockPaymentRepository(
            listOf(LessonPayment("p1", "st2", teacher.id, fixedDate.year, fixedDate.monthValue, amount = 300.0, paidAmount = 0.0, isPaid = false))
        )
        val notifRepo = MockNotificationEventRepository().apply {
            setPendingRecitations(
                listOf(PendingRecitationNotificationDto("r1", "e1", "st3", "يوسف عماد حسن", "تسميع الدرس الأول", teacherApproved = false))
            )
        }

        return HomeViewModel(
            studentRepository = MockStudentRepository(gradeRepo, students),
            gradeRepository = gradeRepo,
            attendanceRepository = attendanceRepo,
            recitationRepository = MockRecitationRepository(),
            examRepository = MockExamRepository(),
            homeworkRepository = hwRepo,
            groupRepository = groupRepo,
            teacherRepository = MockTeacherRepository(teacher),
            paymentRepository = payRepo,
            notificationEventRepository = notifRepo,
            pinManager = null,
            outboxDaoProvider = { null },
            isOnlineFlow = flowOf(true),
            cairoDateProvider = { fixedDate },
            cairoTimeProvider = { fixedMorning }
        )
    }

    private fun buildMonitoringViewModel(withAlert: Boolean): SystemMonitoringViewModel = SystemMonitoringViewModel(
        repository = object : SystemMonitoringRepository {
            override suspend fun getOpenAlerts(): Result<List<SystemMonitoringAlert>> = Result.success(
                if (withAlert) {
                    listOf(
                        SystemMonitoringAlert(
                            id = "alert_1",
                            teacherId = "t_screen_1",
                            alertType = "whatsapp_worker",
                            status = "OPEN",
                            message = "يوجد تأخر في تسليم 3 إشعارات واتساب للأهالي.",
                            failureCount = 3
                        )
                    )
                } else {
                    emptyList()
                }
            )
        }
    )

    @Composable
    private fun HomeWithBottomNavScaffold(
        themeMode: ThemeMode,
        homeViewModel: HomeViewModel,
        monitoringViewModel: SystemMonitoringViewModel
    ) {
        StudentManagerTheme(themeMode = themeMode) {
            Scaffold(
                bottomBar = {
                    MadarBottomNavigationBar(
                        tabs = BottomNavTab.entries,
                        currentDestination = Screen.Home.route,
                        onTabSelected = {}
                    )
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                ) {
                    HomeScreen(
                        onNavigateToAddStudent = {},
                        onNavigateToStudents = {},
                        onNavigateToSearch = {},
                        viewModel = homeViewModel,
                        monitoringViewModel = monitoringViewModel
                    )
                }
            }
        }
    }

    @Test
    fun captureHomePopulated_light_360() {
        val vm = buildRichHomeViewModel(emptyMode = false)
        val mon = buildMonitoringViewModel(withAlert = true)
        composeTestRule.setContent { HomeWithBottomNavScaffold(ThemeMode.LIGHT, vm, mon) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_daily_tasks_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("madar_bottom_navigation_bar").assertIsDisplayed()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/home_populated_light_360.png")
    }

    @Test
    fun captureHomePopulated_dark_360() {
        val vm = buildRichHomeViewModel(emptyMode = false)
        val mon = buildMonitoringViewModel(withAlert = true)
        composeTestRule.setContent { HomeWithBottomNavScaffold(ThemeMode.DARK, vm, mon) }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/home_populated_dark_360.png")
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi", sdk = [36])
    fun captureHomePopulated_w320_rtlBoundsCheck() {
        val vm = buildRichHomeViewModel(emptyMode = false)
        val mon = buildMonitoringViewModel(withAlert = true)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1.15f)) {
                HomeWithBottomNavScaffold(ThemeMode.LIGHT, vm, mon)
            }
        }
        composeTestRule.waitForIdle()

        // Assert RTL order & non-overlap on narrow 320dp screen
        val headerBounds = composeTestRule.onNodeWithTag("home_teacher_header").getBoundsInRoot()
        val tasksBounds = composeTestRule.onNodeWithTag("home_daily_tasks_card").getBoundsInRoot()
        val navBounds = composeTestRule.onNodeWithTag("madar_bottom_navigation_bar").getBoundsInRoot()
        assertTrue(tasksBounds.top >= headerBounds.bottom - 1.dp)
        assertTrue(navBounds.top >= headerBounds.bottom)

        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/home_populated_w320.png")
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-xxhdpi", sdk = [36])
    fun captureHomePopulated_w412() {
        val vm = buildRichHomeViewModel(emptyMode = false)
        val mon = buildMonitoringViewModel(withAlert = false)
        composeTestRule.setContent { HomeWithBottomNavScaffold(ThemeMode.LIGHT, vm, mon) }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/home_populated_w412.png")
    }

    @Test
    fun captureHomeEmpty_light_360() {
        val vm = buildRichHomeViewModel(emptyMode = true)
        val mon = buildMonitoringViewModel(withAlert = false)
        composeTestRule.setContent { HomeWithBottomNavScaffold(ThemeMode.LIGHT, vm, mon) }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/home_empty_light_360.png")
    }

    @Test
    fun captureHomeEmpty_dark_360() {
        val vm = buildRichHomeViewModel(emptyMode = true)
        val mon = buildMonitoringViewModel(withAlert = false)
        composeTestRule.setContent { HomeWithBottomNavScaffold(ThemeMode.DARK, vm, mon) }
        composeTestRule.waitForIdle()
        composeTestRule.onRoot().captureRoboImage("src/test/screenshots/home_empty_dark_360.png")
    }
}
