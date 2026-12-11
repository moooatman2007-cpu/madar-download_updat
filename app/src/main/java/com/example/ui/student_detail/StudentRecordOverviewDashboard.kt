package com.example.ui.student_detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.Student

@Composable
fun StudentRecordOverviewDashboard(
    student: Student,
    grade: Grade?,
    group: Group?,
    metrics: StudentRecordAnalyzer.StudentOverviewMetrics,
    onSelectTab: (StudentDetailTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(student.fullName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    listOfNotNull(
                        grade?.name,
                        group?.name?.let { "مجموعة $it" },
                        student.studentCode.takeIf { it.isNotBlank() }?.let { "كود $it" }
                    ).joinToString(" • ").ifBlank { "بيانات الطالب" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (student.parentPhone.isNotBlank()) Text("ولي الأمر: ${student.parentPhone}", style = MaterialTheme.typography.bodySmall)
                if (!student.alternativePhone.isNullOrBlank()) Text("رقم بديل: ${student.alternativePhone}", style = MaterialTheme.typography.bodySmall)
            }
        }

        Text("ملخص الأداء", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OverviewMetricTile(
                title = "الحضور آخر 30 يومًا",
                value = metrics.attendanceRate?.let { "$it%" } ?: "—",
                detail = "${metrics.attendancePresent} حضور • ${metrics.attendanceAbsent} غياب",
                modifier = Modifier.weight(1f)
            )
            OverviewMetricTile(
                title = "متوسط الامتحانات",
                value = metrics.examAverage?.let { "$it%" } ?: "—",
                detail = "${metrics.examCount} امتحان",
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OverviewMetricTile(
                title = "متوسط التسميع",
                value = metrics.recitationAverage?.let { "$it%" } ?: "—",
                detail = "${metrics.recitationCount} تسميع",
                modifier = Modifier.weight(1f)
            )
            OverviewMetricTile(
                title = "الواجبات المكتملة",
                value = metrics.homeworkRate?.let { "$it%" } ?: "—",
                detail = "${metrics.homeworkCompleted} من ${metrics.homeworkTotal}",
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OverviewMetricTile(
                title = "المتبقي المالي",
                value = money(metrics.paymentRemaining),
                detail = "${metrics.overduePaymentMonths} شهر متأخر",
                modifier = Modifier.weight(1f)
            )
            OverviewMetricTile(
                title = "سجلات المتابعة",
                value = metrics.followUpRecordCount.toString(),
                detail = "حضور وتقييمات وواجبات",
                modifier = Modifier.weight(1f)
            )
        }

        Text("انتقال سريع", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            FilterChip(selected = false, onClick = { onSelectTab(StudentDetailTab.ATTENDANCE) }, label = { Text("الحضور") })
            FilterChip(selected = false, onClick = { onSelectTab(StudentDetailTab.EXAMS) }, label = { Text("الامتحانات") })
            FilterChip(selected = false, onClick = { onSelectTab(StudentDetailTab.RECITATIONS) }, label = { Text("التسميع") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            FilterChip(selected = false, onClick = { onSelectTab(StudentDetailTab.HOMEWORK) }, label = { Text("الواجبات") })
            FilterChip(selected = false, onClick = { onSelectTab(StudentDetailTab.PAYMENTS) }, label = { Text("المدفوعات") })
            FilterChip(selected = false, onClick = { onSelectTab(StudentDetailTab.YEAR_PROGRESS) }, label = { Text("تطور السنة") })
        }
    }
}

@Composable
private fun OverviewMetricTile(title: String, value: String, detail: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun money(value: Double): String =
    (if (value % 1.0 == 0.0) value.toLong().toString() else "%.2f".format(java.util.Locale.US, value)) + " ج.م"
