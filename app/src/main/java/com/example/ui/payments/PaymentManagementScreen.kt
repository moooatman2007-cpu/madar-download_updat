package com.example.ui.payments

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.model.PaymentTransaction
import com.example.util.PaymentReceiptGenerator
import com.example.util.WhatsAppReceiptSharer
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun PaymentManagementScreen(onNavigateBack: () -> Unit, viewModel: PaymentManagementViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var rowForPayment by remember { mutableStateOf<PaymentCollectionRow?>(null) }
    var rowForDue by remember { mutableStateOf<PaymentCollectionRow?>(null) }
    var gradeMenu by remember { mutableStateOf(false) }
    var groupMenu by remember { mutableStateOf(false) }

    val filteredByScope = state.rows.filter { row ->
        (state.selectedGradeId == null || row.student.gradeId == state.selectedGradeId) &&
            (state.selectedGroupId == null || row.groupId == state.selectedGroupId)
    }
    val rows = if (state.showOverdueOnly) filteredByScope.filter { it.dueAmount > 0.0 && it.remainingAmount > 0.0001 } else filteredByScope
    val grouped = rows.groupBy { it.groupId ?: "__no_group__" }.toList().sortedBy { it.second.firstOrNull()?.groupName.orEmpty() }
    val totalDue = rows.sumOf { it.dueAmount }
    val totalPaid = rows.sumOf { it.paidAmount }
    val totalRemaining = rows.sumOf { it.remainingAmount }
    val overdueCount = rows.count { it.dueAmount > 0.0 && it.remainingAmount > 0.0001 }
    val periodTitle = state.period.month.getDisplayName(TextStyle.FULL, Locale("ar")) + " " + state.period.year

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") }
                Column(Modifier.weight(1f)) {
                    Text("الحسابات والتحصيل", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("الدفعات والأرصدة وكشف التحصيل", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = viewModel::refresh, enabled = !state.isLoading) { Icon(Icons.Default.Refresh, contentDescription = "تحديث") }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Card(shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            IconButton(onClick = viewModel::previousMonth) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "الشهر السابق") }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(periodTitle, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text("فترة التحصيل", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = viewModel::nextMonth) { Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "الشهر التالي") }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FinanceTotal("المستحق", totalDue, Modifier.weight(1f))
                        FinanceTotal("المحصّل", totalPaid, Modifier.weight(1f))
                        FinanceTotal("المتبقي", totalRemaining, Modifier.weight(1f))
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f))) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text("الطلاب المتأخرون", fontWeight = FontWeight.Bold)
                                Text("طلاب عليهم متبقي في الفترة المحددة", style = MaterialTheme.typography.bodySmall)
                            }
                            Text(overdueCount.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = state.showOverdueOnly,
                            onClick = viewModel::toggleOverdueOnly,
                            label = { Text("المتأخرين فقط") },
                            modifier = Modifier.testTag("payments_overdue_filter")
                        )
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) {
                            OutlinedButton(onClick = { gradeMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(state.grades.firstOrNull { it.id == state.selectedGradeId }?.name ?: "كل الصفوف", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            DropdownMenu(expanded = gradeMenu, onDismissRequest = { gradeMenu = false }) {
                                DropdownMenuItem(text = { Text("كل الصفوف") }, onClick = { viewModel.selectGrade(null); gradeMenu = false })
                                state.grades.forEach { grade -> DropdownMenuItem(text = { Text(grade.name) }, onClick = { viewModel.selectGrade(grade.id); gradeMenu = false }) }
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            OutlinedButton(onClick = { groupMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(state.groups.firstOrNull { it.id == state.selectedGroupId }?.name ?: "كل المجموعات", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            DropdownMenu(expanded = groupMenu, onDismissRequest = { groupMenu = false }) {
                                DropdownMenuItem(text = { Text("كل المجموعات") }, onClick = { viewModel.selectGroup(null); groupMenu = false })
                                state.groups.forEach { group -> DropdownMenuItem(text = { Text(group.name) }, onClick = { viewModel.selectGroup(group.id); groupMenu = false }) }
                            }
                        }
                    }
                }
                if (state.isLoading && rows.isEmpty()) item { CircularProgressIndicator(Modifier.padding(20.dp)) }
                state.message?.let { item { Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth().padding(6.dp)) } }
                state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth().padding(6.dp)) } }

                item { Text("كشف التحصيل حسب المجموعة والصف", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(grouped, key = { it.first }) { group ->
                    val groupId = group.second.firstOrNull()?.groupId
                    val groupTitle = group.second.firstOrNull()?.groupName ?: "بدون مجموعة"
                    val groupDue = group.second.sumOf { it.dueAmount }
                    val groupPaid = group.second.sumOf { it.paidAmount }
                    val groupRemaining = group.second.sumOf { it.remainingAmount }
                    val busy = state.processingGroupId == (groupId ?: "__ungrouped__")
                    Card(shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(groupTitle, fontWeight = FontWeight.Bold)
                            Text(group.second.firstOrNull()?.gradeName ?: "صف غير محدد", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(members.firstOrNull()?.gradeName ?: "صف غير محدد", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("الطلاب: " + group.second.size + " • المستحق: " + money(groupDue) + " ج.م", style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("المحصّل " + money(groupPaid), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                                Text("المتبقي " + money(groupRemaining), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                            }
                            Button(
                                onClick = { viewModel.collectGroup(groupId) },
                                enabled = groupRemaining > 0.0001 && state.processingGroupId == null,
                                modifier = Modifier.fillMaxWidth().testTag("collect_group_" + group.first)
                            ) {
                                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                else Icon(Icons.Default.Payments, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("تحصيل المجموعة واستثناء المسددين")
                            }
                        }
                    }
                }

                item { Text("الطلاب والمتبقي عليهم", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(rows, key = { it.student.studentId }) { row ->
                    StudentPaymentCard(row, state.isProcessing, { rowForPayment = row }, { rowForDue = row })
                }

                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ReceiptLong, contentDescription = null)
                        Spacer(Modifier.width(7.dp))
                        Text("سجل حركة التحصيل", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                }
                items(state.transactions, key = { it.transactionId }) { transaction ->
                    val studentRow = state.rows.firstOrNull { it.student.studentId == transaction.studentId }
                    TransactionCard(transaction, studentRow?.student?.fullName ?: "طالب") {
                        val paidBefore = state.transactions.filter {
                            it.studentId == transaction.studentId && it.year == transaction.year &&
                                it.month == transaction.month && it.createdAt < transaction.createdAt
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
                                context, file.absolutePath, "application/pdf",
                                "إيصال تحصيل الطالب " + (studentRow?.student?.fullName ?: "")
                            )
                            Toast.makeText(context, if (opened) "تم تجهيز الإيصال للمشاركة" else "تم حفظ الإيصال: " + file.name, Toast.LENGTH_LONG).show()
                        }.onFailure { error ->
                            Toast.makeText(context, error.localizedMessage ?: "تعذر إنشاء الإيصال.", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
    }

    rowForPayment?.let { row ->
        RecordPaymentDialog(row, state.isProcessing, { rowForPayment = null }) { amount, method, note ->
            viewModel.recordPayment(row, amount, method, note)
            rowForPayment = null
        }
    }
    rowForDue?.let { row ->
        DueAmountDialog(row, state.isProcessing, { rowForDue = null }) { amount ->
            viewModel.updateMonthlyDue(row, amount)
            rowForDue = null
        }
    }
}

@Composable
private fun FinanceTotal(label: String, value: Double, modifier: Modifier = Modifier) {
    Card(modifier = modifier, shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelSmall)
            Text(money(value), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
            Text("ج.م", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun StudentPaymentCard(row: PaymentCollectionRow, busy: Boolean, onPayment: () -> Unit, onEditDue: () -> Unit) {
    Card(shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.student.fullName, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(row.gradeName + " • " + row.groupName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val status = when {
                    row.dueAmount <= 0.0 -> "لم يحدد المستحق"
                    row.remainingAmount <= 0.0001 -> "مسدد"
                    row.paidAmount > 0.0 -> "جزئي"
                    else -> "غير مسدد"
                }
                Text(status, color = if (row.remainingAmount <= 0.0001 && row.dueAmount > 0.0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("مستحق " + money(row.dueAmount), style = MaterialTheme.typography.labelSmall)
                Text("مدفوع " + money(row.paidAmount), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text("باقي " + money(row.remainingAmount), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onPayment, enabled = !busy && row.remainingAmount > 0.0001, modifier = Modifier.weight(1f)) { Text("تسجيل دفعة") }
                OutlinedButton(onClick = onEditDue, enabled = !busy) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تعديل المستحق")
                }
            }
        }
    }
}

@Composable
private fun TransactionCard(transaction: PaymentTransaction, studentName: String, onShare: () -> Unit) {
    Card(shape = RoundedCornerShape(13.dp)) {
        Column(Modifier.fillMaxWidth().padding(11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(studentName, fontWeight = FontWeight.Bold)
                    Text(transaction.paidAt.take(16).replace('T', ' ') + " • " + paymentMethodName(transaction.paymentMethod), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("+" + money(transaction.amount) + " ج.م", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
            transaction.note?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            TextButton(onClick = onShare) {
                Icon(Icons.Default.ReceiptLong, contentDescription = null)
                Spacer(Modifier.width(5.dp))
                Text("حفظ / مشاركة الإيصال PDF")
            }
        }
    }
}

@Composable
private fun RecordPaymentDialog(
    row: PaymentCollectionRow,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Double, String, String?) -> Unit
) {
    var amountText by remember(row.student.studentId, row.remainingAmount) { mutableStateOf(String.format(Locale.US, "%.2f", row.remainingAmount)) }
    var method by remember { mutableStateOf("cash") }
    var note by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val amount = amountText.toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تسجيل دفعة - " + row.student.fullName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("المتبقي: " + money(row.remainingAmount) + " ج.م")
                OutlinedTextField(amountText, { amountText = it }, label = { Text("مبلغ الدفعة") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                Box {
                    OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) { Text(paymentMethodName(method)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        listOf("cash" to "نقدي", "bank_transfer" to "تحويل بنكي", "mobile_wallet" to "محفظة إلكترونية", "other" to "أخرى").forEach { choice ->
                            DropdownMenuItem(text = { Text(choice.second) }, onClick = { method = choice.first; menu = false })
                        }
                    }
                }
                OutlinedTextField(note, { note = it }, label = { Text("ملاحظات (اختياري)") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = { amount?.let { onConfirm(it, method, note.trim().ifBlank { null }) } }, enabled = !busy && amount != null && amount > 0.0 && amount <= row.remainingAmount + 0.0001) {
                Text("تأكيد التحصيل")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("إلغاء") } }
    )
}

@Composable
private fun DueAmountDialog(row: PaymentCollectionRow, busy: Boolean, onDismiss: () -> Unit, onConfirm: (Double) -> Unit) {
    var amountText by remember(row.student.studentId, row.dueAmount) { mutableStateOf(String.format(Locale.US, "%.2f", row.dueAmount)) }
    val amount = amountText.toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تعديل المستحق الشهري") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("لا يمكن جعل المستحق أقل من إجمالي المبلغ الذي تم تحصيله.")
                OutlinedTextField(amountText, { amountText = it }, label = { Text("قيمة الاشتراك") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            }
        },
        confirmButton = { Button(onClick = { amount?.let(onConfirm) }, enabled = !busy && amount != null && amount >= row.paidAmount) { Text("حفظ القيمة") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("إلغاء") } }
    )
}

private fun money(value: Double): String = String.format(Locale.US, "%.2f", value)
private fun paymentMethodName(method: String): String = when (method) {
    "cash" -> "نقدي"
    "bank_transfer" -> "تحويل بنكي"
    "mobile_wallet" -> "محفظة إلكترونية"
    else -> "أخرى"
}
