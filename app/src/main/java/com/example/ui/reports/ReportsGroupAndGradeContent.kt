package com.example.ui.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.components.StudentAvatar
import com.example.ui.theme.*
import java.util.Locale

fun LazyListScope.sectionTitle(title: String) {
    item {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

fun LazyListScope.groupPeriodReportContent(
    uiState: ReportsUiState,
    onNavigateToStudentDetail: (String) -> Unit
) {
    val report = uiState.groupPeriodReport
    if (report == null) {
        item {
            EmptyState(
                message = if (uiState.groups.isEmpty()) "لا توجد مجموعات معرفة للمدرس" else "الرجاء اختيار مجموعة لعرض تقرير الفترة",
                icon = Icons.Default.Groups
            )
        }
        return
    }

    item {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = PrimaryIndigo.copy(alpha = 0.12f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(report.group.name, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black), color = PrimaryIndigo)
                        Text("الصف: ${report.gradeName}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("الفترة: ${report.startDate} إلى ${report.endDate}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Surface(shape = RoundedCornerShape(12.dp), color = PrimaryIndigo) {
                            Text("${report.totalStudents} طالب", modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = Color.White)
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("${report.totalSessionsHeld} جلسة مسجلة", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    item {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("متوسط نسبة الحضور للمجموعة", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = String.format(Locale.US, "%.1f%%", report.avgAttendanceRate),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Black),
                        color = if (report.avgAttendanceRate >= 80f) EmeraldGreen else if (report.avgAttendanceRate >= 60f) WarmAmber else DangerRed
                    )
                }
                Icon(Icons.Default.Timeline, contentDescription = null, tint = PrimaryIndigo, modifier = Modifier.size(36.dp))
            }
        }
    }

    sectionTitle("كشف طلاب المجموعة والضيوف (${report.studentList.size})")
    if (report.studentList.isEmpty()) {
        item { EmptyState("لا توجد سجلات حضور مسجلة لهذه المجموعة خلال الفترة المحددة", Icons.Default.Person) }
    } else {
        items(report.studentList) { item ->
            Card(
                modifier = Modifier.fillMaxWidth().clickable { onNavigateToStudentDetail(item.student.studentId) },
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        StudentAvatar(fullName = item.student.fullName, modifier = Modifier.size(40.dp))
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(item.student.fullName, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold))
                                if (item.isGuest) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(shape = RoundedCornerShape(6.dp), color = WarmAmberLight, contentColor = WarmAmber) {
                                        Text("ضيف (${item.primaryGroupName})", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                    }
                                }
                            }
                            if (item.student.studentCode.isNotBlank()) {
                                Text("كود: #${item.student.studentCode}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (item.attendanceRate >= 80f) EmeraldGreenLight else if (item.attendanceRate >= 60f) WarmAmberLight else DangerRedLight
                        ) {
                            Text(
                                text = String.format(Locale.US, "%.0f%%", item.attendanceRate),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (item.attendanceRate >= 80f) EmeraldGreen else if (item.attendanceRate >= 60f) WarmAmber else DangerRed
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PillMetric("حاضر", item.presentCount, EmeraldGreen, Modifier.weight(1f))
                        PillMetric("غائب", item.absentCount, DangerRed, Modifier.weight(1f))
                        if (item.lateCount > 0) PillMetric("متأخر", item.lateCount, WarmAmber, Modifier.weight(1f))
                        if (item.excusedCount > 0) PillMetric("بعذر", item.excusedCount, PrimaryIndigo, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

fun LazyListScope.groupDailyReportContent(
    uiState: ReportsUiState,
    onNavigateToStudentDetail: (String) -> Unit,
    onSendAbsenceClick: (List<StudentDailyAttendance>) -> Unit = {},
    onSendRecitationClick: (StudentDailyRecitation) -> Unit = {},
    onSendExamClick: (StudentDailyExam) -> Unit = {}
) {
    val report = uiState.groupDailyReport
    if (report == null) {
        item {
            EmptyState(
                message = if (uiState.groups.isEmpty()) "لا توجد مجموعات معرفة للمدرس" else "الرجاء اختيار مجموعة لعرض التقرير اليومي",
                icon = Icons.Default.Groups
            )
        }
        return
    }

    item {
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = PrimaryIndigo.copy(alpha = 0.12f))) {
            Row(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(report.group.name, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black), color = PrimaryIndigo)
                    Text("الصف: ${report.gradeName}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(shape = RoundedCornerShape(12.dp), color = PrimaryIndigo) {
                    Text("${report.totalStudents} طالب", modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = Color.White)
                }
            }
        }
    }

    item {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportMetricCard("حاضر", "${report.presentCount}", "حاضر", EmeraldGreen, Icons.Default.CheckCircle, Modifier.weight(1f))
            ReportMetricCard("غائب", "${report.absentCount}", "غائب", DangerRed, Icons.Default.Cancel, Modifier.weight(1f))
            ReportMetricCard("لم يسجل", "${report.noRecordCount}", "بدون سجل", MaterialTheme.colorScheme.outline, Icons.Default.RemoveCircleOutline, Modifier.weight(1f))
        }
    }

    if (report.absentStudents.isNotEmpty()) {
        item {
            AbsenceAlertActionCard(
                cardTag = "send_group_absence_card",
                buttonTag = "send_group_absence_button",
                title = "تنبيه غياب اليوم",
                subtitle = "يوجد ${report.absentStudents.size} طالب غائب مسجل في تاريخ ${report.date}",
                isSending = uiState.isSendingNotification,
                onClick = { onSendAbsenceClick(report.absentStudents) }
            )
        }
    }

    sectionTitle(if (report.dailyRecitations.isNotEmpty()) "تسميعات اليوم (${report.dailyRecitations.size})" else "تسميعات اليوم")
    if (report.dailyRecitations.isNotEmpty()) {
        items(report.dailyRecitations) { item ->
            DailyRecitationCard(item, uiState.isSendingNotification, { onSendRecitationClick(item) }, onNavigateToStudentDetail)
        }
    } else {
        item { EmptyInlineNoticeCard("empty_group_daily_recitations_card", "لم يتم تسجيل أي تسميع لهذا اليوم.", Icons.Default.AutoStories) }
    }

    sectionTitle(if (report.dailyExams.isNotEmpty()) "اختبارات اليوم (${report.dailyExams.size})" else "اختبارات اليوم")
    if (report.dailyExams.isNotEmpty()) {
        items(report.dailyExams) { item ->
            DailyExamCard(item, uiState.isSendingNotification, { onSendExamClick(item) }, onNavigateToStudentDetail)
        }
    } else {
        item { EmptyInlineNoticeCard("empty_group_daily_exams_card", "لم يتم تسجيل أي اختبار لهذا اليوم.", Icons.Default.School) }
    }

    sectionTitle("قائمة الطلاب (${report.studentList.size})")
    if (report.studentList.isEmpty()) {
        item { EmptyState("لا يوجد طلاب مسجلين في هذه المجموعة", Icons.Default.Person) }
    } else {
        items(report.studentList) { studentAtt -> StudentAttendanceStatusRow(studentAtt, onNavigateToStudentDetail) }
    }
}

fun LazyListScope.gradeDailyReportContent(
    uiState: ReportsUiState,
    viewModel: ReportsViewModel,
    onNavigateToStudentDetail: (String) -> Unit = {},
    onSendAbsenceClick: (List<StudentDailyAttendance>) -> Unit = {},
    onSendRecitationClick: (StudentDailyRecitation) -> Unit = {},
    onSendExamClick: (StudentDailyExam) -> Unit = {}
) {
    val report = uiState.gradeDailyReport
    if (report == null) {
        item { EmptyState(if (uiState.grades.isEmpty()) "لا توجد صفوف معرفة" else "الرجاء اختيار صف لعرض التقرير اليومي", Icons.Default.School) }
        return
    }

    item {
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = DarkNavyCard)) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(report.grade.name, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Black), color = Color.White)
                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    HeaderMetric("إجمالي الطلاب", "${report.totalStudents}", Color.White)
                    HeaderMetric("المجموعات", "${report.totalGroups}", PrimaryIndigoLight)
                    HeaderMetric("حاضر", "${report.presentCount}", EmeraldGreen)
                    HeaderMetric("غائب", "${report.absentCount}", DangerRed)
                    HeaderMetric("لم يسجل", "${report.noRecordCount}", Color.LightGray)
                }
            }
        }
    }

    if (report.absentStudents.isNotEmpty()) {
        item {
            AbsenceAlertActionCard(
                cardTag = "send_grade_absence_card",
                buttonTag = "send_grade_absence_button",
                title = "تنبيه غياب الصف",
                subtitle = "يوجد ${report.absentStudents.size} طالب غائب مسجل في عموم هذا الصف",
                isSending = uiState.isSendingNotification,
                onClick = { onSendAbsenceClick(report.absentStudents) }
            )
        }
    }

    sectionTitle("تفاصيل المجموعات (${report.groupBreakdowns.size})")
    if (report.groupBreakdowns.isEmpty()) {
        item { EmptyState("لا توجد مجموعات بهذا الصف الدراسي", Icons.Default.Groups) }
    } else {
        items(report.groupBreakdowns) { breakdown ->
            Card(
                modifier = Modifier.fillMaxWidth().clickable {
                    viewModel.selectGroup(breakdown.group.id)
                    viewModel.setMonthlyReportMode(false)
                    viewModel.selectTab(ReportsTab.GROUP_DAILY)
                },
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(breakdown.group.name, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                        Text("${breakdown.totalStudents} طالب", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillMetric("حاضر", breakdown.presentCount, EmeraldGreen, Modifier.weight(1f))
                        PillMetric("غائب", breakdown.absentCount, DangerRed, Modifier.weight(1f))
                        PillMetric("لم يسجل", breakdown.noRecordCount, MaterialTheme.colorScheme.outline, Modifier.weight(1f))
                    }
                }
            }
        }
    }

    sectionTitle(if (report.dailyRecitations.isNotEmpty()) "تسميعات اليوم في الصف (${report.dailyRecitations.size})" else "تسميعات اليوم في الصف")
    if (report.dailyRecitations.isNotEmpty()) {
        items(report.dailyRecitations) { item ->
            DailyRecitationCard(item, uiState.isSendingNotification, { onSendRecitationClick(item) }, onNavigateToStudentDetail)
        }
    } else {
        item { EmptyInlineNoticeCard("empty_grade_daily_recitations_card", "لم يتم تسجيل أي تسميع لهذا اليوم.", Icons.Default.AutoStories) }
    }

    sectionTitle(if (report.dailyExams.isNotEmpty()) "اختبارات اليوم في الصف (${report.dailyExams.size})" else "اختبارات اليوم في الصف")
    if (report.dailyExams.isNotEmpty()) {
        items(report.dailyExams) { item ->
            DailyExamCard(item, uiState.isSendingNotification, { onSendExamClick(item) }, onNavigateToStudentDetail)
        }
    } else {
        item { EmptyInlineNoticeCard("empty_grade_daily_exams_card", "لم يتم تسجيل أي اختبار لهذا اليوم.", Icons.Default.School) }
    }
}

fun LazyListScope.teacherDailyReportContent(uiState: ReportsUiState, viewModel: ReportsViewModel) {
    val report = uiState.teacherDailyReport
    if (report == null) {
        item { EmptyState("لا توجد بيانات متاحة للمدرس في هذا اليوم", Icons.Default.Assessment) }
        return
    }

    item {
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = PrimaryIndigo)) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text("التقرير الشامل للمدرس", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black), color = Color.White)
                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    HeaderMetric("الطلاب", "${report.totalStudents}", Color.White)
                    HeaderMetric("المجموعات", "${report.totalGroups}", PrimaryIndigoLight)
                    HeaderMetric("الصفوف النشطة", "${report.totalGradesWithGroups}", WarmAmber)
                }
                Spacer(modifier = Modifier.height(16.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    HeaderMetric("حاضر", "${report.presentCount}", EmeraldGreen)
                    HeaderMetric("غائب", "${report.absentCount}", DangerRed)
                    HeaderMetric("لم يسجل", "${report.noRecordCount}", Color.LightGray)
                }
            }
        }
    }

    sectionTitle("التفصيل حسب المراحل الدراسية")
    if (report.stageBreakdowns.isEmpty()) {
        item { EmptyState("لا توجد مراحل دراسية بها بيانات لهذا اليوم", Icons.Default.School) }
    } else {
        items(report.stageBreakdowns) { stageReport ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("المرحلة: ${stageReport.stageName}", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = PrimaryIndigo)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillMetric("طلاب", stageReport.totalStudents, MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                        PillMetric("حاضر", stageReport.presentCount, EmeraldGreen, Modifier.weight(1f))
                        PillMetric("غائب", stageReport.absentCount, DangerRed, Modifier.weight(1f))
                        PillMetric("لم يسجل", stageReport.noRecordCount, MaterialTheme.colorScheme.outline, Modifier.weight(1f))
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    stageReport.gradeBreakdowns.forEach { gradeReport ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                                viewModel.selectGrade(gradeReport.grade.id)
                                viewModel.setMonthlyReportMode(false)
                                viewModel.selectTab(ReportsTab.GRADE_DAILY)
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        ) {
                            Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column {
                                    Text(gradeReport.grade.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                                    Text("${gradeReport.totalStudents} طالب | ${gradeReport.totalGroups} مجموعات", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("${gradeReport.presentCount} ح", style = MaterialTheme.typography.labelMedium, color = EmeraldGreen)
                                    Text("${gradeReport.absentCount} غ", style = MaterialTheme.typography.labelMedium, color = DangerRed)
                                    Text("${gradeReport.noRecordCount} م", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AbsenceAlertActionCard(
    cardTag: String,
    buttonTag: String,
    title: String,
    subtitle: String,
    isSending: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag(cardTag),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = DangerRed.copy(alpha = 0.08f)),
        border = BorderStroke(1.5.dp, DangerRed.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = DangerRed.copy(alpha = 0.15f), modifier = Modifier.size(42.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = DangerRed, modifier = Modifier.size(24.dp))
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = DangerRed)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = onClick,
                enabled = !isSending,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = DangerRed, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(buttonTag)
            ) {
                if (isSending) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text("تجهيز إشعار غياب اليوم", style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold))
            }
        }
    }
}

@Composable
private fun EmptyInlineNoticeCard(tag: String, message: String, icon: ImageVector) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag(tag),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(24.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StudentAttendanceStatusRow(studentAtt: StudentDailyAttendance, onNavigateToStudentDetail: (String) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onNavigateToStudentDetail(studentAtt.student.studentId) },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            StudentAvatar(fullName = studentAtt.student.fullName, modifier = Modifier.size(40.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(studentAtt.student.fullName, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold))
                if (studentAtt.student.studentCode.isNotBlank()) {
                    Text("كود: #${studentAtt.student.studentCode}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!studentAtt.note.isNullOrBlank()) {
                    Text("ملاحظة: ${studentAtt.note}", style = MaterialTheme.typography.labelSmall, color = WarmAmber)
                }
            }
            val (statusColor, statusBg, statusText) = when (studentAtt.status) {
                DailyAttendanceStatus.PRESENT -> Triple(EmeraldGreen, EmeraldGreenLight, "حاضر")
                DailyAttendanceStatus.ABSENT -> Triple(DangerRed, DangerRedLight, "غائب")
                DailyAttendanceStatus.NO_RECORD -> Triple(MaterialTheme.colorScheme.outline, MaterialTheme.colorScheme.surfaceVariant, "لم يسجل")
            }
            Surface(shape = RoundedCornerShape(8.dp), color = statusBg) {
                Text(statusText, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = statusColor)
            }
        }
    }
}

@Composable
fun DailyRecitationCard(item: StudentDailyRecitation, isSending: Boolean, onSendClick: () -> Unit, onNavigateToStudentDetail: (String) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onNavigateToStudentDetail(item.student.studentId) },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            StudentAvatar(fullName = item.student.fullName, modifier = Modifier.size(40.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(item.student.fullName, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold))
                Text(item.recitation.title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("التقييم: ${item.recitation.score} / ${item.recitation.maxScore}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = EmeraldGreen)
            }
            Spacer(modifier = Modifier.width(8.dp))
            FilledTonalButton(
                onClick = onSendClick,
                enabled = !isSending,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = EmeraldGreenLight, contentColor = EmeraldGreen),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("إرسال الإشعار", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
            }
        }
    }
}

@Composable
fun DailyExamCard(item: StudentDailyExam, isSending: Boolean, onSendClick: () -> Unit, onNavigateToStudentDetail: (String) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onNavigateToStudentDetail(item.student.studentId) },
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            StudentAvatar(fullName = item.student.fullName, modifier = Modifier.size(40.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(item.student.fullName, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold))
                Text(item.exam.examName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("الدرجة: ${item.exam.score} / ${item.exam.maxScore}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = PrimaryIndigo)
            }
            Spacer(modifier = Modifier.width(8.dp))
            FilledTonalButton(
                onClick = onSendClick,
                enabled = !isSending,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = PrimaryIndigoLight, contentColor = PrimaryIndigo),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("إرسال الإشعار", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
            }
        }
    }
}
