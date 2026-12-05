package com.example.ui.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.model.AttendanceStatus
import com.example.core.model.HomeworkStatus
import com.example.ui.components.StudentAvatar
import com.example.ui.theme.*
import java.util.Locale

fun LazyListScope.studentReportContent(
    uiState: ReportsUiState,
    onNavigateToStudentDetail: (String) -> Unit,
    viewModel: ReportsViewModel
) {
    val isMonthlyMode = uiState.isMonthlyReportMode
    val report = if (isMonthlyMode) uiState.monthlyStudentReport else uiState.studentReport
    val displayMonth = if (isMonthlyMode) uiState.selectedMonth else uiState.startDate.monthValue
    val displayYear = if (isMonthlyMode) uiState.selectedYear else uiState.startDate.year

    if (report == null) {
        item {
            EmptyState(
                message = if (uiState.selectedStudentId == null) {
                    if (isMonthlyMode) "الرجاء اختيار طالب من القائمة أعلاه لعرض تقريره الشهري"
                    else "الرجاء اختيار طالب لعرض التقرير"
                } else {
                    if (isMonthlyMode) "لا توجد بيانات مسجلة لهذا الطالب في شهر $displayMonth / $displayYear"
                    else "لا توجد بيانات لهذا الطالب في هذه الفترة"
                },
                icon = if (isMonthlyMode) Icons.Default.CalendarMonth else Icons.Default.Assessment
            )
        }
        return
    }

    item {
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.Spacing12)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing12)) {
                ReportMetricCard(
                    title = "الحضور",
                    value = String.format(Locale.US, "%.1f%%", report.attendancePercent),
                    subtitle = "حاضر: ${report.presentCount} | غائب: ${report.absentCount}",
                    color = EmeraldGreen,
                    icon = Icons.Default.CheckCircle,
                    modifier = Modifier.weight(1f)
                )
                ReportMetricCard(
                    title = "التسميع",
                    value = String.format(Locale.US, "%.1f%%", report.recitationAvg),
                    subtitle = "عدد المرات: ${report.recitationCount}",
                    color = PrimaryIndigo,
                    icon = Icons.Default.AutoStories,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing12)) {
                ReportMetricCard(
                    title = "الواجبات",
                    value = String.format(Locale.US, "%.1f%%", report.homeworkPercent),
                    subtitle = "تم: ${report.homeworkCompletedCount} | لم يتم: ${report.homeworkIncompleteCount}",
                    color = ElectricBlue,
                    icon = Icons.AutoMirrored.Filled.Assignment,
                    modifier = Modifier.weight(1f)
                )
                ReportMetricCard(
                    title = "الامتحانات",
                    value = String.format(Locale.US, "%.1f%%", report.examAvg),
                    subtitle = "عدد الامتحانات: ${report.examCount}",
                    color = VioletPurple,
                    icon = Icons.Default.School,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    item {
        var showConfirmDialog by remember { mutableStateOf(false) }
        var showNoPhoneDialog by remember { mutableStateOf(false) }

        val monthlyReport = uiState.currentMonthlyReport
        if (monthlyReport != null && monthlyReport.reportId.isNotBlank()) {
            val isAlreadySent = monthlyReport.reportId in uiState.alreadySentSourceIds
            Card(
                modifier = Modifier.fillMaxWidth().testTag("monthly_report_notification_card"),
                shape = RoundedCornerShape(Dimens.Radius16),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(Dimens.Spacing16), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(36.dp).clip(CircleShape).background(PrimaryIndigo.copy(alpha = 0.15f))) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = PrimaryIndigo, modifier = Modifier.size(20.dp))
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("إشعار التقرير الشهري لولي الأمر", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
                                Text("شهر ${monthlyReport.month} / ${monthlyReport.year}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        Surface(shape = RoundedCornerShape(8.dp), color = if (isAlreadySent) PrimaryIndigoLight else EmeraldGreen.copy(alpha = 0.15f)) {
                            Text(
                                text = if (isAlreadySent) "تم الإرسال ✓" else "معتمد وجاهز",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (isAlreadySent) PrimaryIndigo else EmeraldGreen
                            )
                        }
                    }

                    Text("يتوفر تقرير شهري معتمد للطالب (${report.student.fullName}). يمكنك إرساله إلى ولي الأمر المسجل عبر واتساب.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    Button(
                        onClick = {
                            if (report.student.parentPhone.isBlank()) showNoPhoneDialog = true else showConfirmDialog = true
                        },
                        enabled = !uiState.isSendingNotification,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).testTag("send_monthly_report_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryIndigo)
                    ) {
                        if (uiState.isSendingNotification) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("جاري التجهيز والإرسال...")
                        } else {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (isAlreadySent) "تم إرسال التقرير مسبقاً" else "إرسال التقرير الشهري لولي الأمر", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        } else {
            Card(
                modifier = Modifier.fillMaxWidth().testTag("empty_monthly_report_card"),
                shape = RoundedCornerShape(Dimens.Radius16),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(Dimens.Spacing16), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = CircleShape, color = PrimaryIndigo.copy(alpha = 0.12f), modifier = Modifier.size(36.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = PrimaryIndigo, modifier = Modifier.size(20.dp))
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("التقرير الشهري للطالب", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
                            Text("شهر $displayMonth / $displayYear", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    Text("لم يتم إصدار تقرير شهري معتمد لهذا الطالب بعد عن شهر $displayMonth / $displayYear. يمكنك إصداره وحفظه أولاً من صفحة تفاصيل الطالب.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    OutlinedButton(
                        onClick = { onNavigateToStudentDetail(report.student.studentId) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("الانتقال لتبويب التقرير الشهري في صفحة الطالب")
                    }
                }
            }
        }

        if (showConfirmDialog && monthlyReport != null) {
            AlertDialog(
                onDismissRequest = { if (!uiState.isSendingNotification) showConfirmDialog = false },
                icon = { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = PrimaryIndigo, modifier = Modifier.size(28.dp)) },
                title = { Text("تأكيد إرسال التقرير الشهري", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), textAlign = TextAlign.Center) },
                text = {
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("سيتم إرسال إشعار التقرير الشهري المعتمد لولي الأمر:", style = MaterialTheme.typography.bodyMedium)
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("الطالب: ${report.student.fullName}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold))
                                Text("عن شهر: ${monthlyReport.month} / ${monthlyReport.year}", style = MaterialTheme.typography.bodySmall)
                                Text("هاتف ولي الأمر: ${report.student.parentPhone}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = PrimaryIndigo)
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.sendMonthlyReportNotification(student = report.student, report = monthlyReport) { _, _ -> showConfirmDialog = false }
                        },
                        enabled = !uiState.isSendingNotification,
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryIndigo),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        if (uiState.isSendingNotification) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(uiState.notificationStatus.labelAr)
                        } else {
                            Text("تأكيد الإرسال")
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showConfirmDialog = false }, enabled = !uiState.isSendingNotification) { Text("إلغاء") }
                }
            )
        }

        if (showNoPhoneDialog) {
            AlertDialog(
                onDismissRequest = { showNoPhoneDialog = false },
                icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = DangerRed, modifier = Modifier.size(28.dp)) },
                title = { Text("لا يوجد رقم هاتف مسجل", fontWeight = FontWeight.Bold) },
                text = { Text("الطالب (${report.student.fullName}) لا يمتلك رقم هاتف مسجل لولي الأمر. يرجى إضافة الرقم في ملف الطالب أولاً.") },
                confirmButton = { TextButton(onClick = { showNoPhoneDialog = false }) { Text("حسناً") } }
            )
        }
    }

    sectionTitle("تفاصيل الحضور (${report.attendanceDetails.size})")
    if (report.attendanceDetails.isEmpty()) {
        item { Text("لا توجد سجلات حضور في هذه الفترة", modifier = Modifier.padding(Dimens.Spacing12), color = MaterialTheme.colorScheme.outline) }
    } else {
        items(report.attendanceDetails) { att ->
            val color = when (att.status) {
                AttendanceStatus.PRESENT, AttendanceStatus.LATE -> EmeraldGreen
                AttendanceStatus.EXCUSED -> PrimaryIndigo
                AttendanceStatus.ABSENT -> DangerRed
            }
            DetailItem(title = att.date, subtitle = att.note, value = att.status.labelAr, color = color)
        }
    }

    sectionTitle("سجلات التسميع (${report.recitationDetails.size})")
    if (report.recitationDetails.isEmpty()) {
        item { Text("لا توجد سجلات تسميع في هذه الفترة", modifier = Modifier.padding(Dimens.Spacing12), color = MaterialTheme.colorScheme.outline) }
    } else {
        items(report.recitationDetails) { rec ->
            val pct = if (rec.maxScore > 0) (rec.score / rec.maxScore * 100).toInt() else 0
            DetailItem(title = rec.date, subtitle = rec.title, value = "$pct% (${rec.score}/${rec.maxScore})", color = PrimaryIndigo)
        }
    }

    sectionTitle("الواجبات (${report.homeworkDetails.size})")
    if (report.homeworkDetails.isEmpty()) {
        item { Text("لا توجد سجلات واجبات في هذه الفترة", modifier = Modifier.padding(Dimens.Spacing12), color = MaterialTheme.colorScheme.outline) }
    } else {
        items(report.homeworkDetails) { hw ->
            val hwColor = when (hw.status) {
                HomeworkStatus.COMPLETED -> EmeraldGreen
                HomeworkStatus.PENDING -> WarmAmber
                HomeworkStatus.NOT_COMPLETED -> DangerRed
            }
            DetailItem(title = hw.date, subtitle = hw.title, value = hw.status.labelAr, color = hwColor)
        }
    }

    sectionTitle("الامتحانات (${report.examDetails.size})")
    if (report.examDetails.isEmpty()) {
        item { Text("لا توجد سجلات امتحانات في هذه الفترة", modifier = Modifier.padding(Dimens.Spacing12), color = MaterialTheme.colorScheme.outline) }
    } else {
        items(report.examDetails) { exam ->
            val pct = if (exam.maxScore > 0) (exam.score / exam.maxScore * 100).toInt() else 0
            DetailItem(title = exam.date, subtitle = exam.examName, value = "$pct% (${exam.score}/${exam.maxScore})", color = VioletPurple)
        }
    }
}

fun LazyListScope.topStudentsReportContent(uiState: ReportsUiState, viewModel: ReportsViewModel) {
    val report = uiState.topStudentsReport
    if (report == null) {
        item {
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Text("يرجى تحديد صف دراسي أو مجموعة لعرض ترتيب الأوائل.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp), textAlign = TextAlign.Center)
            }
        }
        return
    }

    item {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Text(report.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurface)
            Spacer(modifier = Modifier.height(6.dp))
            Surface(color = PrimaryIndigoLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = PrimaryIndigo, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "شروط التأهل: تسجيل ${report.minRecitationsRequired} تسميعات، ${report.minExamsRequired} امتحانات، و${report.minHomeworkRequired} واجبات على الأقل لكل طالب.",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = PrimaryIndigo
                    )
                }
            }
        }
    }

    item {
        Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ملخص تقييمات النطاق الحالي", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TopStudentMetricChip("التسميعات", report.totalRecitationsCount, EmeraldGreen)
                    TopStudentMetricChip("الامتحانات", report.totalExamsCount, PrimaryIndigo)
                    TopStudentMetricChip("الواجبات", report.totalHomeworkCount, ElectricBlue)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("المؤهلون للترتيب: ${report.students.size}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = EmeraldGreen)
                    Text("غير مستوفين للشروط: ${report.unqualifiedStudents.size}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = WarmAmber)
                }
            }
        }
    }

    if (!report.isDataSufficient || report.students.isEmpty()) {
        item {
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = DangerRedLight)) {
                Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = DangerRed, modifier = Modifier.size(36.dp))
                    Text("تنبيه عدم كفاية البيانات", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = DangerRed, textAlign = TextAlign.Center)
                    Text(report.sufficientDataMessage ?: "لا توجد بيانات كافية لإعداد ترتيب موثوق للأوائل حاليًا.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
                }
            }
        }
    } else {
        if (report.students.size == 1) {
            item {
                Surface(color = EmeraldGreenLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = EmeraldGreen, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("هذا هو الطالب الوحيد المستوفي لشروط الترشيح حالياً.", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = EmeraldGreen)
                    }
                }
            }
        }

        sectionTitle("قائمة الأوائل (${report.students.size})")

        itemsIndexed(report.students.take(10)) { _, topStudent ->
            val rankText = when (topStudent.rank) {
                1 -> "المركز الأول" + if (topStudent.isTied) " (مكرر)" else ""
                2 -> "المركز الثاني" + if (topStudent.isTied) " (مكرر)" else ""
                3 -> "المركز الثالث" + if (topStudent.isTied) " (مكرر)" else ""
                else -> "المركز ${topStudent.rank}" + if (topStudent.isTied) " (مكرر)" else ""
            }
            val cardContainerColor = when (topStudent.rank) {
                1 -> WarmAmberLight.copy(alpha = 0.45f)
                2 -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                else -> MaterialTheme.colorScheme.surface
            }
            val badgeColor = when (topStudent.rank) {
                1 -> WarmAmber
                2 -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> PrimaryIndigo
            }

            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = cardContainerColor), border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = RoundedCornerShape(8.dp), color = badgeColor.copy(alpha = 0.15f)) {
                            Text(rankText, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = badgeColor, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Text(String.format(Locale.US, "%.1f%%", topStudent.overallScore ?: 0.0), style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = PrimaryIndigo)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        StudentAvatar(fullName = topStudent.student.fullName, size = 44.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(topStudent.student.fullName, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold))
                            Text(topStudent.student.studentCode, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(String.format(Locale.US, "تسميع: %.1f%% (%d)", topStudent.recitationAvg ?: 0f, topStudent.recitationCount), style = MaterialTheme.typography.labelSmall, color = EmeraldGreen)
                        Text(String.format(Locale.US, "امتحانات: %.1f%% (%d)", topStudent.examAvg ?: 0f, topStudent.examCount), style = MaterialTheme.typography.labelSmall, color = PrimaryIndigo)
                        Text(String.format(Locale.US, "واجبات: %.1f%% (%d/%d)", topStudent.homeworkPercent ?: 0f, topStudent.completedHomeworkCount, topStudent.homeworkCount), style = MaterialTheme.typography.labelSmall, color = ElectricBlue)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(String.format(Locale.US, "حضور: %.1f%% (%d/%d) • يمثل 25%% من التقييم النهائي", topStudent.attendancePercent ?: 0f, topStudent.presentCount, topStudent.attendanceCount), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }

    if (report.unqualifiedStudents.isNotEmpty()) {
        sectionTitle("طلاب بحاجة لاستكمال التقييمات (${report.unqualifiedStudents.size})")
        items(report.unqualifiedStudents) { unqStudent ->
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    StudentAvatar(fullName = unqStudent.student.fullName, size = 36.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(unqStudent.student.fullName, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                        unqStudent.unqualifiedReason?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = WarmAmber) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopStudentMetricChip(label: String, count: Int, color: Color) {
    Surface(shape = RoundedCornerShape(8.dp), color = color.copy(alpha = 0.1f)) {
        Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$label: ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("$count", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = color)
        }
    }
}
