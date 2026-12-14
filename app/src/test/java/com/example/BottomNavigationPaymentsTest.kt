package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.model.SystemMonitoringAlert
import com.example.core.model.Teacher
import com.example.data.repository.MockAttendanceRepository
import com.example.data.repository.MockExamRepository
import com.example.data.repository.MockGradeRepository
import com.example.data.repository.MockGroupRepository
import com.example.data.repository.MockHomeworkRepository
import com.example.data.repository.MockPaymentRepository
import com.example.data.repository.MockRecitationRepository
import com.example.data.repository.MockSettingsRepository
import com.example.data.repository.MockStudentRepository
import com.example.data.repository.MockTeacherRepository
import com.example.data.repository.SystemMonitoringRepository
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeViewModel
import com.example.ui.monitoring.SystemMonitoringViewModel
import com.example.ui.navigation.BottomNavTab
import com.example.ui.navigation.MadarBottomNavigationBar
import com.example.ui.navigation.Screen
import com.example.ui.navigation.isBottomNavTabSelected
import com.example.ui.payments.PaymentManagementScreen
import com.example.ui.payments.PaymentManagementViewModel
import com.example.ui.theme.StudentManagerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BottomNavigationPaymentsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun bottomNavTabs_hasSixItemsIncludingMessagesInExpectedRightToLeftOrder() {
        val tabs = BottomNavTab.entries
        assertEquals(6, tabs.size)
        assertEquals(
            listOf(
                BottomNavTab.HOME,
                BottomNavTab.STUDENTS,
                BottomNavTab.REPORTS,
                BottomNavTab.PAYMENTS,
                BottomNavTab.MESSAGES,
                BottomNavTab.MORE
            ),
            tabs
        )
        assertEquals(
            listOf("الرئيسية", "الطلاب", "التقارير", "التحصيلات", "الرسائل", "المزيد"),
            tabs.map { it.titleAr }
        )
        assertEquals(Screen.Payments.route, BottomNavTab.PAYMENTS.route)
        assertEquals(Screen.Messages.route, BottomNavTab.MESSAGES.route)
        assertTrue(isBottomNavTabSelected(BottomNavTab.MESSAGES, Screen.Messages.route))

        assertTrue(isBottomNavTabSelected(BottomNavTab.PAYMENTS, Screen.Payments.route))
        assertFalse(isBottomNavTabSelected(BottomNavTab.HOME, Screen.Payments.route))
        assertTrue(isBottomNavTabSelected(BottomNavTab.STUDENTS, "students?gradeId={gradeId}"))
    }

    @Test
    fun bottomNavigationBar_rendersSixEqualNonOverlappingTabsInRtlOnSmallScreen() {
        composeTestRule.setContent {
            StudentManagerTheme {
                CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1.3f)) {
                    Box(modifier = Modifier.width(320.dp)) {
                        MadarBottomNavigationBar(
                            tabs = BottomNavTab.entries,
                            currentDestination = Screen.Payments.route,
                            onTabSelected = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val homeNode = composeTestRule.onNodeWithTag("nav_tab_home").assertIsDisplayed()
        val studentsNode = composeTestRule.onNodeWithTag("nav_tab_students").assertIsDisplayed()
        val reportsNode = composeTestRule.onNodeWithTag("nav_tab_reports").assertIsDisplayed()
        val paymentsNode = composeTestRule.onNodeWithTag("nav_tab_payments").assertIsDisplayed().assertIsSelected()
        val messagesNode = composeTestRule.onNodeWithTag("nav_tab_messages").assertIsDisplayed()
        val moreNode = composeTestRule.onNodeWithTag("nav_tab_more").assertIsDisplayed()

        listOf("الرئيسية", "الطلاب", "التقارير", "التحصيلات", "الرسائل", "المزيد").forEach { label ->
            composeTestRule.onNodeWithText(label).assertIsDisplayed()
        }

        // In RTL, index 0 (الرئيسية) is on the far right and index 5 (المزيد) is on the far left
        val homeBounds = homeNode.getBoundsInRoot()
        val studentsBounds = studentsNode.getBoundsInRoot()
        val reportsBounds = reportsNode.getBoundsInRoot()
        val paymentsBounds = paymentsNode.getBoundsInRoot()
        val messagesBounds = messagesNode.getBoundsInRoot()
        val moreBounds = moreNode.getBoundsInRoot()

        assertTrue("Home must be to the right of Students in RTL", homeBounds.left >= studentsBounds.right - 0.5.dp)
        assertTrue("Students must be to the right of Reports in RTL", studentsBounds.left >= reportsBounds.right - 0.5.dp)
        assertTrue("Reports must be to the right of Payments in RTL", reportsBounds.left >= paymentsBounds.right - 0.5.dp)
        assertTrue("Payments must be to the right of Messages in RTL", paymentsBounds.left >= messagesBounds.right - 0.5.dp)
        assertTrue("Messages must be to the right of More in RTL", messagesBounds.left >= moreBounds.right - 0.5.dp)

        // All six items should share width equally
        val widths = listOf(homeBounds, studentsBounds, reportsBounds, paymentsBounds, messagesBounds, moreBounds)
            .map { (it.right - it.left).value }
        val minWidth = widths.min()
        val maxWidth = widths.max()
        assertTrue("All 6 tabs must be evenly distributed (widths=$widths)", maxWidth - minWidth <= 2f)
    }

    @Test
    fun homeScreen_removesPaymentsCardAndPreservesOtherQuickActions() {
        val homeViewModel = createTestHomeViewModel()
        val monitoringViewModel = SystemMonitoringViewModel(
            repository = object : SystemMonitoringRepository {
                override suspend fun getOpenAlerts(): Result<List<SystemMonitoringAlert>> =
                    Result.success(emptyList())
            }
        )

        composeTestRule.setContent {
            StudentManagerTheme {
                HomeScreen(
                    onNavigateToAddStudent = {},
                    onNavigateToStudents = {},
                    onNavigateToSearch = {},
                    viewModel = homeViewModel,
                    monitoringViewModel = monitoringViewModel
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("home_quick_payments_btn").assertDoesNotExist()
        composeTestRule.onNodeWithText("الحسابات والتحصيل").assertDoesNotExist()

        composeTestRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("home_quick_fast_attendance_btn"))
        composeTestRule.onNodeWithTag("home_quick_fast_attendance_btn").assertIsDisplayed()

        composeTestRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("home_quick_add_student_btn"))
        composeTestRule.onNodeWithTag("home_quick_add_student_btn").assertIsDisplayed()

        composeTestRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("home_quick_groups_btn"))
        composeTestRule.onNodeWithTag("home_quick_groups_btn").assertIsDisplayed()

        composeTestRule.onNode(hasScrollAction())
            .performScrollToNode(hasTestTag("home_quick_calendar_btn"))
        composeTestRule.onNodeWithTag("home_quick_calendar_btn").assertIsDisplayed()

        composeTestRule.onNodeWithTag("home_quick_payments_btn").assertDoesNotExist()
        composeTestRule.onNodeWithText("الحسابات والتحصيل").assertDoesNotExist()
    }

    @Test
    fun navigation_switchesAcrossAllSixTabs_includingMessagesAndPayments() {
        val homeViewModel = createTestHomeViewModel()
        val monitoringViewModel = SystemMonitoringViewModel(
            repository = object : SystemMonitoringRepository {
                override suspend fun getOpenAlerts(): Result<List<SystemMonitoringAlert>> =
                    Result.success(emptyList())
            }
        )
        val paymentViewModel = createTestPaymentViewModel()
        var activeRoute: String? = null

        composeTestRule.setContent {
            StudentManagerTheme {
                val navController = rememberNavController()
                val backStackEntry by navController.currentBackStackEntryAsState()
                val currentDestination = backStackEntry?.destination?.route
                activeRoute = currentDestination

                Scaffold(
                    bottomBar = {
                        MadarBottomNavigationBar(
                            tabs = BottomNavTab.entries,
                            currentDestination = currentDestination,
                            onTabSelected = { tab ->
                                if (currentDestination == tab.route) return@MadarBottomNavigationBar
                                val hasHomeInBackStack = runCatching {
                                    navController.getBackStackEntry(Screen.Home.route)
                                }.isSuccess
                                navController.navigate(tab.route) {
                                    if (hasHomeInBackStack) {
                                        popUpTo(Screen.Home.route) { saveState = true }
                                    } else {
                                        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        )
                    }
                ) { innerPadding ->
                    NavHost(
                        navController = navController,
                        startDestination = Screen.Home.route,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .consumeWindowInsets(innerPadding)
                    ) {
                        composable(Screen.Home.route) {
                            HomeScreen(
                                onNavigateToAddStudent = {},
                                onNavigateToStudents = {},
                                onNavigateToSearch = {},
                                viewModel = homeViewModel,
                                monitoringViewModel = monitoringViewModel
                            )
                        }
                        composable("students") {
                            Box(Modifier.fillMaxSize().testTag("stub_students_screen")) {
                                Text("شاشة الطلاب")
                            }
                        }
                        composable(Screen.Reports.route) {
                            Box(Modifier.fillMaxSize().testTag("stub_reports_screen")) {
                                Text("شاشة التقارير")
                            }
                        }
                        composable(Screen.Payments.route) {
                            PaymentManagementScreen(
                                onNavigateBack = {
                                    if (!navController.popBackStack()) {
                                        navController.navigate(Screen.Home.route) {
                                            launchSingleTop = true
                                        }
                                    }
                                },
                                viewModel = paymentViewModel
                            )
                        }
                        composable(Screen.Messages.route) {
                            Box(Modifier.fillMaxSize().testTag("stub_messages_screen")) {
                                Text("صندوق الرسائل")
                            }
                        }
                        composable(Screen.More.route) {
                            Box(Modifier.fillMaxSize().testTag("stub_more_screen")) {
                                Text("شاشة المزيد")
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(Screen.Home.route, activeRoute)
        composeTestRule.onNodeWithTag("nav_tab_home").assertIsSelected()

        // Switch to Students
        composeTestRule.onNodeWithTag("nav_tab_students").performClick()
        composeTestRule.waitForIdle()
        assertEquals("students", activeRoute)
        composeTestRule.onNodeWithTag("stub_students_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_tab_students").assertIsSelected()

        // Switch to Reports
        composeTestRule.onNodeWithTag("nav_tab_reports").performClick()
        composeTestRule.waitForIdle()
        assertEquals(Screen.Reports.route, activeRoute)
        composeTestRule.onNodeWithTag("stub_reports_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_tab_reports").assertIsSelected()

        // Switch to Payments (التحصيلات) -> opens existing PaymentManagementScreen
        composeTestRule.onNodeWithTag("nav_tab_payments").performClick()
        composeTestRule.waitForIdle()
        assertEquals(Screen.Payments.route, activeRoute)
        composeTestRule.onNodeWithTag("nav_tab_payments").assertIsSelected()
        composeTestRule.onNodeWithText("الحسابات والتحصيل").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payments_tab_overview").assertIsDisplayed()
        composeTestRule.onNodeWithTag("payments_tab_students").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("payments_students_list")
            .performScrollToNode(hasTestTag("payments_overdue_filter"))
        composeTestRule.onNodeWithTag("payments_overdue_filter").assertIsDisplayed()

        // Switch to Messages
        composeTestRule.onNodeWithTag("nav_tab_messages").performClick()
        composeTestRule.waitForIdle()
        assertEquals(Screen.Messages.route, activeRoute)
        composeTestRule.onNodeWithTag("stub_messages_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_tab_messages").assertIsSelected()

        // Switch to More
        composeTestRule.onNodeWithTag("nav_tab_more").performClick()
        composeTestRule.waitForIdle()
        assertEquals(Screen.More.route, activeRoute)
        composeTestRule.onNodeWithTag("stub_more_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_tab_more").assertIsSelected()

        // Return to Payments, then tap Back button -> returns to Home cleanly
        composeTestRule.onNodeWithTag("nav_tab_payments").performClick()
        composeTestRule.waitForIdle()
        assertEquals(Screen.Payments.route, activeRoute)

        composeTestRule.onNodeWithContentDescription("رجوع").performClick()
        composeTestRule.waitForIdle()
        assertEquals(Screen.Home.route, activeRoute)
        composeTestRule.onNodeWithTag("nav_tab_home").assertIsSelected()
        composeTestRule.onNodeWithTag("home_screen").assertIsDisplayed()
    }

    private fun createTestHomeViewModel(): HomeViewModel {
        val gradeRepo = MockGradeRepository()
        val studentRepo = MockStudentRepository(gradeRepository = gradeRepo)
        return HomeViewModel(
            studentRepository = studentRepo,
            gradeRepository = gradeRepo,
            attendanceRepository = MockAttendanceRepository(),
            recitationRepository = MockRecitationRepository(),
            examRepository = MockExamRepository(),
            homeworkRepository = MockHomeworkRepository(),
            groupRepository = MockGroupRepository(),
            teacherRepository = MockTeacherRepository(
                Teacher(id = "t_test", fullName = "محمد", accountStatus = "active")
            )
        )
    }

    private fun createTestPaymentViewModel(): PaymentManagementViewModel {
        val gradeRepo = MockGradeRepository()
        return PaymentManagementViewModel(
            studentRepository = MockStudentRepository(gradeRepository = gradeRepo),
            gradeRepository = gradeRepo,
            groupRepository = MockGroupRepository(),
            paymentRepository = MockPaymentRepository(),
            settingsRepository = MockSettingsRepository(),
            teacherRepository = MockTeacherRepository(
                Teacher(id = "t_test", fullName = "محمد", accountStatus = "active")
            )
        )
    }
}
