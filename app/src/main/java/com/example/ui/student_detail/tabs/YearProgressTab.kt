package com.example.ui.student_detail.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.student_detail.MonthProgress
import com.example.ui.student_detail.TeacherNoteEntry

private val monthNames = listOf(
    "يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو",
    "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"
)

@Composable
fun YearProgressTab(
    progress: List<MonthProgress>,
    notes: List<TeacherNoteEntry>,
    isRefreshing: Boolean,
    isIncomplete: Boolean,
    onAddNote: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth().testTag("student_year_progress"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("تطور المستوى خلال العام الدراسي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        HistoryStatusText(isRefreshing, isIncomplete)
        if (progress.isEmpty()) {
            Text("لا توجد سجلات في العام الدراسي الحالي.", style = MaterialTheme.typography.bodyMedium)
        }
        progress.forEach { item ->
            SectionCard {
                Text(
                    "${monthNames[item.month.monthValue - 1]} ${item.month.year}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Metric("الحضور", item.attendanceRate)
                Metric("الامتحانات", item.examAverage)
                Metric("التسميع", item.recitationAverage)
                if (item.homeworkTotal > 0) {
                    Text(
                        "الواجبات المكتملة: ${item.homeworkCompleted} من ${item.homeworkTotal}",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        Text("ملاحظات المدرس", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        OutlinedButton(onClick = onAddNote) { Text("إضافة أو تعديل ملاحظة الشهر") }
        if (notes.isEmpty()) {
            Text("لا توجد ملاحظات مسجلة.", style = MaterialTheme.typography.bodyMedium)
        }
        notes.forEach { note ->
            SectionCard {
                Text(
                    "${note.source} • ${note.date}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(note.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            content()
        }
    }
}

@Composable
private fun Metric(label: String, value: Int?) {
    if (value == null) return
    Text("$label: $value%", style = MaterialTheme.typography.bodySmall)
    LinearProgressIndicator(
        progress = { (value / 100f).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth()
    )
}
