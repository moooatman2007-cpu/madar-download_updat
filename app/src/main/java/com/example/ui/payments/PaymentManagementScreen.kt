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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.model.PaymentTransaction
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

@Composable
fun PaymentManagementScreen(
    onNavigateBack: () -> Unit,
    viewModel: PaymentManagementViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedTab by remember { mutableStateOf(PaymentsInnerTab.OVERVIEW) }
    var rowForPayment by remember { mutableStateOf<PaymentCollectionRow?>(null) }
    var groupForConfirm by remember { mutableStateOf<GroupCollectionSummary?>(null) }

    val periodTitle = state.period.month.getDisplayName(TextStyle.FULL, Locale.forLanguageTag("ar")) + " " + state.period.year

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
                        isAmountsUnlocked = true,
                        periodTitle = periodTitle,
                        onRequestCollectGroup = { summary ->
                            val targetRows = state.rows.filter { it.groupId == summary.groupId }
                            if (targetRows.isNotEmpty()) {
                                groupForConfirm = GroupCollectionSummary(
                                    key = summary.groupId ?: "__no_group__",
                                    groupId = summary.groupId,
                                    groupName = targetRows.first().groupName,
                                    gradeName = targetRows.first().gradeName,
                                    rows = targetRows
                                )
                            }
                        }
                    )
                    PaymentsInnerTab.STUDENTS -> PaymentStudentsTab(
                        state = state,
                        onSearchChange = viewModel::updateSearchQuery,
                        onSelectStage = viewModel::selectStage,
                        onSelectGrade = viewModel::selectGrade,
                        onSelectGroup = viewModel::selectGroup,
                        onSelectStatusFilter = viewModel::selectStatusFilter,
                        onToggleOverdueOnly = viewModel::toggleOverdueOnly,
                        onRequestRecordPayment = { row -> rowForPayment = row },
                        onSelectSubscriptionStage = viewModel::selectSubscriptionStage,
                        onSelectSubscriptionGrade = viewModel::selectSubscriptionGrade,
                        onSubscriptionFeeChange = viewModel::updateSubscriptionFeeInput,
                        onApplyGradeFee = viewModel::applyGradeFeeForCurrentPeriod
                    )
                    PaymentsInnerTab.HISTORY -> PaymentHistoryTab(
                        state = state,
                        isAmountsUnlocked = true,
                        onRequestShareReceipt = { transaction ->
                            shareTransactionReceiptPdf(context, state, transaction)
                        }
                    )
                }
            }
        }
    }

    rowForPayment?.let { row ->
        RecordPaymentDialog(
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
            busy = state.processingGroupId != null,
            onDismiss = { groupForConfirm = null },
            onConfirm = {
                viewModel.collectGroup(summary.groupId)
                groupForConfirm = null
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
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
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
            .widthIn(max = 420.dp),
        title = { Text("تأكيد تحصيل المجموعة", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("المجموعة: ${summary.groupName} (${summary.gradeName})")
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
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !busy && summary.totalRemaining > 0.0001,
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

@Composable
private fun RecordPaymentDialog(
    row: PaymentCollectionRow,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Double?, String, String?) -> Unit
) {
    var amountText by remember(row.student.studentId) { mutableStateOf("") }
    var method by remember { mutableStateOf("cash") }
    var note by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val amount = amountText.toDoubleOrNull()
    val isValid = amountText.isBlank() || (amount != null && amount > 0.0 && amount <= row.remainingAmount + 0.0001)

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .widthIn(max = 420.dp),
        title = { Text("تسجيل دفع - ${row.student.fullName}", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("الاشتراك الشهري: ${formatMoneyPlain(row.dueAmount)} ج.م")
                Text("المدفوع سابقًا: ${formatMoneyPlain(row.paidAmount)} ج.م")
                Text("المتبقي الحالي: ${formatMoneyPlain(row.remainingAmount)} ج.م", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("المبلغ المستلم الآن (اتركه فارغًا لتحصيل المتبقي)") },
                    placeholder = { Text(formatMoneyPlain(row.remainingAmount)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("record_payment_amount_input")
                )

                OutlinedButton(
                    onClick = { amountText = formatMoneyPlain(row.remainingAmount) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("تحصيل المتبقي كاملًا (${formatMoneyPlain(row.remainingAmount)} ج.م)")
                }

                Box {
                    OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(paymentMethodLabel(method))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        listOf(
                            "cash" to "نقدي",
                            "bank_transfer" to "تحويل بنكي",
                            "mobile_wallet" to "محفظة إلكترونية",
                            "other" to "أخرى"
                        ).forEach { choice ->
                            DropdownMenuItem(
                                text = { Text(choice.second) },
                                onClick = { method = choice.first; menu = false }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("ملاحظات (اختياري)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("record_payment_note_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(amountText.toDoubleOrNull(), method, note.trim().ifBlank { null }) },
                enabled = !busy && isValid,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("record_payment_confirm_btn")
            ) {
                Text("تأكيد الدفع")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("إلغاء")
            }
        }
    )
}

@Composable
private fun DueAmountDialog(
    row: PaymentCollectionRow,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit
) {
    var amountText by remember(row.student.studentId, row.dueAmount) {
        mutableStateOf(formatMoneyPlain(row.dueAmount))
    }
    val amount = amountText.toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .widthIn(max = 420.dp),
        title = { Text("تعديل المستحق الشهري", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("لا يمكن جعل المستحق أقل من إجمالي المبلغ الذي تم تحصيله.")
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("قيمة الاشتراك") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_due_amount_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { amount?.let(onConfirm) },
                enabled = !busy && amount != null && amount >= row.paidAmount,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("edit_due_confirm_btn")
            ) {
                Text("حفظ القيمة")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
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
