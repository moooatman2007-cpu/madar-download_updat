package com.example.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.components.OnlineInlineErrorBanner
import com.example.ui.monitoring.SystemMonitoringViewModel

@Composable
fun HomeScreen(
    onNavigateToAddStudent: (String?) -> Unit,
    onNavigateToStudents: (String?) -> Unit,
    onNavigateToSearch: () -> Unit,
    onNavigateToReports: () -> Unit = {},
    onNavigateToFastAttendance: (String?, String?) -> Unit = { _, _ -> },
    onNavigateToBarcodes: () -> Unit = {},
    onNavigateToStartLesson: () -> Unit = {},
    onNavigateToStudentDetail: (String) -> Unit = {},
    onNavigateToGroups: () -> Unit = {},
    onNavigateToCalendar: () -> Unit = {},
    onNavigateToPayments: () -> Unit = {},
    viewModel: HomeViewModel = viewModel(),
    monitoringViewModel: SystemMonitoringViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val monitoringState by monitoringViewModel.uiState.collectAsStateWithLifecycle()
    val palette = rememberHomePalette()
    var showSyncDetails by remember { mutableStateOf(false) }

    LaunchedEffect(monitoringState.alerts.size) {
        viewModel.updateOpenSystemAlertsCount(monitoringState.alerts.size)
    }

    val refreshAllAlertsAndData: () -> Unit = {
        monitoringViewModel.loadOpenAlerts()
        viewModel.retry()
        viewModel.triggerOutboxSync()
    }

    val handleTaskClick: (DailyTaskItem) -> Unit = { task ->
        when (val dest = task.destination) {
            is HomeTaskDestination.FastAttendance -> onNavigateToFastAttendance(null, dest.groupId)
            is HomeTaskDestination.StudentDetail -> onNavigateToStudentDetail(dest.studentId)
            HomeTaskDestination.Students -> onNavigateToStudents(null)
            HomeTaskDestination.Payments -> onNavigateToPayments()
            HomeTaskDestination.RetrySyncAndAlerts -> {
                if (uiState.failedOutboxCount > 0) {
                    showSyncDetails = true
                }
                refreshAllAlertsAndData()
            }
        }
    }

    Scaffold(
        containerColor = palette.background,
        modifier = modifier.testTag("home_screen")
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            if (uiState.isLoading &&
                uiState.teacherName.isBlank() &&
                uiState.todayGroups.isEmpty() &&
                !uiState.dailyTasksSummary.hasAnyTasks
            ) {
                HomeLoadingSkeleton(
                    palette = palette,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 640.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 640.dp)
                        .testTag("home_content_list"),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 14.dp,
                        bottom = 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 1. Compact Header
                    item(key = "home_header") {
                        TeacherHomeHeader(
                            greetingText = uiState.greetingText,
                            teacherName = uiState.teacherName,
                            subjectOrCenter = uiState.teacherSubjectOrCenter,
                            currentDate = uiState.currentDate,
                            avatarUrl = uiState.avatarUrl,
                            alertBadgeCount = monitoringState.alerts.size + uiState.failedOutboxCount,
                            palette = palette,
                            onAlertBadgeClick = refreshAllAlertsAndData
                        )
                    }

                    // 2a. Online Network Error Banner (with real Retry)
                    if (uiState.errorMessage != null) {
                        item(key = "home_network_error") {
                            OnlineInlineErrorBanner(
                                isOffline = uiState.isOfflineError,
                                message = uiState.errorMessage.orEmpty(),
                                onRetry = { viewModel.retry() }
                            )
                        }
                    }

                    // 2b. Compact System / Sync / WhatsApp Alerts (only when open issues exist)
                    if (monitoringState.alerts.isNotEmpty() || uiState.failedOutboxCount > 0) {
                        item(key = "home_system_alerts") {
                            HomeSystemAlertsBanner(
                                alerts = monitoringState.alerts,
                                failedOutboxCount = uiState.failedOutboxCount,
                                palette = palette,
                                onRetry = refreshAllAlertsAndData,
                                onOpenDetails = { showSyncDetails = true }
                            )
                        }
                    }

                    // 3. Daily Tasks — Command Center Primary Focus
                    item(key = "home_daily_tasks") {
                        DailyTasksCard(
                            summary = uiState.dailyTasksSummary,
                            palette = palette,
                            onTaskClick = handleTaskClick
                        )
                    }

                    // 4. Primary Hero CTA ("ابدأ الحصة الآن")
                    item(key = "home_start_lesson_hero") {
                        StartLessonHeroCard(
                            todayGroupsCount = uiState.todayGroups.size,
                            palette = palette,
                            onClick = onNavigateToStartLesson
                        )
                    }

                    // 5. Today's Scheduled Groups
                    item(key = "home_today_groups") {
                        TodayGroupsSection(
                            todayGroups = uiState.todayGroups,
                            palette = palette,
                            onGroupClick = { groupId -> onNavigateToFastAttendance(null, groupId) },
                            onManageGroupsClick = onNavigateToGroups,
                            onCalendarClick = onNavigateToCalendar
                        )
                    }

                    // 6. Compact Daily Attendance Snapshot
                    item(key = "home_attendance_snapshot") {
                        DailyAttendanceSnapshotCard(
                            totalStudents = uiState.stats.totalStudents,
                            presentCount = uiState.todayPresentCount,
                            absentCount = uiState.todayAbsentCount,
                            notRecordedCount = uiState.todayNotRecordedCount,
                            attendancePercentage = uiState.attendancePercentage,
                            palette = palette,
                            onViewStudentsClick = { onNavigateToStudents(null) }
                        )
                    }

                    // 7. Follow-Up Students (hidden if empty)
                    if (uiState.followUpStudents.isNotEmpty()) {
                        item(key = "home_follow_up_students") {
                            FollowUpStudentsSection(
                                followUpStudents = uiState.followUpStudents,
                                totalFollowUpCount = uiState.totalFollowUpCount,
                                palette = palette,
                                onStudentClick = onNavigateToStudentDetail,
                                onViewAllClick = { onNavigateToStudents(null) }
                            )
                        }
                    }

                    // 8. Quick Actions
                    item(key = "home_quick_actions") {
                        HomeQuickActionsGrid(
                            palette = palette,
                            onAddStudentClick = { onNavigateToAddStudent(null) },
                            onFastAttendanceClick = { onNavigateToFastAttendance(null, null) },
                            onGroupsClick = onNavigateToGroups,
                            onCalendarClick = onNavigateToCalendar
                        )
                    }

                    // 9. Compact Footer & Connectivity
                    item(key = "home_connectivity_footer") {
                        HomeConnectivityFooter(
                            connectivityState = uiState.connectivityState,
                            pendingOutboxCount = uiState.pendingOutboxCount,
                            failedOutboxCount = uiState.failedOutboxCount,
                            palette = palette,
                            onRetrySyncClick = {
                                if (uiState.failedOutboxCount > 0) {
                                    showSyncDetails = true
                                } else {
                                    viewModel.triggerOutboxSync()
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showSyncDetails) {
        SyncDetailsSheet(
            operations = uiState.outboxOperations,
            pendingCount = uiState.pendingOutboxCount,
            failedCount = uiState.failedOutboxCount,
            statusMessage = uiState.syncActionMessage,
            palette = palette,
            onRetryOperation = { opId -> viewModel.retryOutboxOperation(opId) },
            onDismissMessage = { viewModel.clearSyncActionMessage() },
            onDismiss = {
                viewModel.clearSyncActionMessage()
                showSyncDetails = false
            }
        )
    }
}

@Composable
private fun HomeLoadingSkeleton(
    palette: HomePalette,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("home_loading_skeleton"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(palette.surfaceMuted)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(16.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.surfaceMuted)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.4f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.surfaceMuted)
                )
            }
        }

        repeat(3) { idx ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (idx == 0) 168.dp else 96.dp),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = palette.surface),
                border = BorderStroke(1.dp, palette.border)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.45f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(palette.surfaceMuted)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.85f)
                            .height(12.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.surfaceMuted)
                    )
                    if (idx == 0) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.surfaceMuted)
                        )
                    }
                }
            }
        }
    }
}
