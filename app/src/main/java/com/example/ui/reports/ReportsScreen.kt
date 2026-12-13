package com.example.ui.reports

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.util.ReportExportArtifact
import com.example.util.ReportExportKind
import com.example.util.ReportsExportService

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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.auth.AccountSessionManager
import com.example.data.security.FinancialAuthorizationGrant
import com.example.data.security.FinancialAuthorizationScope
import com.example.data.security.SupabaseTeacherReauthenticator
import com.example.ui.components.OnlineInlineErrorBanner
import com.example.ui.components.OnlineStatusStateView
import com.example.ui.payments.FinancialPrivacyPinScreen
import com.example.ui.payments.PinScreenMode
import com.example.ui.theme.*
import com.example.util.FinancialExportUnauthorizedException
import java.time.Instant
import java.time.ZoneId

private data class PendingReportExport(
    val artifact: ReportExportArtifact,
    val kind: ReportExportKind,
    val teacherId: String?,
    val sessionEpoch: Long,
    val authorization: FinancialAuthorizationGrant?
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(
    onNavigateToStudentDetail: (String) -> Unit,
    viewModel: ReportsViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val observedSessionEpoch by AccountSessionManager.sessionEpochFlow.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val exportScope = rememberCoroutineScope()
    var showReportExportDialog by remember { mutableStateOf(false) }
    var isExportingReport by remember { mutableStateOf(false) }
    var pendingSaveExport by remember { mutableStateOf<PendingReportExport?>(null) }
    var pendingProtectedExportRequest by remember { mutableStateOf<Pair<ReportExportKind, Boolean>?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showDateRangePicker by remember { mutableStateOf(false) }
    var absenceConfirmTargets by remember { mutableStateOf<List<StudentDailyAttendance>?>(null) }
    var singleRecitationConfirmTarget by remember { mutableStateOf<StudentDailyRecitation?>(null) }
    var singleExamConfirmTarget by remember { mutableStateOf<StudentDailyExam?>(null) }
    var noPhoneStudentName by remember { mutableStateOf<String?>(null) }

    fun clearAndDeletePendingSave() {
        val pending = pendingSaveExport
        pendingSaveExport = null
        if (pending != null) {
            runCatching { pending.artifact.file.delete() }
        }
    }

    fun isPendingExportStillAuthorized(pending: PendingReportExport): Boolean {
        if (!ReportsExportService.isFinancialExport(pending.kind)) return true
        val currentTeacher = AccountSessionManager.getActiveTeacherId()
        val currentEpoch = AccountSessionManager.currentSessionEpoch()
        if (pending.teacherId.isNullOrBlank() || pending.teacherId != currentTeacher) return false
        if (pending.sessionEpoch != currentEpoch) return false
        val grant = pending.authorization ?: return false
        val manager = viewModel.pinManagerForExport() ?: return false
        return uiState.financialPrivacy.isUnlocked &&
            manager.validateAuthorization(grant, FinancialAuthorizationScope.FINANCIAL_EXPORT)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.refreshFinancialPrivacyState()
                Lifecycle.Event.ON_STOP -> {
                    pendingProtectedExportRequest = null
                    clearAndDeletePendingSave()
                    viewModel.lockFinanceTotals()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            pendingProtectedExportRequest = null
            clearAndDeletePendingSave()
            viewModel.lockFinanceTotals()
        }
    }

    LaunchedEffect(observedSessionEpoch) {
        pendingProtectedExportRequest = null
        clearAndDeletePendingSave()
        viewModel.lockFinanceTotals()
        viewModel.refreshFinancialPrivacyState()
    }

    LaunchedEffect(Unit) {
        viewModel.refreshFinancialPrivacyState()
        viewModel.refresh()
    }

    LaunchedEffect(uiState.notificationMessage) {
        uiState.notificationMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearNotificationMessage()
        }
    }

    fun copyExportToUri(uri: Uri?) {
        val pending = pendingSaveExport
        if (pending == null) return
        if (uri == null) {
            clearAndDeletePendingSave()
            return
        }
        if (!isPendingExportStillAuthorized(pending)) {
            clearAndDeletePendingSave()
            exportScope.launch {
                snackbarHostState.showSnackbar("انتهت صلاحية التصريح المالي قبل إتمام الحفظ. أعد إدخال رمز الخصوصية.")
            }
            return
        }
        exportScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("تعذر فتح ملف الحفظ.")
                    output.use { stream ->
                        pending.artifact.file.inputStream().use { input -> input.copyTo(stream) }
                    }
                }
                snackbarHostState.showSnackbar("تم حفظ ${pending.artifact.title} بنجاح.")
            } catch (error: Exception) {
                snackbarHostState.showSnackbar(
                    "تعذر حفظ التقرير: ${error.localizedMessage ?: "خطأ غير معروف"}"
                )
            } finally {
                pendingSaveExport = null
            }
        }
    }

    val pdfSaveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ReportsExportService.PDF_MIME),
        ::copyExportToUri
    )
    val xlsxSaveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ReportsExportService.XLSX_MIME),
        ::copyExportToUri
    )
    val zipSaveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ReportsExportService.ZIP_MIME),
        ::copyExportToUri
    )

    fun exportReport(kind: ReportExportKind, save: Boolean) {
        if (isExportingReport) return
        val requiresFinancialAuth = ReportsExportService.isFinancialExport(kind)
        val grant = if (requiresFinancialAuth) viewModel.activeExportAuthorizationOrNull() else null
        if (requiresFinancialAuth && (!uiState.financialPrivacy.isUnlocked || grant == null)) {
            showReportExportDialog = false
            pendingProtectedExportRequest = kind to save
            viewModel.requestFinanceUnlock()
            exportScope.launch {
                snackbarHostState.showSnackbar("أدخل رمز الخصوصية أولًا لتصدير هذا التقرير.")
            }
            return
        }
        val exportTeacherId = AccountSessionManager.getActiveTeacherId()
        val exportEpoch = AccountSessionManager.currentSessionEpoch()
        exportScope.launch {
            isExportingReport = true
            try {
                val artifact = withContext(Dispatchers.IO) {
                    ReportsExportService.generate(
                        context = context,
                        kind = kind,
                        state = uiState,
                        authorization = grant,
                        pinManager = viewModel.pinManagerForExport()
                    )
                }
                val stillAuthorized = !requiresFinancialAuth || (
                    !exportTeacherId.isNullOrBlank() &&
                        exportTeacherId == AccountSessionManager.getActiveTeacherId() &&
                        exportEpoch == AccountSessionManager.currentSessionEpoch() &&
                        viewModel.pinManagerForExport()?.validateAuthorization(
                            grant,
                            FinancialAuthorizationScope.FINANCIAL_EXPORT
                        ) == true
                    )
                if (!stillAuthorized) {
                    runCatching { artifact.file.delete() }
                    snackbarHostState.showSnackbar("تم إلغاء التصدير لتغير الجلسة أو انتهاء صلاحية التصريح المالي.")
                    return@launch
                }
                showReportExportDialog = false
                if (save) {
                    clearAndDeletePendingSave()
                    pendingSaveExport = PendingReportExport(
                        artifact = artifact,
                        kind = kind,
                        teacherId = exportTeacherId,
                        sessionEpoch = exportEpoch,
                        authorization = grant
                    )
                    when (artifact.mimeType) {
                        ReportsExportService.PDF_MIME -> pdfSaveLauncher.launch(artifact.file.name)
                        ReportsExportService.XLSX_MIME -> xlsxSaveLauncher.launch(artifact.file.name)
                        else -> zipSaveLauncher.launch(artifact.file.name)
                    }
                } else {
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        artifact.file
                    )
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = artifact.mimeType
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newUri(context.contentResolver, artifact.title, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, artifact.title))
                    snackbarHostState.showSnackbar("تم تجهيز التقرير للمشاركة.")
                }
            } catch (unauthorized: FinancialExportUnauthorizedException) {
                showReportExportDialog = false
                viewModel.lockFinanceTotals()
                viewModel.requestFinanceUnlock()
                snackbarHostState.showSnackbar(unauthorized.message ?: "يتطلب التصدير التحقق من رمز الخصوصية أولًا.")
            } catch (error: Exception) {
                snackbarHostState.showSnackbar(
                    "تعذر تجهيز التقرير: ${error.localizedMessage ?: "خطأ غير معروف"}"
                )
            } finally {
                isExportingReport = false
            }
        }
    }

    LaunchedEffect(uiState.financialPrivacy.isUnlocked) {
        val pending = pendingProtectedExportRequest
        if (uiState.financialPrivacy.isUnlocked && pending != null && viewModel.activeExportAuthorizationOrNull() != null) {
            pendingProtectedExportRequest = null
            exportReport(pending.first, pending.second)
        }
    }

    val hasReportEntities = uiState.students.isNotEmpty() || uiState.groups.isNotEmpty() || uiState.grades.isNotEmpty()

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("التقارير والإحصائيات", fontWeight = FontWeight.Black) },
                actions = {
                    IconButton(
                        onClick = viewModel::openQuickActionsHub,
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("top_bar_follow_up_button")
                    ) {
                        Icon(Icons.Default.NotificationsActive, contentDescription = "إجراءات المتابعة والإرسال")
                    }
                    IconButton(
                        onClick = { showReportExportDialog = true },
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("top_bar_export_button")
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = "تصدير التقارير")
                    }
                    if (uiState.selectedSection == ReportsSection.PERFORMANCE ||
                        uiState.selectedSection == ReportsSection.STUDENTS ||
                        uiState.selectedSection == ReportsSection.TOP_AND_AT_RISK ||
                        (uiState.selectedSection == ReportsSection.ATTENDANCE &&
                            uiState.selectedAttendanceSubTab == AttendanceSubTab.GROUP &&
                            uiState.groupReportMode == GroupReportMode.PERIOD)
                    ) {
                        IconButton(
                            onClick = { showDateRangePicker = true },
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("top_bar_period_button")
                        ) {
                            Icon(Icons.Default.DateRange, contentDescription = "فترة التقرير")
                        }
                    } else {
                        IconButton(
                            onClick = { showDatePicker = true },
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("top_bar_date_button")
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

                        // 1. Compact collapsible Teacher Snapshot Card
                        item(key = "section_compact_snapshot") {
                            CompactTeacherSnapshotCard(
                                summary = uiState.dashboardSummary,
                                currentMonthFinance = uiState.currentMonthFinanceSummary,
                                privacy = uiState.financialPrivacy,
                                isExpanded = uiState.isSnapshotExpanded,
                                pendingFollowUpCount = uiState.quickActionsData.absentCases.size + uiState.quickActionsData.todayIncompleteHomeworkCount,
                                onToggleExpand = viewModel::toggleSnapshotExpanded,
                                onOpenQuickActionsHub = viewModel::openQuickActionsHub,
                                onUnlockFinance = viewModel::requestFinanceUnlock,
                                onPickDateClick = { showDatePicker = true }
                            )
                        }

                        // 2. Compact dismissible Batch Delivery Status Banner (only when active)
                        uiState.lastBatchSummary?.let { batch ->
                            item(key = "section_batch_banner") {
                                BatchDeliveryStatusBanner(
                                    batch = batch,
                                    onDismiss = viewModel::clearBatchSummary,
                                    onRefresh = viewModel::refreshLastBatchDeliveryStatus
                                )
                            }
                        }

                        // 3. Consolidated Follow-up & Send Actions Trigger
                        item(key = "section_quick_actions_trigger") {
                            ReportsQuickActionsTriggerButton(
                                quickActionsData = uiState.quickActionsData,
                                onClick = viewModel::openQuickActionsHub
                            )
                        }

                        // 4. Scrollable 6-Section Navigation Tabs
                        item(key = "section_main_tabs") {
                            ReportsSectionTabBar(
                                selectedSection = uiState.selectedSection,
                                onSelectSection = viewModel::selectSection
                            )
                        }

                        // 5. Strictly Contextual Filter Bar for Active Section
                        item(key = "section_contextual_filters") {
                            ReportsContextualFilterBar(
                                uiState = uiState,
                                viewModel = viewModel,
                                onShowDatePicker = { showDatePicker = true },
                                onShowDateRangePicker = { showDateRangePicker = true }
                            )
                        }

                        // 6. Active Section Content ONLY
                        when (uiState.selectedSection) {
                            ReportsSection.ATTENDANCE -> {
                                when (uiState.selectedAttendanceSubTab) {
                                    AttendanceSubTab.GROUP -> {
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
                                    AttendanceSubTab.GRADE -> {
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
                                    AttendanceSubTab.TEACHER -> {
                                        teacherDailyReportContent(uiState, viewModel)
                                    }
                                }
                            }
                            ReportsSection.PERFORMANCE -> {
                                performanceSectionContent(uiState)
                            }
                            ReportsSection.STUDENTS -> {
                                studentReportContent(
                                    uiState = uiState,
                                    onNavigateToStudentDetail = onNavigateToStudentDetail,
                                    viewModel = viewModel
                                )
                            }
                            ReportsSection.TOP_AND_AT_RISK -> {
                                topAndAtRiskSectionContent(
                                    uiState = uiState,
                                    viewModel = viewModel,
                                    onNavigateToStudentDetail = onNavigateToStudentDetail
                                )
                            }
                            ReportsSection.FINANCE -> {
                                financeSectionContent(
                                    uiState = uiState,
                                    onUnlockClick = viewModel::requestFinanceUnlock,
                                    onLockClick = viewModel::lockFinanceTotals,
                                    onChangePinClick = viewModel::requestFinanceChangePin,
                                    onNavigateToStudentDetail = onNavigateToStudentDetail
                                )
                            }
                            ReportsSection.MONTHLY_EXPORT -> {
                                monthlyAndExportSectionContent(
                                    uiState = uiState,
                                    viewModel = viewModel,
                                    isExporting = isExportingReport,
                                    onExport = ::exportReport,
                                    onOpenExportDialog = { showReportExportDialog = true },
                                    onNavigateToStudentDetail = onNavigateToStudentDetail
                                )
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

    if (uiState.showQuickActionsHub) {
        ReportsQuickActionsHubSheet(
            quickActionsData = uiState.quickActionsData,
            selectedMonth = uiState.selectedMonth,
            selectedYear = uiState.selectedYear,
            totalStudents = uiState.students.size,
            onDismiss = viewModel::closeQuickActionsHub,
            onActionClick = { actionType ->
                viewModel.closeQuickActionsHub()
                viewModel.openQuickAction(actionType)
            }
        )
    }

    if (uiState.financialPrivacy.showPinScreen) {
        val pinMode = when (uiState.financialPrivacy.pinMode) {
            FinancePinMode.CREATE -> PinScreenMode.CREATE
            FinancePinMode.UNLOCK -> PinScreenMode.UNLOCK
            FinancePinMode.CHANGE -> PinScreenMode.CHANGE
        }
        val reauthenticator = remember { SupabaseTeacherReauthenticator() }
        FinancialPrivacyPinScreen(
            mode = pinMode,
            pinError = uiState.financialPrivacy.pinError,
            lockoutRemainingSeconds = uiState.financialPrivacy.lockoutRemainingSeconds,
            onRefreshLockout = viewModel::refreshPinLockout,
            onClearError = viewModel::clearFinancePinError,
            onDismiss = {
                pendingProtectedExportRequest = null
                viewModel.dismissPinScreen()
            },
            onCreatePin = viewModel::createFinancePin,
            onUnlock = viewModel::unlockFinancePin,
            onVerifyCurrentPin = viewModel::verifyFinancePin,
            onChangePin = viewModel::changeFinancePin,
            contextLabel = "إجماليات التحصيل والمالية",
            reauthenticator = reauthenticator,
            onResetPinWithVerifiedReauth = viewModel::resetFinancePinAfterReauth
        )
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

    if (showReportExportDialog) {
        ReportsExportDialog(
            state = uiState,
            isExporting = isExportingReport,
            onDismiss = { showReportExportDialog = false },
            onExport = ::exportReport
        )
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
