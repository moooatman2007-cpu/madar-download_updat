package com.example.ui.reports

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.HomeworkStatus
import com.example.core.model.NotificationDeliveryStatus
import com.example.core.model.Student
import com.example.ui.components.StudentAvatar
import com.example.ui.theme.*
import java.util.Locale

private data class QuickActionListEntry(
    val sourceId: String,
    val student: Student,
    val title: String,
    val subtitle: String,
    val date: String,
    val isSelectable: Boolean,
    val isAlreadySent: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsQuickActionSheet(
    actionType: QuickActionType,
    uiState: ReportsUiState,
    viewModel: ReportsViewModel,
    onNavigateToStudentDetail: (String) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(enabled = true) {
        if (!uiState.isSendingNotification) onDismiss()
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showConfirmDialog by remember { mutableStateOf(false) }
    LaunchedEffect(actionType) { viewModel.clearBatchSummary() }

    ModalBottomSheet(
        onDismissRequest = { if (!uiState.isSendingNotification) onDismiss() },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        if (actionType == QuickActionType.MONTHLY_REPORTS) {
            MonthlyQuickActionSheetContent(
                uiState = uiState,
                viewModel = viewModel,
                onNavigateToStudentDetail = { studentId ->
                    onDismiss()
                    onNavigateToStudentDetail(studentId)
                },
                onOpenDetailedMonthlyTab = {
                    viewModel.setMonthlyReportMode(true)
                    onDismiss()
                },
                onDismiss = onDismiss
            )
        } else {
            val entries = remember(actionType, uiState.quickActionsData, uiState.alreadySentSourceIds) {
                when (actionType) {
                    QuickActionType.ABSENCE -> uiState.quickActionsData.absentCases.mapNotNull { item ->
                        val attId = item.attendance?.attendanceId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        QuickActionListEntry(
                            sourceId = attId,
                            student = item.student,
                            title = item.student.fullName,
                            subtitle = item.note?.takeIf { it.isNotBlank() } ?: "غائب مسجل",
                            date = item.attendance.date,
                            isSelectable = item.student.parentPhone.isNotBlank(),
                            isAlreadySent = attId in uiState.alreadySentSourceIds
                        )
                    }
                    QuickActionType.RECITATION -> uiState.quickActionsData.recitationCases.mapNotNull { item ->
                        val recId = item.recitation.recitationId.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        QuickActionListEntry(
                            sourceId = recId,
                            student = item.student,
                            title = item.student.fullName,
                            subtitle = "${item.recitation.title} • ${item.recitation.score}/${item.recitation.maxScore}",
                            date = item.recitation.date,
                            isSelectable = item.student.parentPhone.isNotBlank(),
                            isAlreadySent = recId in uiState.alreadySentSourceIds
                        )
                    }
                    QuickActionType.EXAM -> uiState.quickActionsData.examCases.mapNotNull { item ->
                        val exId = item.exam.examId.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        QuickActionListEntry(
                            sourceId = exId,
                            student = item.student,
                            title = item.student.fullName,
                            subtitle = "${item.exam.examName} • ${item.exam.score}/${item.exam.maxScore}",
                            date = item.exam.date,
                            isSelectable = item.student.parentPhone.isNotBlank(),
                            isAlreadySent = exId in uiState.alreadySentSourceIds
                        )
                    }
                    QuickActionType.INCOMPLETE_HOMEWORK -> uiState.quickActionsData.incompleteHomeworkCases
                        .filter { it.homework.status == HomeworkStatus.NOT_COMPLETED && it.homework.homeworkId.isNotBlank() }
                        .map { item ->
                            QuickActionListEntry(
                                sourceId = item.homework.homeworkId,
                                student = item.student,
                                title = item.student.fullName,
                                subtitle = "${item.homework.title} • ${item.homework.status.labelAr}",
                                date = item.homework.date,
                                isSelectable = item.student.parentPhone.isNotBlank(),
                                isAlreadySent = item.homework.homeworkId in uiState.alreadySentSourceIds
                            )
                        }
                    QuickActionType.MONTHLY_REPORTS -> emptyList()
                }
            }

            val selectableIds = remember(entries) {
                entries.filter { it.isSelectable && !it.isAlreadySent }.map { it.sourceId }.toSet()
            }
            var selectedIds by remember(actionType, entries.map { it.sourceId }) {
                mutableStateOf(selectableIds)
            }

            val accentColor = when (actionType) {
                QuickActionType.ABSENCE -> DangerRed
                QuickActionType.RECITATION -> EmeraldGreen
                QuickActionType.EXAM -> PrimaryIndigo
                QuickActionType.INCOMPLETE_HOMEWORK -> WarmAmber
                QuickActionType.MONTHLY_REPORTS -> VioletPurple
            }

            val missingPhoneCount = entries.count { !it.isSelectable }
            val alreadySentCount = entries.count { it.isAlreadySent }
            val selectedCount = selectedIds.size

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = Dimens.Spacing16, vertical = Dimens.Spacing8)
                    .testTag("quick_action_sheet_${actionType.name.lowercase()}"),
                verticalArrangement = Arrangement.spacedBy(Dimens.Spacing12)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = actionType.titleAr,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (actionType == QuickActionType.ABSENCE) {
                                "الحالات الفعلية المسجلة كغائب في تاريخ ${uiState.selectedDate}"
                            } else {
                                "راجع النتائج المحددة قبل إرسال إشعارات واتساب لأولياء الأمور"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { if (!uiState.isSendingNotification) onDismiss() },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "إغلاق")
                    }
                }

                if (actionType != QuickActionType.ABSENCE) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickActionScope.entries.forEach { scope ->
                            FilterChip(
                                selected = uiState.quickActionScope == scope,
                                onClick = { viewModel.setQuickActionScope(scope) },
                                label = { Text(scope.labelAr, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            )
                        }
                    }
                }

                if (entries.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(Dimens.Radius12),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "المحدد: $selectedCount / ${entries.size} • بدون هاتف: $missingPhoneCount",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            TextButton(
                                onClick = {
                                    selectedIds = if (selectedIds.size == selectableIds.size) emptySet() else selectableIds
                                },
                                enabled = selectableIds.isNotEmpty() && !uiState.isSendingNotification,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Text(if (selectedIds.size == selectableIds.size) "إلغاء التحديد" else "تحديد الكل")
                            }
                        }
                    }
                }

                if (entries.isEmpty()) {
                    EmptyState(
                        message = when (actionType) {
                            QuickActionType.ABSENCE -> "لا توجد حالات غياب مسجلة في تاريخ ${uiState.selectedDate}"
                            QuickActionType.RECITATION -> "لا توجد تسميعات مسجلة في النطاق المحدد"
                            QuickActionType.EXAM -> "لا توجد امتحانات مسجلة في النطاق المحدد"
                            QuickActionType.INCOMPLETE_HOMEWORK -> "لا توجد واجبات غير مكتملة مسجلة في النطاق المحدد"
                            QuickActionType.MONTHLY_REPORTS -> ""
                        },
                        icon = Icons.Default.CheckCircleOutline
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(entries, key = { it.sourceId }) { entry ->
                            val isChecked = entry.sourceId in selectedIds
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = entry.isSelectable && !uiState.isSendingNotification) {
                                        selectedIds = if (isChecked) selectedIds - entry.sourceId else selectedIds + entry.sourceId
                                    },
                                shape = RoundedCornerShape(Dimens.Radius12),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isChecked) accentColor.copy(alpha = 0.07f) else MaterialTheme.colorScheme.surface
                                ),
                                border = BorderStroke(
                                    width = if (isChecked) 1.dp else 0.5.dp,
                                    color = if (isChecked) accentColor.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            if (entry.isSelectable && !uiState.isSendingNotification) {
                                                selectedIds = if (checked) selectedIds + entry.sourceId else selectedIds - entry.sourceId
                                            }
                                        },
                                        enabled = entry.isSelectable && !uiState.isSendingNotification
                                    )
                                    StudentAvatar(fullName = entry.student.fullName, size = 38.dp)
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.title,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = entry.subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(entry.date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                            if (entry.isAlreadySent) {
                                                Text("مرسل مسبقاً ✓", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = PrimaryIndigo)
                                            } else if (!entry.isSelectable) {
                                                Text("بدون هاتف ولي أمر", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = WarmAmber)
                                            } else {
                                                Text(entry.student.parentPhone, style = MaterialTheme.typography.labelSmall, color = EmeraldGreen)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { showConfirmDialog = true },
                        enabled = selectedCount > 0 && !uiState.isSendingNotification,
                        colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                        shape = RoundedCornerShape(Dimens.Radius12),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .testTag("quick_action_send_button")
                    ) {
                        if (uiState.isSendingNotification) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(uiState.notificationStatus.labelAr)
                        } else {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            val btnText = if (actionType == QuickActionType.ABSENCE) {
                                "إرسال إشعارات جميع الغائبين ($selectedCount)"
                            } else {
                                "إرسال الإشعارات المحددة ($selectedCount)"
                            }
                            Text(btnText, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                        }
                    }

                    uiState.lastBatchSummary?.let { summary ->
                        Card(
                            modifier = Modifier.fillMaxWidth().testTag("notification_delivery_summary"),
                            shape = RoundedCornerShape(Dimens.Radius12),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            )
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "متابعة وصول الإشعارات",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = "تم تأكيد الوصول إلى الأجهزة: ${summary.deliveredCount} / ${summary.totalCount}",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                    color = if (summary.deliveredCount == summary.totalCount && summary.deliveryStatus == NotificationDeliveryStatus.SENT)
                                        EmeraldGreen else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "قيد الإرسال أو انتظار التأكيد: ${summary.pendingDeliveryCount} • فشل مؤكد: ${summary.providerFailedCount}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = summary.message,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (summary.deliveryStatus != NotificationDeliveryStatus.SENT) {
                                    OutlinedButton(
                                        onClick = { viewModel.refreshLastBatchDeliveryStatus() },
                                        enabled = !uiState.isSendingNotification,
                                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                                    ) {
                                        if (uiState.isSendingNotification) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                            Spacer(modifier = Modifier.width(8.dp))
                                        }
                                        Text("تحديث حالة وصول كل مستلم")
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(Dimens.Spacing8))
            }

            if (showConfirmDialog) {
                val eligibleEntries = entries.filter { it.sourceId in selectedIds && it.isSelectable }
                val skippedNoPhone = entries.count { !it.isSelectable }
                AlertDialog(
                    onDismissRequest = { if (!uiState.isSendingNotification) showConfirmDialog = false },
                    icon = { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = accentColor) },
                    title = {
                        Text(
                            text = "تأكيد إرسال إشعارات واتساب",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            textAlign = TextAlign.Center
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("سيتم إرسال ${eligibleEntries.size} إشعاراً عبر واتساب من نوع (${actionType.titleAr}).")
                            if (skippedNoPhone > 0) {
                                Text(
                                    text = "ملاحظة: سيتم تخطي $skippedNoPhone طالب لعدم وجود رقم هاتف لولي الأمر.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WarmAmber
                                )
                            }
                            if (alreadySentCount > 0) {
                                Text(
                                    text = "تم استبعاد $alreadySentCount حالة مرسلة مسبقاً منعاً للتكرار.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = PrimaryIndigo
                                )
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                val idsToSend = selectedIds
                                when (actionType) {
                                    QuickActionType.ABSENCE -> {
                                        val targets = uiState.quickActionsData.absentCases.filter {
                                            it.attendance?.attendanceId in idsToSend
                                        }
                                        viewModel.sendAbsenceNotifications(targets) { summary ->
                                            showConfirmDialog = false
                                            if (summary.deliveryStatus == NotificationDeliveryStatus.SENT) onDismiss()
                                        }
                                    }
                                    QuickActionType.RECITATION -> {
                                        val targets = uiState.quickActionsData.recitationCases.filter {
                                            it.recitation.recitationId in idsToSend
                                        }
                                        viewModel.sendRecitationNotifications(targets) { summary ->
                                            showConfirmDialog = false
                                            if (summary.deliveryStatus == NotificationDeliveryStatus.SENT) onDismiss()
                                        }
                                    }
                                    QuickActionType.EXAM -> {
                                        val targets = uiState.quickActionsData.examCases.filter {
                                            it.exam.examId in idsToSend
                                        }
                                        viewModel.sendExamNotifications(targets) { summary ->
                                            showConfirmDialog = false
                                            if (summary.deliveryStatus == NotificationDeliveryStatus.SENT) onDismiss()
                                        }
                                    }
                                    QuickActionType.INCOMPLETE_HOMEWORK -> {
                                        val targets = uiState.quickActionsData.incompleteHomeworkCases.filter {
                                            it.homework.homeworkId in idsToSend
                                        }
                                        viewModel.sendIncompleteHomeworkNotifications(targets) { summary ->
                                            showConfirmDialog = false
                                            if (summary.deliveryStatus == NotificationDeliveryStatus.SENT) onDismiss()
                                        }
                                    }
                                    QuickActionType.MONTHLY_REPORTS -> Unit
                                }
                            },
                            enabled = !uiState.isSendingNotification && eligibleEntries.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = accentColor)
                        ) {
                            Text("تأكيد الإرسال")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showConfirmDialog = false }, enabled = !uiState.isSendingNotification) {
                            Text("إلغاء")
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun MonthlyQuickActionSheetContent(
    uiState: ReportsUiState,
    viewModel: ReportsViewModel,
    onNavigateToStudentDetail: (String) -> Unit,
    onOpenDetailedMonthlyTab: () -> Unit,
    onDismiss: () -> Unit
) {
    val report = uiState.monthlyStudentReport
    val persistedMonthly = uiState.currentMonthlyReport

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = Dimens.Spacing16, vertical = Dimens.Spacing8)
            .testTag("quick_action_sheet_monthly"),
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing12)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = QuickActionType.MONTHLY_REPORTS.titleAr,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black)
                )
                Text(
                    text = "اختر الشهر والطالب لمراجعة ملخصه وإرسال التقرير المعتمد",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = { if (!uiState.isSendingNotification) onDismiss() },
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            ) {
                Icon(Icons.Default.Close, contentDescription = "إغلاق")
            }
        }

        MonthlySelectionFiltersBlock(uiState = uiState, viewModel = viewModel)

        if (report == null) {
            EmptyState(
                message = "اختر طالباً من القائمة لعرض إحصائيات شهر ${uiState.selectedMonth} / ${uiState.selectedYear}",
                icon = Icons.Default.CalendarMonth
            )
        } else {
            Card(
                shape = RoundedCornerShape(Dimens.Radius12),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${report.student.fullName} — شهر ${uiState.selectedMonth} / ${uiState.selectedYear}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PillMetric("حضور ${String.format(Locale.US, "%.0f%%", report.attendancePercent)}", report.presentCount, EmeraldGreen, Modifier.weight(1f))
                        PillMetric("تسميع ${String.format(Locale.US, "%.0f%%", report.recitationAvg)}", report.recitationCount, PrimaryIndigo, Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PillMetric("واجبات ${String.format(Locale.US, "%.0f%%", report.homeworkPercent)}", report.homeworkCompletedCount, ElectricBlue, Modifier.weight(1f))
                        PillMetric("امتحانات ${String.format(Locale.US, "%.0f%%", report.examAvg)}", report.examCount, VioletPurple, Modifier.weight(1f))
                    }
                }
            }

            if (persistedMonthly != null && persistedMonthly.reportId.isNotBlank()) {
                Button(
                    onClick = {
                        viewModel.sendMonthlyReportNotification(report.student, persistedMonthly) { ok, _ ->
                            if (ok) onDismiss()
                        }
                    },
                    enabled = !uiState.isSendingNotification && report.student.parentPhone.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = VioletPurple),
                    shape = RoundedCornerShape(Dimens.Radius12),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .testTag("quick_action_send_monthly_button")
                ) {
                    if (uiState.isSendingNotification) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (report.student.parentPhone.isBlank()) "لا يوجد هاتف لولي الأمر" else "إرسال التقرير الشهري لولي الأمر",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(Dimens.Radius12),
                    color = WarmAmberLight.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "لم يصدر تقرير شهري معتمد بعد في قاعدة البيانات لهذا الشهر.",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            color = WarmAmber
                        )
                        OutlinedButton(
                            onClick = { onNavigateToStudentDetail(report.student.studentId) },
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("فتح ملف الطالب لإصدار التقرير")
                        }
                    }
                }
            }
        }

        uiState.lastBatchSummary?.let { summary ->
            Card(
                modifier = Modifier.fillMaxWidth().testTag("notification_delivery_summary"),
                shape = RoundedCornerShape(Dimens.Radius12),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                )
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "متابعة وصول التقرير الشهري",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "تم تأكيد الوصول إلى جهاز ولي الأمر: ${summary.deliveredCount} / ${summary.totalCount}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "قيد الإرسال أو انتظار التأكيد: ${summary.pendingDeliveryCount} • فشل مؤكد: ${summary.providerFailedCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(summary.message, style = MaterialTheme.typography.bodySmall)
                    if (summary.deliveryStatus != NotificationDeliveryStatus.SENT) {
                        OutlinedButton(
                            onClick = { viewModel.refreshLastBatchDeliveryStatus() },
                            enabled = !uiState.isSendingNotification,
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("تحديث حالة وصول التقرير")
                        }
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onOpenDetailedMonthlyTab,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
        ) {
            Text("عرض التقرير الشهري الكامل في الأسفل")
        }
        Spacer(modifier = Modifier.height(Dimens.Spacing8))
    }
}
