package com.example.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import android.content.Intent
import com.example.data.SupabaseClientProvider
import com.example.data.auth.AccountSessionManager
import com.example.data.sync.OutboxSyncScheduler
import com.example.data.repository.RepositoryProvider
import com.example.notifications.MadarPushTokenManager
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.StatusScreen
import com.example.ui.auth.SupabaseConfigErrorScreen
import com.example.ui.diagnostics.ConnectionDiagnosticsScreen
import com.example.util.isOfflineOrNetworkError
import com.example.ui.add_edit_student.AddEditStudentScreen
import com.example.ui.home.HomeScreen
import com.example.ui.home.rememberHomePalette
import com.example.ui.more.MoreScreen
import com.example.ui.profile.TeacherProfileScreen
import com.example.ui.reports.ReportsScreen
import com.example.ui.student_detail.StudentDetailScreen
import com.example.ui.students.StudentListScreen
import com.example.ui.students.StudentBarcodesScreen
import com.example.ui.attendance.FastAttendanceScreen
import com.example.ui.start_lesson.StartLessonScreen
import com.example.ui.groups.GroupsScreen
import com.example.ui.groups.GroupAssessmentScreen
import com.example.ui.calendar.LessonCalendarScreen
import com.example.ui.payments.SmartPaymentsScreen
import com.example.ui.grades.GradesScreen
import com.example.ui.subscription.SubscriptionPlansScreen
import com.example.ui.messaging.TeacherMessageThreadScreen
import com.example.ui.messaging.TeacherMessagingListScreen
import com.example.ui.messaging.TeacherMessagingViewModel
import com.example.ui.messaging.TeacherChatGroupsScreen
import com.example.ui.messaging.TeacherChatGroupThreadScreen
import com.example.util.isAuthOrForbiddenError
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus

@Composable
fun MainAppNavigation(
    navController: NavHostController = rememberNavController(),
    incomingNotificationIntents: Flow<Intent> = emptyFlow(),
) {
    var configCheckTick by remember { mutableStateOf(0) }
    val configValidation = remember(configCheckTick) {
        SupabaseClientProvider.validateConfig()
    }
    if (!configValidation.isValid) {
        SupabaseConfigErrorScreen(
            validation = configValidation,
            onRetry = { configCheckTick++ }
        )
        return
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination?.route
    val teacherMessagingViewModel: TeacherMessagingViewModel = viewModel()

    val localOfflineSession = remember { AccountSessionManager.getRestorableLocalSession() }
    var sessionStatus by remember { mutableStateOf<SessionStatus>(SessionStatus.Initializing) }
    LaunchedEffect(Unit) {
        val statusFlow = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            SupabaseClientProvider.client.auth.sessionStatus
        }
        statusFlow.collect { status ->
            sessionStatus = status
        }
    }

    LaunchedEffect(navController, incomingNotificationIntents) {
        incomingNotificationIntents.collect { incoming ->
            val uri = incoming.data ?: return@collect
            if (uri.scheme != "madar" || uri.host != "teacher") return@collect
            val destination = uri.pathSegments.firstOrNull()
            if (destination !in setOf("messages", "lessons")) return@collect

            val authStatus = snapshotFlow { sessionStatus }.first {
                it is SessionStatus.Authenticated || it is SessionStatus.NotAuthenticated
            }
            if (authStatus !is SessionStatus.Authenticated) return@collect

            val readyRoute = snapshotFlow { currentDestination }.first {
                it == Screen.Home.route || it?.startsWith("status/") == true
            }
            if (readyRoute != Screen.Home.route) return@collect

            val target = when (destination) {
                "lessons" -> Screen.LessonCalendar.route
                "messages" -> {
                    val threadId = uri.pathSegments.getOrNull(1)
                        ?.takeIf { it.matches(Regex("^[0-9a-fA-F-]{36}$")) }
                    threadId?.let(Screen.MessageThread::createRoute) ?: Screen.Messages.route
                }
                else -> return@collect
            }
            navController.navigate(target) { launchSingleTop = true }
        }
    }

    LaunchedEffect(sessionStatus) {
        if (sessionStatus is SessionStatus.NotAuthenticated) {
            val isSignOut = (sessionStatus as SessionStatus.NotAuthenticated).isSignOut
            val hasRestorableLocal = AccountSessionManager.getRestorableLocalSession() != null
            if (isSignOut || !hasRestorableLocal) {
                teacherMessagingViewModel.clearSession()
            }
        }
    }

    LaunchedEffect(Unit) {
        com.example.data.auth.AuthFeedbackBus.events.collect { event ->
            if (event is com.example.data.auth.AuthFeedbackEvent.PasswordRecovery) {
                navController.navigate(Screen.ResetPassword.route) {
                    popUpTo(Screen.Auth.route) { inclusive = false }
                    launchSingleTop = true
                }
            }
        }
    }

    LaunchedEffect(sessionStatus) {
        when (sessionStatus) {
            is SessionStatus.RefreshFailure -> {
                // Keep the user inside their verified local offline session on token refresh errors
                // caused by offline mode, DNS failures, or temporary server unavailability.
                return@LaunchedEffect
            }
            is SessionStatus.NotAuthenticated -> {
                val isSignOut = (sessionStatus as SessionStatus.NotAuthenticated).isSignOut
                val restorableLocal = AccountSessionManager.getRestorableLocalSession()
                if (!isSignOut && restorableLocal != null) {
                    // Offline cold start with a valid encrypted local snapshot: preserve local access.
                    AccountSessionManager.setActiveTeacherId(restorableLocal.teacherId)
                    return@LaunchedEffect
                }
                // First: stop sync and reset in-memory state. Local data/outbox are intentionally KEPT
                // (they are tenant-scoped and will sync after the same teacher signs in again).
                AccountSessionManager.onSessionTerminated()
                // Second: ONLY after teardown completes, navigate to Auth
                if (currentDestination != null && currentDestination != Screen.Auth.route && currentDestination != Screen.ResetPassword.route) {
                    navController.navigate(Screen.Auth.route) {
                        popUpTo(0) { inclusive = true }
                    }
                }
            }
            is SessionStatus.Authenticated -> {
                if (currentDestination == Screen.ResetPassword.route) {
                    // In password recovery mode, user is entering new password on ResetPasswordScreen.
                    // Do NOT redirect away to Home or StatusScreen.
                    return@LaunchedEffect
                }
                val user = try { SupabaseClientProvider.client.auth.currentUserOrNull() } catch (_: Exception) { null }
                if (user != null) {
                    val cachedLocal = AccountSessionManager.getRestorableLocalSession()
                    val cachedStatus = cachedLocal?.takeIf { it.teacherId == user.id }?.accountStatus
                    AccountSessionManager.setActiveTeacherId(user.id)
                    if (cachedStatus == "active" && (currentDestination == null || currentDestination == Screen.Auth.route)) {
                        navController.navigate(Screen.Home.route) {
                            popUpTo(Screen.Auth.route) { inclusive = true }
                        }
                    }
                    MadarPushTokenManager.scheduleSyncForCurrentSession()
                    OutboxSyncScheduler.reconcilePendingOperations(user.id)
                    try {
                        val teacher = RepositoryProvider.teacherRepository.fetchCurrentTeacher()
                        val status = teacher?.accountStatus ?: "pending"
                        AccountSessionManager.persistVerifiedSession(
                            teacherId = user.id,
                            email = user.email,
                            accountStatus = status
                        )
                        if (status != "active") {
                            if (currentDestination == null || !currentDestination.startsWith("status/")) {
                                navController.navigate("status/$status") {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                        } else {
                            if (currentDestination == null || currentDestination == Screen.Auth.route) {
                                navController.navigate(Screen.Home.route) {
                                    popUpTo(Screen.Auth.route) { inclusive = true }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        if (e.isAuthOrForbiddenError()) {
                            AccountSessionManager.onSessionTerminated()
                            navController.navigate(Screen.Auth.route) {
                                popUpTo(0) { inclusive = true }
                            }
                        } else if (!e.isOfflineOrNetworkError() && (currentDestination == null || currentDestination == Screen.Auth.route)) {
                            navController.navigate("status/pending") {
                                popUpTo(0) { inclusive = true }
                            }
                        }
                    }
                }
            }
            else -> Unit
        }
    }

    // Show the full-screen loader only until the session is first resolved when no local offline
    // session snapshot exists. Removing the NavHost later would dispose screens and drop results.
    var hasInitialized by remember { mutableStateOf(localOfflineSession != null) }
    if (sessionStatus !is SessionStatus.Initializing) hasInitialized = true

    if (!hasInitialized) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("app_initializing_indicator")
            )
        }
        return
    }

    val bottomTabs = BottomNavTab.entries

    val isTopLevelDestination = currentDestination in listOf(
        Screen.Home.route,
        "students",
        "students?gradeId={gradeId}",
        Screen.Reports.route,
        Screen.Payments.route,
        Screen.Messages.route,
        Screen.More.route
    )

    Scaffold(
        bottomBar = {
            if (isTopLevelDestination) {
                MadarBottomNavigationBar(
                    tabs = bottomTabs,
                    currentDestination = currentDestination,
                    onTabSelected = { tab ->
                        if (currentDestination == tab.route) return@MadarBottomNavigationBar
                        val hasHomeInBackStack = runCatching {
                            navController.getBackStackEntry(Screen.Home.route)
                        }.isSuccess
                        navController.navigate(tab.route) {
                            if (hasHomeInBackStack) {
                                popUpTo(Screen.Home.route) {
                                    saveState = true
                                }
                            } else {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        val initialStartRoute = remember {
            when {
                localOfflineSession != null && !localOfflineSession.isExplicitlyLoggedOut -> {
                    AccountSessionManager.setActiveTeacherId(localOfflineSession.teacherId)
                    if (localOfflineSession.accountStatus == "active") {
                        Screen.Home.route
                    } else {
                        "status/${localOfflineSession.accountStatus}"
                    }
                }
                else -> Screen.Auth.route
            }
        }

        NavHost(
            navController = navController,
            startDestination = initialStartRoute,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
            enterTransition = { fadeIn(animationSpec = tween(200)) },
            exitTransition = { fadeOut(animationSpec = tween(200)) }
        ) {
            // Auth Destination
            composable(Screen.Auth.route) {
                AuthScreen(
                    onLoginSuccess = {
                        navController.navigate(Screen.Home.route) {
                            popUpTo(Screen.Auth.route) { inclusive = true }
                        }
                    },
                    onAccountRestricted = { status ->
                        navController.navigate("status/$status") {
                            popUpTo(Screen.Auth.route) { inclusive = true }
                        }
                    }
                )
            }
            
            // Status Screen
            composable("status/{status}") { backStackEntry ->
                val status = backStackEntry.arguments?.getString("status") ?: "pending"
                val scope = rememberCoroutineScope()
                var isCheckingStatus by remember(status) { mutableStateOf(false) }
                var statusCheckMessage by remember(status) { mutableStateOf<String?>(null) }
                StatusScreen(
                    status = status,
                    onLogout = {
                        scope.launch {
                            AccountSessionManager.logout()
                            navController.navigate(Screen.Auth.route) {
                                popUpTo(0) { inclusive = true }
                            }
                        }
                    },
                    onCheckStatus = {
                        if (!isCheckingStatus) {
                            scope.launch {
                                isCheckingStatus = true
                                statusCheckMessage = null
                                try {
                                    val teacher = RepositoryProvider.teacherRepository.fetchCurrentTeacher()
                                    when {
                                        teacher == null -> {
                                            statusCheckMessage = "انتهت الجلسة الحالية، يرجى تسجيل الدخول مرة أخرى."
                                        }
                                        teacher.accountStatus.equals("active", ignoreCase = true) -> {
                                            navController.navigate(Screen.Home.route) {
                                                popUpTo(0) { inclusive = true }
                                            }
                                        }
                                        teacher.accountStatus.equals("pending", ignoreCase = true) -> {
                                            statusCheckMessage = "حسابك لا يزال قيد المراجعة ولم تتم الموافقة عليه بعد."
                                        }
                                        teacher.accountStatus.equals("suspended", ignoreCase = true) -> {
                                            if (status != "suspended") {
                                                navController.navigate("status/suspended") {
                                                    popUpTo(0) { inclusive = true }
                                                }
                                            } else {
                                                statusCheckMessage = "الحساب لا يزال موقوفاً من قِبل إدارة مدار."
                                            }
                                        }
                                        teacher.accountStatus.equals("rejected", ignoreCase = true) -> {
                                            if (status != "rejected") {
                                                navController.navigate("status/rejected") {
                                                    popUpTo(0) { inclusive = true }
                                                }
                                            } else {
                                                statusCheckMessage = "لم تتم الموافقة على تفعيل الحساب."
                                            }
                                        }
                                        else -> {
                                            statusCheckMessage = "حالة الحساب الحالية: ${teacher.accountStatus}"
                                        }
                                    }
                                } catch (e: Exception) {
                                    if (e is kotlinx.coroutines.CancellationException) throw e
                                    if (e.isAuthOrForbiddenError()) {
                                        AccountSessionManager.onSessionTerminated()
                                        navController.navigate(Screen.Auth.route) {
                                            popUpTo(0) { inclusive = true }
                                        }
                                    } else {
                                        statusCheckMessage = "تعذر التحقق من حالة الحساب. يرجى التأكد من الاتصال بالإنترنت."
                                    }
                                } finally {
                                    isCheckingStatus = false
                                }
                            }
                        }
                    },
                    isCheckingStatus = isCheckingStatus,
                    statusCheckMessage = statusCheckMessage
                )
            }

            // Reset Password Screen
            composable(Screen.ResetPassword.route) {
                com.example.ui.auth.ResetPasswordScreen(
                    onSuccess = {
                        navController.navigate(Screen.Auth.route) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    onBackToLogin = {
                        navController.navigate(Screen.Auth.route) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                )
            }

            // Home Destination
            composable(Screen.Home.route) {
                HomeScreen(
                    onNavigateToAddStudent = { gradeId ->
                        navController.navigate(Screen.AddStudent.createRoute(gradeId))
                    },
                    onNavigateToStudents = { gradeId ->
                        navController.navigate(Screen.Students.createRoute(gradeId))
                    },
                    onNavigateToSearch = {
                        navController.navigate(Screen.Students.createRoute(null))
                    },
                    onNavigateToReports = {
                        navController.navigate(Screen.Reports.route)
                    },
                    onNavigateToFastAttendance = { gradeId, groupId ->
                        navController.navigate(Screen.FastAttendance.createRoute(gradeId, groupId))
                    },
                    onNavigateToBarcodes = {
                        navController.navigate(Screen.StudentBarcodes.route)
                    },
                    onNavigateToStartLesson = {
                        navController.navigate(Screen.StartLesson.route)
                    },
                    onNavigateToStudentDetail = { studentId ->
                        navController.navigate(Screen.StudentDetail.createRoute(studentId))
                    },
                    onNavigateToGroups = {
                        navController.navigate(Screen.Groups.route)
                    },
                    onNavigateToCalendar = {
                        navController.navigate(Screen.LessonCalendar.route)
                    },
                    onNavigateToPayments = {
                        val hasHomeInBackStack = runCatching {
                            navController.getBackStackEntry(Screen.Home.route)
                        }.isSuccess
                        navController.navigate(Screen.Payments.route) {
                            if (hasHomeInBackStack) {
                                popUpTo(Screen.Home.route) {
                                    saveState = true
                                }
                            } else {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }

            // Lesson Calendar Destination
            composable(Screen.LessonCalendar.route) {
                LessonCalendarScreen(
                    onNavigateBack = { navController.popBackStack() },
                    onRecordAttendance = { groupId, sessionDate ->
                        navController.navigate(Screen.FastAttendance.createRoute(null, groupId, sessionDate = sessionDate))
                    },
                    onNavigateToGroups = {
                        navController.navigate(Screen.Groups.route)
                    },
                    onOpenGroupDetails = { groupId ->
                        navController.navigate(Screen.GroupDetails.createRoute(groupId))
                    },
                    onOpenGroupAssessments = { groupId ->
                        navController.navigate(Screen.GroupAssessments.createRoute(groupId))
                    }
                )
            }

            composable(Screen.Payments.route) {
                SmartPaymentsScreen(
                    onNavigateBack = {
                        if (!navController.popBackStack()) {
                            navController.navigate(Screen.Home.route) {
                                launchSingleTop = true
                            }
                        }
                    }
                )
            }

            // Students Destination
            composable(
                route = Screen.Students.route,
                arguments = listOf(
                    navArgument("gradeId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                )
            ) { backStackEntry ->
                val gradeIdArg = backStackEntry.arguments?.getString("gradeId")
                StudentListScreen(
                    gradeIdArg = gradeIdArg,
                    onNavigateToStudentDetail = { studentId ->
                        navController.navigate(Screen.StudentDetail.createRoute(studentId))
                    },
                    onNavigateToAddStudent = { gradeId ->
                        navController.navigate(Screen.AddStudent.createRoute(gradeId))
                    },
                    onNavigateToFastAttendance = { gradeId ->
                        navController.navigate(Screen.FastAttendance.createRoute(gradeId))
                    },
                    onNavigateToBarcodes = {
                        navController.navigate(Screen.StudentBarcodes.route)
                    }
                )
            }

            // Fast Attendance Destination
            composable(
                route = Screen.FastAttendance.route,
                arguments = listOf(
                    navArgument("gradeId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("groupId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("groupName") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("sessionDate") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                ),
                enterTransition = {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Up,
                        animationSpec = tween(300)
                    )
                },
                exitTransition = {
                    slideOutOfContainer(
                        AnimatedContentTransitionScope.SlideDirection.Down,
                        animationSpec = tween(300)
                    )
                }
            ) { backStackEntry ->
                val gradeIdArg = backStackEntry.arguments?.getString("gradeId")
                val groupIdArg = backStackEntry.arguments?.getString("groupId")
                val sessionDateArg = backStackEntry.arguments?.getString("sessionDate")
                val rawGroupName = backStackEntry.arguments?.getString("groupName")
                val groupNameArg = rawGroupName?.let {
                    try { java.net.URLDecoder.decode(it, "UTF-8") } catch (_: Exception) { it }
                }
                FastAttendanceScreen(
                    gradeIdArg = gradeIdArg,
                    groupIdArg = groupIdArg,
                    groupNameArg = groupNameArg,
                    sessionDateArg = sessionDateArg,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Start Lesson Destination
            composable(Screen.StartLesson.route) {
                StartLessonScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Student Barcodes Destination
            composable(Screen.StudentBarcodes.route) {
                StudentBarcodesScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Reports Destination
            composable(Screen.Reports.route) {
                ReportsScreen(
                    onNavigateToStudentDetail = { studentId ->
                        navController.navigate(Screen.StudentDetail.createRoute(studentId))
                    }
                )
            }

            // More / Settings Destination
            composable(Screen.More.route) {
                MoreScreen(
                    onNavigateToProfile = {
                        navController.navigate(Screen.TeacherProfile.route)
                    },
                    onLogoutSuccess = {
                        navController.navigate(Screen.Auth.route) {
                            popUpTo(0) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                    onNavigateToGroups = {
                        navController.navigate(Screen.Groups.route)
                    },
                    onNavigateToGrades = {
                        navController.navigate(Screen.Grades.route)
                    },
                    onNavigateToSubscriptions = {
                        navController.navigate(Screen.SubscriptionPlans.route)
                    },
                    onNavigateToMessages = {
                        navController.navigate(Screen.Messages.route)
                    },
                    onNavigateToDiagnostics = {
                        navController.navigate(Screen.ConnectionDiagnostics.route)
                    }
                )
            }

            // Connection Diagnostics Destination
            composable(Screen.ConnectionDiagnostics.route) {
                ConnectionDiagnosticsScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Teacher Family Messages
            composable(Screen.Messages.route) {
                TeacherMessagingListScreen(
                    onOpenThread = { threadId ->
                        navController.navigate(Screen.MessageThread.createRoute(threadId))
                    },
                    onBack = { navController.popBackStack() },
                    onOpenGroups = { navController.navigate(Screen.ChatGroups.route) },
                    viewModel = teacherMessagingViewModel,
                )
            }

            composable(Screen.ChatGroups.route) {
                TeacherChatGroupsScreen(
                    onOpenGroup = { groupId -> navController.navigate(Screen.ChatGroupThread.createRoute(groupId)) },
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Screen.ChatGroupThread.route,
                arguments = listOf(navArgument("groupId") { type = NavType.StringType }),
            ) { entry ->
                TeacherChatGroupThreadScreen(
                    groupId = entry.arguments?.getString("groupId").orEmpty(),
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = Screen.MessageThread.route,
                arguments = listOf(navArgument("threadId") { type = NavType.StringType }),
            ) { entry ->
                val threadId = entry.arguments?.getString("threadId").orEmpty()
                TeacherMessageThreadScreen(
                    threadId = threadId,
                    onBack = { navController.popBackStack() },
                    viewModel = teacherMessagingViewModel,
                )
            }

            // Subscription Plans Destination
            composable(Screen.SubscriptionPlans.route) {
                SubscriptionPlansScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Grades Destination
            composable(Screen.Grades.route) {
                GradesScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Groups Destination
            composable(Screen.Groups.route) {
                GroupsScreen(
                    onNavigateBack = { navController.popBackStack() },
                    onStartAttendance = { groupId, groupName ->
                        navController.navigate(Screen.FastAttendance.createRoute(null, groupId, groupName))
                    },
                    onManageAssessments = { groupId ->
                        navController.navigate(Screen.GroupAssessments.createRoute(groupId))
                    },
                    onNavigateToStudentDetail = { studentId ->
                        navController.navigate(Screen.StudentDetail.createRoute(studentId))
                    }
                )
            }

            composable(
                route = Screen.GroupDetails.route,
                arguments = listOf(navArgument("groupId") { type = NavType.StringType })
            ) { backStackEntry ->
                val groupId = backStackEntry.arguments?.getString("groupId")
                GroupsScreen(
                    onNavigateBack = { navController.popBackStack() },
                    onStartAttendance = { groupIdArg, groupName ->
                        navController.navigate(Screen.FastAttendance.createRoute(null, groupIdArg, groupName))
                    },
                    onManageAssessments = { groupIdArg ->
                        navController.navigate(Screen.GroupAssessments.createRoute(groupIdArg))
                    },
                    onNavigateToStudentDetail = { studentId ->
                        navController.navigate(Screen.StudentDetail.createRoute(studentId))
                    },
                    initialGroupIdForDetails = groupId
                )
            }

            composable(
                route = Screen.GroupAssessments.route,
                arguments = listOf(navArgument("groupId") { type = NavType.StringType })
            ) { backStackEntry ->
                GroupAssessmentScreen(
                    groupId = backStackEntry.arguments?.getString("groupId").orEmpty(),
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Teacher Profile Destination
            composable(Screen.TeacherProfile.route) {
                TeacherProfileScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            // Add Student Destination
            composable(
                route = Screen.AddStudent.route,
                arguments = listOf(
                    navArgument("gradeId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                ),
                enterTransition = {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Up,
                        animationSpec = tween(300)
                    )
                },
                exitTransition = {
                    slideOutOfContainer(
                        AnimatedContentTransitionScope.SlideDirection.Down,
                        animationSpec = tween(300)
                    )
                }
            ) { backStackEntry ->
                val gradeIdArg = backStackEntry.arguments?.getString("gradeId")
                AddEditStudentScreen(
                    gradeIdArg = gradeIdArg,
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToStudentDetail = { studentId ->
                        navController.navigate(Screen.StudentDetail.createRoute(studentId)) {
                            popUpTo(Screen.Home.route)
                        }
                    }
                )
            }

            // Edit Student Destination
            composable(
                route = Screen.EditStudent.route,
                arguments = listOf(
                    navArgument("studentId") {
                        type = NavType.StringType
                    }
                )
            ) { backStackEntry ->
                val studentId = backStackEntry.arguments?.getString("studentId") ?: ""
                AddEditStudentScreen(
                    studentIdArg = studentId,
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToStudentDetail = { id ->
                        navController.navigate(Screen.StudentDetail.createRoute(id)) {
                            popUpTo(Screen.StudentDetail.createRoute(id)) { inclusive = true }
                        }
                    }
                )
            }

            // Student Detail Destination
            composable(
                route = Screen.StudentDetail.route,
                arguments = listOf(
                    navArgument("studentId") {
                        type = NavType.StringType
                    }
                ),
                enterTransition = {
                    slideIntoContainer(
                        AnimatedContentTransitionScope.SlideDirection.Start,
                        animationSpec = tween(250)
                    )
                },
                exitTransition = {
                    slideOutOfContainer(
                        AnimatedContentTransitionScope.SlideDirection.End,
                        animationSpec = tween(250)
                    )
                }
            ) { backStackEntry ->
                val studentId = backStackEntry.arguments?.getString("studentId") ?: ""
                StudentDetailScreen(
                    studentId = studentId,
                    onNavigateBack = { navController.popBackStack() },
                    onNavigateToEdit = { id ->
                        navController.navigate(Screen.EditStudent.createRoute(id))
                    },
                    onNavigateToMessageThread = { threadId -> navController.navigate(Screen.MessageThread.createRoute(threadId)) }
                )
            }
        }
    }
}

@Composable
fun MadarBottomNavigationBar(
    tabs: List<BottomNavTab>,
    currentDestination: String?,
    onTabSelected: (BottomNavTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = rememberHomePalette()

    Column(modifier = modifier) {
        HorizontalDivider(
            thickness = 1.dp,
            color = palette.border
        )
        NavigationBar(
            modifier = Modifier.testTag("madar_bottom_navigation_bar"),
            containerColor = palette.surface,
            contentColor = palette.textPrimary,
            tonalElevation = 0.dp,
            windowInsets = NavigationBarDefaults.windowInsets
        ) {
            tabs.forEach { tab ->
                val selected = isBottomNavTabSelected(tab, currentDestination)

                NavigationBarItem(
                    selected = selected,
                    onClick = { onTabSelected(tab) },
                    alwaysShowLabel = true,
                    icon = {
                        Icon(
                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = tab.titleAr,
                            modifier = Modifier.size(22.dp)
                        )
                    },
                    label = {
                        Text(
                            text = tab.titleAr,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                letterSpacing = 0.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            ),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = palette.navSelected,
                        selectedTextColor = palette.navSelected,
                        unselectedIconColor = palette.navUnselected,
                        unselectedTextColor = palette.navUnselected,
                        indicatorColor = palette.navIndicator
                    ),
                    modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                )
            }
        }
    }
}

internal fun isBottomNavTabSelected(
    tab: BottomNavTab,
    currentDestination: String?
): Boolean = when (tab) {
    BottomNavTab.HOME -> currentDestination == Screen.Home.route
    BottomNavTab.STUDENTS -> currentDestination?.startsWith("students") == true
    BottomNavTab.REPORTS -> currentDestination == Screen.Reports.route
    BottomNavTab.PAYMENTS -> currentDestination == Screen.Payments.route
    BottomNavTab.MESSAGES -> currentDestination == Screen.Messages.route
    BottomNavTab.MORE -> currentDestination == Screen.More.route
}

