package com.example.ui.reports

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.components.OnlineInlineErrorBanner
import com.example.ui.components.OnlineStatusStateView
import com.example.ui.theme.*
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(
    onNavigateToStudentDetail: (String) -> Unit,
    viewModel: ReportsViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showDatePicker by remember { mutableStateOf(false) }
    var showDateRangePicker by remember { mutableStateOf(false) }
    var absenceConfirmTargets by remember { mutableStateOf<List<StudentDailyAttendance>?>(null) }
    var singleRecitationConfirmTarget by remember { mutableStateOf<StudentDailyRecitation?>(null) }
    var singleExamConfirmTarget by remember { mutableStateOf<StudentDailyExam?>(null) }
    var noPhoneStudentName by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    LaunchedEffect(uiState.notificationMessage) {
        uiState.notificationMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearNotificationMessage()
        }
    }

    val hasReportEntities = uiState.students.isNotEmpty() || uiState.groups.isNotEmpty() || uiState.grades.isNotEmpty()

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("التقارير والإحصائيات", fontWeight = FontWeight.Black) },
                actions = {
                    if (!uiState.isMonthlyReportMode &&
                        (uiState.selectedTab == ReportsTab.STUDENT || uiState.selectedTab == ReportsTab.TOP_STUDENTS)
                    ) {
                        IconButton(
                            onClick = { showDateRangePicker = true },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(Icons.Default.DateRange, contentDescription = "فترة التقرير")
                        }
                    } else {
                        IconButton(
                            onClick = { showDatePicker = true },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        ) {
                            Icon(Icons.Default.CalendarToday, contentDescription = "تاريخ التقرير")
                        }
                    }
                }
            )
        },
        modifier = modifier.testTag("reports_screen")
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when {
                uiState.isLoading && !hasReportEntities -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = PrimaryIndigo)
                    }
                }
                uiState.loadError != null && !hasReportEntities -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        OnlineStatusStateView(
                            isOffline = uiState.isOfflineError,
                            message = uiState.loadError!!,
                            onRetry = viewModel::retry
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 840.dp)
                            .align(Alignment.TopCenter)
                            .testTag("reports_main_list"),
                        contentPadding = PaddingValues(Dimens.Spacing16),
                        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing16)
                    ) {
                        uiState.loadError?.let { errorMsg ->
                            item(key = "online_error_banner") {
                                OnlineInlineErrorBanner(
                                    isOffline = uiState.isOfflineError,
                                    message = errorMsg,
                                    onRetry = viewModel::retry
                                )
                            }
                        }

                        // Section A: Summary Dashboard
                        item(key = "section_dashboard") {
                            ReportsDashboardSection(
                                summary = uiState.dashboardSummary,
                                lastBatchSummary = uiState.lastBatchSummary,
                                onPickDateClick = { showDatePicker = true },
                                onDismissBatchSummary = viewModel::clearBatchSummary,
                                onRefreshBatchStatus = viewModel::refreshLastBatchDeliveryStatus
                            )
                        }

                        // Section B: Quick Actions
                        item(key = "section_quick_actions") {
                            ReportsQuickActionsSection(
                                quickActionsData = uiState.quickActionsData,
                                selectedMonth = uiState.selectedMonth,
                                selectedYear = uiState.selectedYear,
                                totalStudents = uiState.students.size,
                                onActionClick = viewModel::openQuickAction
                            )
                        }

                        // Section C: Detailed Reports Tabs + Strictly Contextual Filters
                        item(key = "section_detailed_filters") {
                            DetailedReportsSectionHeaderAndTabs(
                                uiState = uiState,
                                viewModel = viewModel,
                                onShowDatePicker = { showDatePicker = true },
                                onShowDateRangePicker = { showDateRangePicker = true }
                            )
                        }

                        // Active Detailed Report Content
                        when {
                            uiState.isMonthlyReportMode || uiState.selectedTab == ReportsTab.STUDENT -> {
                                studentReportContent(
                                    uiState = uiState,
                                    onNavigateToStudentDetail = onNavigateToStudentDetail,
                                    viewModel = viewModel
                                )
                            }
                            uiState.selectedTab == ReportsTab.GROUP_DAILY -> {
                                if (uiState.groupReportMode == GroupReportMode.PERIOD) {
                                    groupPeriodReportContent(uiState, onNavigateToStudentDetail)
                                } else {
                                    groupDailyReportContent(
                                        uiState = uiState,
                                        onNavigateToStudentDetail = onNavigateToStudentDetail,
                                        onSendAbsenceClick = { targets -> absenceConfirmTargets = targets },
                                        onSendRecitationClick = { item ->
                                            if (item.student.parentPhone.isBlank()) noPhoneStudentName = item.student.fullName
                                            else singleRecitationConfirmTarget = item
                                        },
                                        onSendExamClick = { item ->
                                            if (item.student.parentPhone.isBlank()) noPhoneStudentName = item.student.fullName
                                            else singleExamConfirmTarget = item
                                        }
                                    )
                                }
                            }
                            uiState.selectedTab == ReportsTab.GRADE_DAILY -> {
                                gradeDailyReportContent(
                                    uiState = uiState,
                                    viewModel = viewModel,
                                    onNavigateToStudentDetail = onNavigateToStudentDetail,
                                    onSendAbsenceClick = { targets -> absenceConfirmTargets = targets },
                                    onSendRecitationClick = { item ->
                                        if (item.student.parentPhone.isBlank()) noPhoneStudentName = item.student.fullName
                                        else singleRecitationConfirmTarget = item
                                    },
                                    onSendExamClick = { item ->
                                        if (item.student.parentPhone.isBlank()) noPhoneStudentName = item.student.fullName
                                        else singleExamConfirmTarget = item
                                    }
                                )
                            }
                            uiState.selectedTab == ReportsTab.TEACHER_DAILY -> {
                                teacherDailyReportContent(uiState, viewModel)
                            }
                            uiState.selectedTab == ReportsTab.TOP_STUDENTS -> {
                                topStudentsReportContent(uiState, viewModel)
                            }
                        }

                        item(key = "bottom_spacer") {
                            Spacer(modifier = Modifier.height(Dimens.Spacing24))
                        }
                    }
                }
            }
        }
    }

    uiState.activeQuickAction?.let { actionType ->
        ReportsQuickActionSheet(
            actionType = actionType,
            uiState = uiState,
            viewModel = viewModel,
            onNavigateToStudentDetail = onNavigateToStudentDetail,
            onDismiss = viewModel::closeQuickAction
        )
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = uiState.selectedDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { millis ->
                        val date = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
                        viewModel.setSelectedDate(date)
                    }
                    showDatePicker = false
                }) { Text("تأكيد") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("إلغاء") } }
        ) { DatePicker(state = datePickerState) }
    }

    if (showDateRangePicker) {
        val dateRangePickerState = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { showDateRangePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val start = dateRangePickerState.selectedStartDateMillis?.let {
                        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
                    }
                    val end = dateRangePickerState.selectedEndDateMillis?.let {
                        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate()
                    }
                    if (start != null && end != null) viewModel.setDateRange(start, end)
                    showDateRangePicker = false
                }) { Text("تأكيد") }
            },
            dismissButton = { TextButton(onClick = { showDateRangePicker = false }) { Text("إلغاء") } }
        ) {
            DateRangePicker(
                state = dateRangePickerState,
                title = { Text("اختر الفترة", modifier = Modifier.padding(16.dp)) },
                headline = { Text("فترة التقرير", modifier = Modifier.padding(16.dp)) },
                showModeToggle = false,
                modifier = Modifier.weight(1f)
            )
        }
    }

    absenceConfirmTargets?.let { targets ->
        val missingPhoneCount = targets.count { it.student.parentPhone.isBlank() }
        val validPhoneCount = targets.size - missingPhoneCount

        AlertDialog(
            onDismissRequest = { if (!uiState.isSendingNotification) absenceConfirmTargets = null },
            icon = { Icon(Icons.AutoMirrored.Filled.Send, null, tint = DangerRed, modifier = Modifier.size(28.dp)) },
            title = { Text("تأكيد إرسال إشعارات الغياب", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), textAlign = TextAlign.Center) },
            text = {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("سيتم إرسال إشعارات الغياب لـ $validPhoneCount طالب/طلاب عن تاريخ ${uiState.selectedDate}:")
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().heightIn(max = 160.dp)) {
                        LazyColumn(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(targets) { target ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("• ${target.student.fullName}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
                                    Text(
                                        text = if (target.student.parentPhone.isBlank()) "بدون رقم" else target.student.parentPhone,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (target.student.parentPhone.isBlank()) WarmAmber else MaterialTheme.colorScheme.outline
                                    )
                                }
                            }
                        }
                    }
                    if (missingPhoneCount > 0) {
                        Text("سيتم تخطي $missingPhoneCount طالب لعدم وجود رقم هاتف لولي الأمر.", style = MaterialTheme.typography.labelSmall, color = WarmAmber)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.sendAbsenceNotifications(targets) { _ -> absenceConfirmTargets = null } },
                    enabled = !uiState.isSendingNotification && validPhoneCount > 0,
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    if (uiState.isSendingNotification) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(uiState.notificationStatus.labelAr)
                    } else {
                        Text("تأكيد الإرسال ($validPhoneCount)")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { absenceConfirmTargets = null }, enabled = !uiState.isSendingNotification) { Text("إلغاء") }
            }
        )
    }

    singleRecitationConfirmTarget?.let { target ->
        SingleNotificationConfirmDialog(
            title = "تأكيد إرسال إشعار التسميع",
            accentColor = EmeraldGreen,
            studentName = target.student.fullName,
            detailLine1 = "الموضع: ${target.recitation.title}",
            detailLine2 = "التقييم: ${target.recitation.score} / ${target.recitation.maxScore}",
            phone = target.student.parentPhone,
            isSending = uiState.isSendingNotification,
            statusLabel = uiState.notificationStatus.labelAr,
            onConfirm = { viewModel.sendRecitationNotifications(listOf(target)) { _ -> singleRecitationConfirmTarget = null } },
            onDismiss = { singleRecitationConfirmTarget = null }
        )
    }

    singleExamConfirmTarget?.let { target ->
        SingleNotificationConfirmDialog(
            title = "تأكيد إرسال إشعار الامتحان",
            accentColor = PrimaryIndigo,
            studentName = target.student.fullName,
            detailLine1 = "الاختبار: ${target.exam.examName}",
            detailLine2 = "الدرجة: ${target.exam.score} / ${target.exam.maxScore}",
            phone = target.student.parentPhone,
            isSending = uiState.isSendingNotification,
            statusLabel = uiState.notificationStatus.labelAr,
            onConfirm = { viewModel.sendExamNotifications(listOf(target)) { _ -> singleExamConfirmTarget = null } },
            onDismiss = { singleExamConfirmTarget = null }
        )
    }

    noPhoneStudentName?.let { name ->
        AlertDialog(
            onDismissRequest = { noPhoneStudentName = null },
            icon = { Icon(Icons.Default.Warning, null, tint = DangerRed, modifier = Modifier.size(28.dp)) },
            title = { Text("لا يوجد رقم هاتف مسجل", fontWeight = FontWeight.Bold) },
            text = { Text("الطالب ($name) لا يمتلك رقم هاتف مسجل لولي الأمر. يرجى إضافة الرقم في ملف الطالب أولاً.") },
            confirmButton = { TextButton(onClick = { noPhoneStudentName = null }) { Text("حسناً") } }
        )
    }
}

@Composable
private fun SingleNotificationConfirmDialog(
    title: String,
    accentColor: Color,
    studentName: String,
    detailLine1: String,
    detailLine2: String,
    phone: String,
    isSending: Boolean,
    statusLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!isSending) onDismiss() },
        icon = { Icon(Icons.AutoMirrored.Filled.Send, null, tint = accentColor, modifier = Modifier.size(28.dp)) },
        title = { Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), textAlign = TextAlign.Center) },
        text = {
            Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("الطالب: $studentName", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold))
                    Text(detailLine1, style = MaterialTheme.typography.bodySmall)
                    Text(detailLine2, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = accentColor)
                    Text("هاتف ولي الأمر: $phone", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = PrimaryIndigo)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !isSending && phone.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                shape = RoundedCornerShape(8.dp)
            ) {
                if (isSending) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(statusLabel)
                } else {
                    Text("تأكيد الإرسال")
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !isSending) { Text("إلغاء") } }
    )
}
