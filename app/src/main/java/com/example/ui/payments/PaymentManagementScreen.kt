package com.example.ui.payments

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.model.PaymentTransaction
import com.example.data.auth.AccountSessionManager
import com.example.data.security.SupabaseTeacherReauthenticator
import com.example.util.PaymentReceiptGenerator
import com.example.util.WhatsAppReceiptSharer
import java.time.format.TextStyle
import java.util.Locale

internal enum class PaymentsInnerTab(
    val titleAr: String,
    val testTagName: String
) {
    OVERVIEW("نظرة عامة", "payments_tab_overview"),
    STUDENTS("الطلاب والتحصيل", "payments_tab_students"),
    HISTORY("سجل حركة التحصيل", "payments_tab_history")
}

private sealed interface PendingUnlockedPaymentAction {
    data class CollectGroup(val summary: GroupCollectionSummary) : PendingUnlockedPaymentAction
    data class ShareReceipt(val transaction: PaymentTransaction) : PendingUnlockedPaymentAction
}

@Composable
fun PaymentManagementScreen(
    onNavigateBack: () -> Unit,
    viewModel: PaymentManagementViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val observedSessionEpoch by AccountSessionManager.sessionEpochFlow.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var selectedTab by remember { mutableStateOf(PaymentsInnerTab.OVERVIEW) }
    var rowForPayment by remember { mutableStateOf<PaymentCollectionRow?>(null) }
    var groupForConfirm by remember { mutableStateOf<GroupCollectionSummary?>(null) }
    var showGradeFeesPage by remember { mutableStateOf(false) }
    var activePinFlow by remember { mutableStateOf<PinScreenMode?>(null) }
    var pendingUnlockedAction by remember { mutableStateOf<PendingUnlockedPaymentAction?>(null) }

    fun clearProtectedPaymentOverlays() {
        pendingUnlockedAction = null
        groupForConfirm = null
        activePinFlow = null
    }

    fun openPinUnlockOrCreate() {
        viewModel.refreshPinState()
        viewModel.clearPinError()
        activePinFlow = if (viewModel.uiState.value.isPinConfigured) {
            PinScreenMode.UNLOCK
        } else {
            PinScreenMode.CREATE
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        viewModel.refreshPinState()
    }
    LaunchedEffect(observedSessionEpoch) {
        clearProtectedPaymentOverlays()
        viewModel.lockTotals()
        viewModel.refreshPinState()
    }
    LaunchedEffect(state.isTotalsUnlocked, activePinFlow, pendingUnlockedAction) {
        val pending = pendingUnlockedAction ?: return@LaunchedEffect
        if (activePinFlow != null || !state.isTotalsUnlocked || !viewModel.hasValidTotalsAuthorization()) {
            return@LaunchedEffect
        }
        pendingUnlockedAction = null
        when (pending) {
            is PendingUnlockedPaymentAction.CollectGroup -> {
                val targetRows = state.rows.filter { it.groupId == pending.summary.groupId }
                if (targetRows.isNotEmpty()) {
                    groupForConfirm = GroupCollectionSummary(
                        key = pending.summary.groupId ?: "__no_group__",
                        groupId = pending.summary.groupId,
                        groupName = pending.summary.groupName,
                        gradeName = pending.summary.gradeName,
                        rows = targetRows
                    )
                }
            }
            is PendingUnlockedPaymentAction.ShareReceipt -> {
                shareTransactionReceiptPdf(context, state, pending.transaction)
            }
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.refreshPinState()
                Lifecycle.Event.ON_STOP -> {
                    clearProtectedPaymentOverlays()
                    viewModel.lockTotals()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            clearProtectedPaymentOverlays()
            viewModel.lockTotals()
        }
    }

    val periodTitle = state.period.month.getDisplayName(TextStyle.FULL, Locale.forLanguageTag("ar")) + " " + state.period.year
    val reauthenticator = remember { SupabaseTeacherReauthenticator() }

    val activePinMode = activePinFlow
    if (activePinMode != null) {
        FinancialPrivacyPinScreen(
            mode = activePinMode,
            pinError = state.pinError,
            lockoutRemainingSeconds = state.pinLockoutRemainingSeconds,
            onRefreshLockout = viewModel::refreshPinState,
            onClearError = viewModel::clearPinError,
            onDismiss = {
                if (!viewModel.uiState.value.isTotalsUnlocked) {
                    pendingUnlockedAction = null
                }
                viewModel.clearPinError()
                activePinFlow = null
            },
            onCreatePin = { pin, confirmPin ->
                val ok = viewModel.setupTotalsPin(pin, confirmPin)
                if (ok) activePinFlow = null
                ok
            },
            onUnlock = { pin ->
                val ok = viewModel.unlockTotalsWithPin(pin)
                if (ok) activePinFlow = null
                ok
            },
            onVerifyCurrentPin = { currentPin -> viewModel.verifyCurrentPinForChange(currentPin) },
            onChangePin = { currentPin, newPin, confirmPin ->
                val ok = viewModel.changeTotalsPin(currentPin, newPin, confirmPin)
                if (ok) activePinFlow = null
                ok
            },
            contextLabel = "إجماليات التحصيل",
            reauthenticator = reauthenticator,
            onResetPinWithVerifiedReauth = {
                pendingUnlockedAction = null
                viewModel.resetTotalsPinAfterReauth()
                activePinFlow = PinScreenMode.CREATE
            }
        )
        return
    }

    if (showGradeFeesPage) {
        val activeStudentCountsByGrade = remember(state.students) {
            state.students.filter { it.deletedAt == null }.groupingBy { it.gradeId }.eachCount()
        }
        GradeMonthlyFeesScreen(
            periodTitle = periodTitle,
            availableStages = state.availableStages,
            grades = state.grades,
            gradeFees = state.gradeFees,
            activeStudentCountsByGrade = activeStudentCountsByGrade,
            savingGradeId = state.savingGradeFeeId,
            isBusy = state.isApplyingGradeFee,
            statusMessage = state.gradeFeesMessage,
            errorMessage = state.gradeFeesError,
            onRefreshFees = viewModel::refreshGradeMonthlyFees,
            onPreviousMonth = viewModel::previousMonth,
            onNextMonth = viewModel::nextMonth,
            onSaveAndApplyGradeFee = viewModel::applyGradeFeeForGradeAndPeriod,
            onRetryGradeSync = viewModel::retryGradeMonthlyFeeSync,
            onBack = {
                viewModel.clearMessage()
                showGradeFeesPage = false
            }
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("payment_management_screen")
        ) {
            PaymentsScreenHeader(
                periodTitle = periodTitle,
                isLoading = state.isLoading,
                onNavigateBack = onNavigateBack,
                onRefresh = viewModel::refresh,
                onPreviousMonth = viewModel::previousMonth,
                onNextMonth = viewModel::nextMonth
            )

            GradeSubscriptionsEntryCard(
                configuredCount = state.grades.count { state.gradeFees.containsKey(it.id) },
                totalGradesCount = state.grades.size,
                onClick = {
                    viewModel.clearMessage()
                    showGradeFeesPage = true
                }
            )

            PaymentsTabBar(
                selectedTab = selectedTab,
                onSelectTab = { selectedTab = it }
            )

            if (state.isLoading && state.rows.isEmpty()) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            state.message?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = msg,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            state.error?.let { err ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selectedTab) {
                    PaymentsInnerTab.OVERVIEW -> PaymentOverviewTab(
                        state = state,
                        periodTitle = periodTitle,
                        onRequestCollectGroup = { summary ->
                            if (!state.isTotalsUnlocked || !viewModel.hasValidTotalsAuthorization()) {
                                pendingUnlockedAction = PendingUnlockedPaymentAction.CollectGroup(summary)
                                openPinUnlockOrCreate()
                            } else {
                                val targetRows = state.rows.filter { it.groupId == summary.groupId }
                                if (targetRows.isNotEmpty()) {
                                    groupForConfirm = GroupCollectionSummary(
                                        key = summary.groupId ?: "__no_group__",
                                        groupId = summary.groupId,
                                        groupName = summary.groupName,
                                        gradeName = summary.gradeName,
                                        rows = targetRows
                                    )
                                }
                            }
                        },
                        onToggleTotalsPrivacy = {
                            if (state.isTotalsUnlocked) {
                                clearProtectedPaymentOverlays()
                                viewModel.lockTotals()
                            } else {
                                pendingUnlockedAction = null
                                openPinUnlockOrCreate()
                            }
                        },
                        onOpenChangePin = {
                            pendingUnlockedAction = null
                            viewModel.refreshPinState()
                            viewModel.clearPinError()
                            activePinFlow = PinScreenMode.CHANGE
                        }
                    )
                    PaymentsInnerTab.STUDENTS -> PaymentStudentsTab(
                        state = state,
                        onSearchChange = viewModel::updateSearchQuery,
                        onSelectGrade = viewModel::selectGrade,
                        onSelectGroup = viewModel::selectGroup,
                        onSelectStatusFilter = viewModel::selectStatusFilter,
                        onToggleOverdueOnly = viewModel::toggleOverdueOnly,
                        onRequestRecordPayment = { row -> rowForPayment = row }
                    )
                    PaymentsInnerTab.HISTORY -> PaymentHistoryTab(
                        state = state,
                        onRequestShareReceipt = { transaction ->
                            if (!state.isTotalsUnlocked || !viewModel.hasValidTotalsAuthorization()) {
                                pendingUnlockedAction = PendingUnlockedPaymentAction.ShareReceipt(transaction)
                                openPinUnlockOrCreate()
                            } else {
                                shareTransactionReceiptPdf(context, state, transaction)
                            }
                        }
                    )
                }
            }
        }
    }

    rowForPayment?.let { row ->
        RecordPaymentBottomSheet(
            row = row,
            busy = state.isProcessing,
            onDismiss = { rowForPayment = null },
            onConfirm = { amount, method, note ->
                viewModel.recordPayment(row, amount, method, note)
                rowForPayment = null
            }
        )
    }

    groupForConfirm?.let { summary ->
        GroupCollectConfirmDialog(
            summary = summary,
            isTotalsUnlocked = state.isTotalsUnlocked,
            busy = state.processingGroupId != null,
            onDismiss = { groupForConfirm = null },
            onConfirm = {
                if (state.isTotalsUnlocked && viewModel.hasValidTotalsAuthorization()) {
                    viewModel.collectGroup(summary.groupId)
                    groupForConfirm = null
                } else {
                    groupForConfirm = null
                    pendingUnlockedAction = PendingUnlockedPaymentAction.CollectGroup(summary)
                    openPinUnlockOrCreate()
                }
            }
        )
    }
}

@Composable
private fun PaymentsScreenHeader(
    periodTitle: String,
    isLoading: Boolean,
    onNavigateBack: () -> Unit,
    onRefresh: () -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onNavigateBack,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "الحسابات والتحصيل",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "لوحة الأرصدة والدفعات وسجل التحصيل",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = onRefresh,
                enabled = !isLoading,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("payments_refresh_btn")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "تحديث")
            }
        }

        // Elegant Month & Year selector
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onPreviousMonth,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("payments_prev_month_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "الشهر السابق")
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = periodTitle,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "فترة التحصيل",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(
                    onClick = onNextMonth,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("payments_next_month_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "الشهر التالي")
                }
            }
        }
    }
}

@Composable
private fun GradeSubscriptionsEntryCard(
    configuredCount: Int,
    totalGradesCount: Int,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .heightIn(min = 52.dp)
            .testTag("open_grade_subscriptions_btn")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.School,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "إعداد اشتراكات الصفوف",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (totalGradesCount > 0) {
                        "تحديد أسعار الصفوف ($configuredCount من $totalGradesCount محدد)"
                    } else {
                        "تحديد الاشتراك الشهري لكل صف"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "فتح إعداد اشتراكات الصفوف",
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun PaymentsTabBar(
    selectedTab: PaymentsInnerTab,
    onSelectTab: (PaymentsInnerTab) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PaymentsInnerTab.entries.forEach { tab ->
                val isSelected = selectedTab == tab
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0f),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .semantics { selected = isSelected }
                        .clickable(role = Role.Tab) { onSelectTab(tab) }
                        .testTag(tab.testTagName)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.titleAr,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupCollectConfirmDialog(
    summary: GroupCollectionSummary,
    isTotalsUnlocked: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .widthIn(max = 420.dp)
            .testTag("group_collect_confirm_dialog"),
        title = { Text("تأكيد تحصيل المجموعة", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("المجموعة: ${summary.groupName} (${summary.gradeName})")
                if (!isTotalsUnlocked) {
                    Text(
                        text = "يرجى التحقق من رمز الخصوصية أولًا لعرض المبلغ وتأكيد التحصيل.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Text("الطلاب المطلوب تحصيلهم: ${summary.pendingCount} طالب")
                    if (summary.skippedPaidCount > 0) {
                        Text(
                            text = "سيتم استثناء ${summary.skippedPaidCount} طالب مسدد بالكامل تلقائيًا.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    Text(
                        text = "إجمالي المبلغ الذي سيتم تحصيله: ${formatMoneyPlain(summary.totalRemaining)} ج.م",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = isTotalsUnlocked && !busy && summary.totalRemaining > 0.0001,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_group_collect_btn")
            ) {
                Text("تأكيد تحصيل المجموعة")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !busy,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("إلغاء")
            }
        }
    )
}


private fun shareTransactionReceiptPdf(
    context: Context,
    state: PaymentManagementUiState,
    transaction: PaymentTransaction
) {
    val studentRow = state.rows.firstOrNull { it.student.studentId == transaction.studentId }
    val paidBefore = state.transactions.filter {
        it.studentId == transaction.studentId &&
            it.year == transaction.year &&
            it.month == transaction.month &&
            it.createdAt < transaction.createdAt
    }.sumOf { it.amount }
    val receipt = PaymentReceiptGenerator.generate(
        context,
        transaction,
        studentRow?.student?.fullName ?: "طالب",
        studentRow?.gradeName ?: "غير محدد",
        studentRow?.groupName ?: "بدون مجموعة",
        studentRow?.dueAmount ?: (paidBefore + transaction.amount),
        paidBefore
    )
    receipt.onSuccess { file ->
        val opened = WhatsAppReceiptSharer.shareReceiptViaChooser(
            context,
            file.absolutePath,
            "application/pdf",
            "إيصال تحصيل الطالب ${studentRow?.student?.fullName.orEmpty()}"
        )
        Toast.makeText(
            context,
            if (opened) "تم تجهيز الإيصال للمشاركة" else "تم حفظ الإيصال: ${file.name}",
            Toast.LENGTH_LONG
        ).show()
    }.onFailure { error ->
        Toast.makeText(
            context,
            error.localizedMessage ?: "تعذر إنشاء الإيصال.",
            Toast.LENGTH_LONG
        ).show()
    }
}
