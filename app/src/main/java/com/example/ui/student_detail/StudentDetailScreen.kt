package com.example.ui.student_detail

import android.widget.Toast
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import android.net.Uri
import java.io.File
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.auth.AccountSessionManager
import com.example.core.model.TeacherMessageThread
import com.example.data.security.SupabaseTeacherReauthenticator
import com.example.ui.components.DeleteConfirmationBottomSheet
import com.example.ui.components.OnlineStatusStateView
import com.example.ui.payments.FinancialPrivacyPinScreen
import com.example.ui.payments.PinScreenMode
import com.example.ui.student_detail.dialogs.AddEditAttendanceDialog
import com.example.ui.student_detail.dialogs.AddEditExamDialog
import com.example.ui.student_detail.dialogs.AddEditHomeworkDialog
import com.example.ui.student_detail.dialogs.AddEditRecitationDialog
import com.example.ui.student_detail.dialogs.ItemDeleteConfirmationBottomSheet
import com.example.ui.student_detail.tabs.AttendanceTab
import com.example.ui.student_detail.tabs.ExamsTab
import com.example.ui.student_detail.tabs.FollowUpSummaryCard
import com.example.ui.student_detail.tabs.HomeworkTab
import com.example.ui.student_detail.tabs.MonthlyReportTab
import com.example.ui.student_detail.tabs.PaymentsTab
import com.example.ui.student_detail.tabs.RecitationsTab
import com.example.ui.student_detail.tabs.StudentProfileInfoTab
import com.example.ui.student_detail.tabs.YearProgressTab
import com.example.ui.theme.DangerRed
import com.example.ui.theme.Dimens
import kotlinx.coroutines.flow.collectLatest
import java.time.LocalDate
import java.time.YearMonth
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun StudentDetailScreen(
    studentId: String,
    onNavigateBack: () -> Unit,
    onNavigateToEdit: (String) -> Unit,
    onNavigateToMessageThread: (String) -> Unit = {},
    viewModel: StudentDetailViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val screenScope = rememberCoroutineScope()
    var overflowExpanded by remember { mutableStateOf(false) }

    val tabBarListState = rememberLazyListState()
    val bodyListState = rememberLazyListState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val observedSessionEpoch by AccountSessionManager.sessionEpochFlow.collectAsStateWithLifecycle()

    var showPdfPinScreen by remember { mutableStateOf(false) }
    var pdfPinMode by remember { mutableStateOf(PinScreenMode.UNLOCK) }
    var pdfPinError by remember { mutableStateOf<String?>(null) }
    var pdfPinLockoutSeconds by remember { mutableLongStateOf(0L) }
    var pendingPdfPreview by remember { mutableStateOf(false) }

    LaunchedEffect(observedSessionEpoch) {
        showPdfPinScreen = false
        pendingPdfPreview = false
        pdfPinError = null
        viewModel.revokePdfExportAuthorization()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                showPdfPinScreen = false
                pendingPdfPreview = false
                pdfPinError = null
                viewModel.revokePdfExportAuthorization()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            showPdfPinScreen = false
            pendingPdfPreview = false
            pdfPinError = null
            viewModel.revokePdfExportAuthorization()
        }
    }

    LaunchedEffect(studentId) {
        viewModel.loadStudent(studentId)
    }

    LaunchedEffect(uiState.selectedTab) {
        tabBarListState.animateScrollToItem(uiState.selectedTab.ordinal)
        if (bodyListState.firstVisibleItemIndex >= 1 && bodyListState.firstVisibleItemScrollOffset > 0) {
            bodyListState.scrollToItem(1)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collectLatest { event ->
            when (event) {
                is StudentDetailEvent.StudentDeleted -> {
                    Toast.makeText(context, "تم حذف الطالب بنجاح", Toast.LENGTH_SHORT).show()
                    onNavigateBack()
                }
                is StudentDetailEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(event.message)
                }
                is StudentDetailEvent.RequireFinancialPinForPdf -> {
                    pdfPinMode = if (viewModel.isFinancialPinConfigured()) {
                        PinScreenMode.UNLOCK
                    } else {
                        PinScreenMode.CREATE
                    }
                    pdfPinError = null
                    pdfPinLockoutSeconds = viewModel.financialPinLockoutSeconds()
                    pendingPdfPreview = true
                    showPdfPinScreen = true
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "ملف الطالب",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onNavigateToEdit(studentId) },
                        modifier = Modifier.testTag("detail_edit_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "تعديل",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { overflowExpanded = true },
                            modifier = Modifier.testTag("detail_more_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "خيارات إضافية",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { overflowExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("تعديل بيانات الطالب") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                onClick = {
                                    overflowExpanded = false
                                    onNavigateToEdit(studentId)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("إصدار كود تسجيل الطالب") },
                                leadingIcon = {
                                    if (uiState.isCreatingStudentRegistrationInvitation) {
                                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                    }
                                },
                                enabled = !uiState.isCreatingStudentRegistrationInvitation && uiState.studentRegistrationInvitation == null,
                                onClick = {
                                    overflowExpanded = false
                                    viewModel.createStudentRegistrationInvitation(studentId)
                                },
                                modifier = Modifier.testTag("detail_create_student_registration_invitation")
                            )
                            DropdownMenuItem(
                                text = { Text("إصدار كود ربط ولي الأمر") },
                                leadingIcon = {
                                    if (uiState.isCreatingFamilyInvitation) {
                                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    }
                                },
                                enabled = !uiState.isCreatingFamilyInvitation && uiState.familyLinkInvitation == null,
                                onClick = {
                                    overflowExpanded = false
                                    viewModel.createFamilyLinkInvitation(studentId)
                                },
                                modifier = Modifier.testTag("detail_create_family_invitation")
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "حذف الطالب",
                                        color = DangerRed,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = null,
                                        tint = DangerRed
                                    )
                                },
                                onClick = {
                                    overflowExpanded = false
                                    viewModel.openDeleteBottomSheet()
                                },
                                modifier = Modifier.testTag("detail_delete_button")
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier.testTag("student_detail_screen")
    ) { innerPadding ->
        if (uiState.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else if (uiState.student != null) {
            val student = uiState.student!!

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    state = bodyListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 760.dp),
                    contentPadding = PaddingValues(
                        start = Dimens.Spacing16,
                        end = Dimens.Spacing16,
                        top = Dimens.Spacing6,
                        bottom = Dimens.Spacing32
                    ),
                    verticalArrangement = Arrangement.spacedBy(Dimens.Spacing12)
                ) {
                    item(key = "hero_header") {
                        StudentHeroHeader(
                            student = student,
                            grade = uiState.grade,
                            group = uiState.group,
                            availableGroups = uiState.availableGroups,
                            formattedCreatedAt = uiState.formattedCreatedAt,
                            onAssignGroup = viewModel::assignGroup,
                            onNavigateToEdit = onNavigateToEdit
                        )
                    }

                    stickyHeader(key = "detail_tabs_sticky") {
                        Surface(
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                LazyRow(
                                    state = tabBarListState,
                                    contentPadding = PaddingValues(vertical = Dimens.Spacing6),
                                    horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing8),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("student_detail_tabs")
                                ) {
                                    items(StudentDetailTab.entries, key = { it.name }) { tab ->
                                        val isSelected = uiState.selectedTab == tab
                                        val containerColor = if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        }
                                        val contentColor = if (isSelected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }

                                        Surface(
                                            shape = RoundedCornerShape(Dimens.Radius12),
                                            color = containerColor,
                                            border = if (isSelected) null else BorderStroke(
                                                1.dp,
                                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                            ),
                                            modifier = Modifier
                                                .height(42.dp)
                                                .selectable(
                                                    selected = isSelected,
                                                    role = Role.Tab,
                                                    onClick = { viewModel.selectTab(tab) }
                                                )
                                                .testTag("tab_" + tab.name.lowercase())
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center,
                                                modifier = Modifier.padding(horizontal = 12.dp)
                                            ) {
                                                Icon(
                                                    imageVector = tabIcon(tab),
                                                    contentDescription = null,
                                                    tint = contentColor,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = tab.titleAr,
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                                    ),
                                                    color = contentColor,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                )
                            }
                        }
                    }
                    when (uiState.selectedTab) {
                        StudentDetailTab.OVERVIEW -> {
                            item(key = "overview_content") {
                                val today = remember { LocalDate.now() }
                                val overviewMetrics = remember(
                                    uiState.globalAttendances,
                                    uiState.globalExams,
                                    uiState.globalRecitations,
                                    uiState.globalHomeworks,
                                    uiState.studentPaymentHistory
                                ) {
                                    StudentRecordAnalyzer.overviewMetrics(
                                        today = today,
                                        attendance = uiState.globalAttendances,
                                        exams = uiState.globalExams,
                                        recitations = uiState.globalRecitations,
                                        homework = uiState.globalHomeworks,
                                        payments = uiState.studentPaymentHistory
                                    )
                                }
                                val followUp = remember(
                                    uiState.globalAttendances,
                                    uiState.globalExams,
                                    uiState.globalRecitations,
                                    uiState.globalHomeworks,
                                    uiState.studentPaymentHistory
                                ) {
                                    StudentRecordAnalyzer.followUp(
                                        today = today,
                                        attendance = uiState.globalAttendances,
                                        exams = uiState.globalExams,
                                        recitations = uiState.globalRecitations,
                                        homework = uiState.globalHomeworks,
                                        payments = uiState.studentPaymentHistory
                                    )
                                }
                                val statusSummary = remember(overviewMetrics, followUp) {
                                    StudentRecordAnalyzer.studentStatusSummary(overviewMetrics, followUp)
                                }
                                val recentActivity = remember(
                                    uiState.globalAttendances,
                                    uiState.globalExams,
                                    uiState.globalRecitations,
                                    uiState.globalHomeworks,
                                    uiState.studentPaymentHistory,
                                    uiState.paymentTransactions
                                ) {
                                    StudentRecordAnalyzer.recentActivityTimeline(
                                        attendance = uiState.globalAttendances,
                                        exams = uiState.globalExams,
                                        recitations = uiState.globalRecitations,
                                        homework = uiState.globalHomeworks,
                                        payments = uiState.studentPaymentHistory,
                                        transactions = uiState.paymentTransactions
                                    )
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(Dimens.Spacing14)) {
                                    // Section A: Student Status Summary
                                    StudentStatusSummaryCard(
                                        statusSummary = statusSummary,
                                        onSelectTab = viewModel::selectTab
                                    )

                                    // Keep the two contact channels in the overview without pushing
                                    // the first status card below the initially visible viewport.
                                    StudentMessagingChannelsCard(
                                        threads = uiState.messageThreads,
                                        isLoading = uiState.isLoadingMessageThreads,
                                        error = uiState.messageThreadsError,
                                        onOpenThread = onNavigateToMessageThread,
                                        onRetry = { viewModel.loadMessageThreads(student.studentId) },
                                    )

                                    // Section B: Performance Stats Cards
                                    OverviewPerformanceGrid(
                                        metrics = overviewMetrics,
                                        onSelectTab = viewModel::selectTab
                                    )

                                    // Section C: Smart Follow-Up
                                    FollowUpSummaryCard(
                                        summary = followUp,
                                        isRefreshing = uiState.isRefreshingHistory,
                                        isIncomplete = uiState.isHistoryIncomplete,
                                        onSelectTab = viewModel::selectTab
                                    )

                                    // Section D: Recent Activity Timeline
                                    RecentActivityTimelineCard(
                                        items = recentActivity,
                                        onSelectTab = viewModel::selectTab
                                    )

                                    // Section E: Quick Actions Grid
                                    OverviewQuickActionsCard(
                                        onRecordAttendance = { viewModel.openAddAttendanceDialog() },
                                        onRecordRecitation = viewModel::openAddRecitationDialog,
                                        onRecordExam = viewModel::openAddExamDialog,
                                        onRecordHomework = viewModel::openAddHomeworkDialog,
                                        onOpenPayments = { viewModel.selectTab(StudentDetailTab.PAYMENTS) },
                                        onOpenMonthlyReport = { viewModel.selectTab(StudentDetailTab.MONTHLY_REPORT) }
                                    )

                                    // Section F: Collapsible Basic Info Section
                                    StudentProfileInfoTab(
                                        student = student,
                                        grade = uiState.grade,
                                        group = uiState.group,
                                        formattedCreatedAt = uiState.formattedCreatedAt,
                                        availableGroups = uiState.availableGroups,
                                        onNavigateToEdit = onNavigateToEdit,
                                        onAssignGroup = viewModel::assignGroup
                                    )
                                }
                            }
                        }

                        StudentDetailTab.ATTENDANCE -> {
                            item(key = "attendance_tab") {
                                AttendanceTab(
                                    student = student,
                                    monthNameAr = uiState.monthNameAr,
                                    attendances = uiState.attendances,
                                    summary = uiState.attendanceSummary,
                                    onNavigateMonth = viewModel::navigateMonth,
                                    onAddAttendance = { viewModel.openAddAttendanceDialog() },
                                    onEditAttendance = viewModel::openEditAttendanceDialog,
                                    onDeleteAttendance = viewModel::confirmDeleteAttendance
                                )
                            }
                        }

                        StudentDetailTab.RECITATIONS -> {
                            item(key = "recitations_tab") {
                                RecitationsTab(
                                    student = student,
                                    recitations = uiState.recitations,
                                    summary = uiState.recitationSummary,
                                    pendingRecitations = uiState.pendingRecitations,
                                    isLoadingPending = uiState.isLoadingPendingRecitations,
                                    pendingError = uiState.pendingRecitationsError,
                                    approvingIds = uiState.approvingRecitationIds,
                                    failedWorkerIds = uiState.failedWorkerRecitationIds,
                                    onRefreshPending = viewModel::loadPendingRecitations,
                                    onApprovePending = viewModel::approveRecitationNotification,
                                    onRetryWorker = viewModel::retryRecitationWorker,
                                    onAddRecitation = viewModel::openAddRecitationDialog,
                                    onEditRecitation = viewModel::openEditRecitationDialog,
                                    onDeleteRecitation = viewModel::confirmDeleteRecitation
                                )
                            }
                        }

                        StudentDetailTab.EXAMS -> {
                            item(key = "exams_tab") {
                                ExamsTab(
                                    student = student,
                                    exams = uiState.exams,
                                    summary = uiState.examSummary,
                                    onAddExam = viewModel::openAddExamDialog,
                                    onEditExam = viewModel::openEditExamDialog,
                                    onDeleteExam = viewModel::confirmDeleteExam
                                )
                            }
                        }

                        StudentDetailTab.HOMEWORK -> {
                            item(key = "homework_tab") {
                                HomeworkTab(
                                    homeworks = uiState.homeworks,
                                    onAddHomework = viewModel::openAddHomeworkDialog,
                                    onEditHomework = viewModel::openEditHomeworkDialog,
                                    onDeleteHomework = viewModel::confirmDeleteHomework,
                                    submissions = uiState.homeworkSubmissions,
                                    isLoadingSubmissions = uiState.isLoadingHomeworkSubmissions,
                                    submissionsError = uiState.homeworkSubmissionsError,
                                    onRefreshSubmissions = { viewModel.refreshHomeworkSubmissions(student.studentId) },
                                    onOpenSubmission = { submissionId ->
                                        screenScope.launch {
                                            viewModel.getHomeworkSubmissionSignedUrl(submissionId)
                                                .onSuccess { url ->
                                                    val parsed = Uri.parse(url)
                                                    if (parsed.scheme.equals("file", ignoreCase = true)) {
                                                        val localFile = File(requireNotNull(parsed.path))
                                                        val shareable = FileProvider.getUriForFile(
                                                            context,
                                                            "${context.packageName}.fileprovider",
                                                            localFile,
                                                        )
                                                        context.startActivity(
                                                            Intent(Intent.ACTION_VIEW, shareable)
                                                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                        )
                                                    } else {
                                                        uriHandler.openUri(url)
                                                    }
                                                }
                                                .onFailure { error ->
                                                    snackbarHostState.showSnackbar(
                                                        error.message ?: "تعذر فتح ملف التسليم."
                                                    )
                                                }
                                        }
                                    },
                                    onReviewSubmission = viewModel::reviewHomeworkSubmission
                                )
                            }
                        }

                        StudentDetailTab.PAYMENTS -> {
                            item(key = "payments_tab") {
                                PaymentsTab(
                                    student = student,
                                    monthNameAr = uiState.monthNameAr,
                                    monthlyPayment = uiState.monthlyPayment,
                                    isPaid = uiState.isPaymentPaid,
                                    isToggling = uiState.isTogglingPayment,
                                    onNavigateMonth = viewModel::navigateMonth,
                                    onTogglePayment = viewModel::toggleMonthlyPayment,
                                    selectedYear = uiState.selectedYear,
                                    selectedMonth = uiState.selectedMonth,
                                    defaultMonthlyFee = uiState.defaultMonthlyFee,
                                    paymentHistory = uiState.studentPaymentHistory,
                                    paymentTransactions = uiState.paymentTransactions,
                                    selectedYearFilter = uiState.selectedPaymentYearFilter,
                                    onSelectYearFilter = viewModel::setPaymentYearFilter,
                                    onSavePaymentDetails = viewModel::saveMonthlyPayment
                                )
                            }
                        }

                        StudentDetailTab.MONTHLY_REPORT -> {
                            item(key = "monthly_report_tab") {
                                val reportEval = remember(
                                    uiState.studentMonthlyPerformance,
                                    uiState.attendances,
                                    uiState.recitations,
                                    uiState.exams
                                ) {
                                    StudentRecordAnalyzer.monthlyReportEvaluation(
                                        performance = uiState.studentMonthlyPerformance,
                                        attendances = uiState.attendances,
                                        recitations = uiState.recitations,
                                        exams = uiState.exams
                                    )
                                }
                                MonthlyReportTab(
                                    student = student,
                                    monthNameAr = uiState.monthNameAr,
                                    performance = uiState.studentMonthlyPerformance,
                                    teacherNote = uiState.teacherMonthlyNote,
                                    isSavingNote = uiState.isSavingReportNote,
                                    attendances = uiState.attendances,
                                    recitations = uiState.recitations,
                                    exams = uiState.exams,
                                    homeworks = uiState.homeworks,
                                    monthlyPayment = uiState.monthlyPayment,
                                    defaultMonthlyFee = uiState.defaultMonthlyFee,
                                    evaluation = reportEval,
                                    onNavigateMonth = viewModel::navigateMonth,
                                    onTeacherNoteChange = viewModel::onTeacherReportNoteChange,
                                    onSaveReportNote = viewModel::saveMonthlyReportNote,
                                    onPreviewPdf = { viewModel.generateAndPreviewMonthlyReportPdf(context) }
                                )
                            }
                        }

                        StudentDetailTab.YEAR_PROGRESS -> {
                            item(key = "year_progress_tab") {
                                val progress = remember(
                                    uiState.globalAttendances,
                                    uiState.globalExams,
                                    uiState.globalRecitations,
                                    uiState.globalHomeworks
                                ) {
                                    StudentRecordAnalyzer.schoolYear(
                                        today = LocalDate.now(),
                                        attendance = uiState.globalAttendances,
                                        exams = uiState.globalExams,
                                        recitations = uiState.globalRecitations,
                                        homework = uiState.globalHomeworks
                                    )
                                }
                                val notes = remember(
                                    uiState.allMonthlyReports,
                                    uiState.globalAttendances,
                                    uiState.globalExams,
                                    uiState.globalRecitations,
                                    uiState.globalHomeworks
                                ) {
                                    StudentRecordAnalyzer.teacherNotes(
                                        reports = uiState.allMonthlyReports,
                                        attendance = uiState.globalAttendances,
                                        exams = uiState.globalExams,
                                        recitations = uiState.globalRecitations,
                                        homework = uiState.globalHomeworks
                                    )
                                }
                                YearProgressTab(
                                    progress = progress,
                                    notes = notes,
                                    isRefreshing = uiState.isRefreshingHistory,
                                    isIncomplete = uiState.isHistoryIncomplete,
                                    onAddNote = { viewModel.selectTab(StudentDetailTab.MONTHLY_REPORT) }
                                )
                            }
                        }
                    }
                }
            }

            // Dialogs & Bottom Sheets
            if (uiState.showAttendanceDialog) {
                val todayDay = Calendar.getInstance().get(Calendar.DAY_OF_MONTH)
                val maxDay = YearMonth.of(uiState.selectedYear, uiState.selectedMonth).lengthOfMonth()
                AddEditAttendanceDialog(
                    initialAttendance = uiState.attendanceToEdit,
                    defaultDate = String.format(
                        Locale.US,
                        "%04d-%02d-%02d",
                        uiState.selectedYear,
                        uiState.selectedMonth,
                        todayDay.coerceIn(1, maxDay)
                    ),
                    onDismiss = viewModel::closeAttendanceDialog,
                    onSave = viewModel::saveAttendance
                )
            }

            if (uiState.showRecitationDialog) {
                AddEditRecitationDialog(
                    recitationToEdit = uiState.recitationToEdit,
                    onDismiss = viewModel::closeRecitationDialog,
                    onSave = viewModel::saveRecitation
                )
            }

            if (uiState.showExamDialog) {
                AddEditExamDialog(
                    examToEdit = uiState.examToEdit,
                    onDismiss = viewModel::closeExamDialog,
                    onSave = viewModel::saveExam
                )
            }

            if (uiState.showHomeworkDialog) {
                AddEditHomeworkDialog(
                    homework = uiState.homeworkToEdit,
                    onDismiss = viewModel::closeHomeworkDialog,
                    onSave = viewModel::saveHomework
                )
            }

            if (uiState.attendanceToDelete != null) {
                ItemDeleteConfirmationBottomSheet(
                    title = "حذف سجل الحضور",
                    message = "هل أنت متأكد من حذف سجل الحضور ليوم ${uiState.attendanceToDelete?.date}؟",
                    onDismiss = viewModel::dismissDeleteAttendance,
                    onConfirmDelete = viewModel::deleteAttendance
                )
            }

            if (uiState.recitationToDelete != null) {
                ItemDeleteConfirmationBottomSheet(
                    title = "حذف التسميع",
                    message = "هل أنت متأكد من حذف تسميع \"${uiState.recitationToDelete?.title}\"؟",
                    onDismiss = viewModel::dismissDeleteRecitation,
                    onConfirmDelete = viewModel::deleteRecitation
                )
            }

            if (uiState.examToDelete != null) {
                ItemDeleteConfirmationBottomSheet(
                    title = "حذف الامتحان",
                    message = "هل أنت متأكد من حذف امتحان \"${uiState.examToDelete?.examName}\"؟",
                    onDismiss = viewModel::dismissDeleteExam,
                    onConfirmDelete = viewModel::deleteExam
                )
            }

            if (uiState.homeworkToDelete != null) {
                ItemDeleteConfirmationBottomSheet(
                    title = "حذف الواجب",
                    message = "هل أنت متأكد من حذف الواجب \"${uiState.homeworkToDelete?.title}\"؟",
                    onDismiss = viewModel::dismissDeleteHomework,
                    onConfirmDelete = viewModel::deleteHomework
                )
            }

            if (uiState.showDeleteBottomSheet) {
                DeleteConfirmationBottomSheet(
                    studentName = student.fullName,
                    onDismiss = viewModel::closeDeleteBottomSheet,
                    onConfirmDelete = viewModel::deleteStudent
                )
            }
        } else {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                OnlineStatusStateView(
                    isOffline = uiState.isOfflineError,
                    message = uiState.error ?: "عذراً، لم يتم العثور على بيانات الطالب.",
                    onRetry = { viewModel.loadStudent(studentId) }
                )
            }
        }
    }

    if (showPdfPinScreen) {
        val reauthenticator = remember { SupabaseTeacherReauthenticator() }
        FinancialPrivacyPinScreen(
            mode = pdfPinMode,
            pinError = pdfPinError,
            lockoutRemainingSeconds = pdfPinLockoutSeconds,
            onRefreshLockout = {
                pdfPinLockoutSeconds = viewModel.financialPinLockoutSeconds()
            },
            onClearError = { pdfPinError = null },
            onDismiss = {
                showPdfPinScreen = false
                pendingPdfPreview = false
                pdfPinError = null
            },
            onCreatePin = { pin, confirmPin ->
                val (ok, error) = viewModel.createPinForPdfExport(pin, confirmPin)
                pdfPinError = error
                pdfPinLockoutSeconds = viewModel.financialPinLockoutSeconds()
                if (ok) {
                    showPdfPinScreen = false
                    if (pendingPdfPreview) {
                        pendingPdfPreview = false
                        viewModel.generateAndPreviewMonthlyReportPdf(context)
                    }
                }
                ok
            },
            onUnlock = { pin ->
                val (ok, error) = viewModel.unlockPinForPdfExport(pin)
                pdfPinError = error
                pdfPinLockoutSeconds = viewModel.financialPinLockoutSeconds()
                if (!ok && !viewModel.isFinancialPinConfigured()) {
                    pdfPinMode = PinScreenMode.CREATE
                }
                if (ok) {
                    showPdfPinScreen = false
                    if (pendingPdfPreview) {
                        pendingPdfPreview = false
                        viewModel.generateAndPreviewMonthlyReportPdf(context)
                    }
                }
                ok
            },
            onVerifyCurrentPin = { currentPin ->
                val (ok, error) = viewModel.verifyCurrentPinForPdfExport(currentPin)
                pdfPinError = error
                pdfPinLockoutSeconds = viewModel.financialPinLockoutSeconds()
                ok
            },
            onChangePin = { currentPin, newPin, confirmNewPin ->
                val (ok, error) = viewModel.changePinForPdfExport(currentPin, newPin, confirmNewPin)
                pdfPinError = error
                pdfPinLockoutSeconds = viewModel.financialPinLockoutSeconds()
                if (ok) {
                    showPdfPinScreen = false
                    if (pendingPdfPreview) {
                        pendingPdfPreview = false
                        viewModel.generateAndPreviewMonthlyReportPdf(context)
                    }
                }
                ok
            },
            contextLabel = "تصدير التقرير الشهري PDF",
            reauthenticator = reauthenticator,
            onResetPinWithVerifiedReauth = {
                viewModel.resetPinAfterVerifiedReauth()
                pdfPinMode = PinScreenMode.CREATE
                pdfPinError = null
                pdfPinLockoutSeconds = 0L
            }
        )
    }

    uiState.familyLinkInvitation?.let { invitation ->
        val studentName = uiState.student?.fullName ?: "الطالب"
        val shareText = "مرحبًا، هذا كود ربط الطالب $studentName بتطبيق مدار Family:\n\n${invitation.inviteCode}\n\nالكود صالح لمدة 72 ساعة. افتح Madar Family ثم اختر «إضافة ابن وربط المدرسين» وأدخل الكود. لا تشارك الكود إلا مع ولي الأمر المعني."
        AlertDialog(
            onDismissRequest = { viewModel.dismissFamilyLinkInvitation() },
            title = { Text("كود ربط ولي الأمر", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("أرسل هذا الكود لولي أمر $studentName لربط حسابه بسجل الطالب في مدار Family.")
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = invitation.inviteCode,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 2.sp,
                            ),
                            textAlign = TextAlign.Center,
                        )
                    }
                    Text(
                        "الكود صالح لمدة 72 ساعة ويُستخدم لربط هذا الطالب فقط. يظهر هنا بعد إصداره ولا يمكن استرجاع نصه من قاعدة البيانات لاحقًا.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            if (clipboard != null) {
                                clipboard.setPrimaryClip(ClipData.newPlainText("Madar Family code", invitation.inviteCode))
                                Toast.makeText(context, "تم نسخ كود الربط", Toast.LENGTH_SHORT).show()
                            }
                        },
                    ) { Text("نسخ الكود") }
                    TextButton(
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(sendIntent, "مشاركة كود ربط ولي الأمر"))
                            }.onFailure {
                                Toast.makeText(context, "تعذر فتح قائمة المشاركة.", Toast.LENGTH_SHORT).show()
                            }
                        },
                    ) { Text("مشاركة") }
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissFamilyLinkInvitation() }) { Text("إغلاق") }
            },
        )
    }
    uiState.studentRegistrationInvitation?.let { invitation ->
        val studentName = uiState.student?.fullName ?: "الطالب"
        val shareText = "مرحبًا $studentName، هذا كود تسجيلك في تطبيق مدار Family:\n\n${invitation.inviteCode}\n\nالكود صالح لمدة 72 ساعة ويُستخدم مرة واحدة. افتح مدار Family واختر «تسجيل الدخول كطالب» ثم «إنشاء حساب طالب بكود التسجيل»، وأدخل الكود مع بريدك الإلكتروني وكلمة المرور. لا تشارك الكود مع أي شخص آخر."
        AlertDialog(
            onDismissRequest = { viewModel.dismissStudentRegistrationInvitation() },
            title = { Text("كود تسجيل الطالب", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("أرسل هذا الكود إلى $studentName ليُنشئ حسابه بنفسه ويرتبط بسجله الدراسي مباشرة.")
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = invitation.inviteCode,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 2.sp,
                            ),
                            textAlign = TextAlign.Center,
                        )
                    }
                    Text(
                        "صالح لمدة 72 ساعة ولمرة واحدة فقط. هذا الكود خاص بالطالب، ولا يستبدل كود ربط ولي الأمر.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            if (clipboard != null) {
                                clipboard.setPrimaryClip(ClipData.newPlainText("Madar student registration code", invitation.inviteCode))
                                Toast.makeText(context, "تم نسخ كود تسجيل الطالب", Toast.LENGTH_SHORT).show()
                            }
                        },
                    ) { Text("نسخ الكود") }
                    TextButton(
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(sendIntent, "مشاركة كود تسجيل الطالب"))
                            }.onFailure {
                                Toast.makeText(context, "تعذر فتح قائمة المشاركة.", Toast.LENGTH_SHORT).show()
                            }
                        },
                    ) { Text("مشاركة") }
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissStudentRegistrationInvitation() }) { Text("إغلاق") }
            },
        )
    }
}

@Composable
private fun StudentMessagingChannelsCard(threads: List<TeacherMessageThread>, isLoading: Boolean, error: String?, onOpenThread: (String) -> Unit, onRetry: () -> Unit) {
    val parentThread = threads.firstOrNull { !it.isStudentConversation }
    val studentThread = threads.firstOrNull { it.isStudentConversation }
    Surface(modifier = Modifier.fillMaxWidth().testTag("student_messaging_channels"), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)), tonalElevation = 1.dp) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.ChatBubbleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text("التواصل", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("محادثتان منفصلتان: مع الطالب ومع ولي الأمر", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (isLoading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else TextButton(onClick = onRetry) { Text("تحديث") }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            StudentMessagingChannelRow("محادثة ولي الأمر", parentThread?.let { it.unavailableReason ?: it.lastMessagePreview } ?: "لا توجد قناة ولي أمر مرتبطة بمدار فاملي", parentThread != null, { parentThread?.let { onOpenThread(it.id) } }, "student_parent_chat")
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            StudentMessagingChannelRow("محادثة الطالب", studentThread?.let { it.unavailableReason ?: it.lastMessagePreview } ?: "لا يوجد حساب طالب مرتبط بمدار فاملي", studentThread != null, { studentThread?.let { onOpenThread(it.id) } }, "student_direct_chat")
        }
    }
}

@Composable
private fun StudentMessagingChannelRow(title: String, subtitle: String, isAvailable: Boolean, onClick: () -> Unit, tag: String) {
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(enabled = isAvailable, onClick = onClick).testTag(tag).padding(horizontal = 8.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(42.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.ChatBubbleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = if (isAvailable) "فتح $title" else "غير متاح", tint = if (isAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
    }
}

private fun tabIcon(tab: StudentDetailTab): ImageVector = when (tab) {
    StudentDetailTab.OVERVIEW -> Icons.Default.Dashboard
    StudentDetailTab.ATTENDANCE -> Icons.Default.EventAvailable
    StudentDetailTab.RECITATIONS -> Icons.AutoMirrored.Filled.MenuBook
    StudentDetailTab.EXAMS -> Icons.Default.Quiz
    StudentDetailTab.HOMEWORK -> Icons.AutoMirrored.Filled.Assignment
    StudentDetailTab.PAYMENTS -> Icons.Default.Payments
    StudentDetailTab.MONTHLY_REPORT -> Icons.Default.Assessment
    StudentDetailTab.YEAR_PROGRESS -> Icons.Default.Timeline
}
