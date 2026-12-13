package com.example.ui.reports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.util.ReportExportKind
import com.example.util.ReportsExportService

private data class ReportExportChoice(
    val kind: ReportExportKind,
    val title: String,
    val description: String,
    val enabled: Boolean = true
)

@Composable
fun ReportsExportDialog(
    state: ReportsUiState,
    isExporting: Boolean,
    onDismiss: () -> Unit,
    onExport: (ReportExportKind, Boolean) -> Unit
) {
    val usesMonthlySelection = state.isMonthlyReportMode ||
        state.activeQuickAction == QuickActionType.MONTHLY_REPORTS
    val reportMonth = if (usesMonthlySelection) state.selectedMonth else state.selectedDate.monthValue
    val reportYear = if (usesMonthlySelection) state.selectedYear else state.selectedDate.year

    val choices = listOf(
        ReportExportChoice(
            ReportExportKind.ALL_STUDENTS_MONTHLY_PDF,
            "PDF شهري لكل الطلاب",
            "ملف ZIP يحتوي تقريرًا مستقلًا لكل طالب نشط."
        ),
        ReportExportChoice(
            ReportExportKind.SELECTED_STUDENT_MONTHLY_PDF,
            "PDF للطالب المحدد",
            "الحضور والتسميع والامتحانات والواجبات والاشتراك.",
            state.selectedStudentId != null
        ),
        ReportExportChoice(
            ReportExportKind.GROUP_WORKBOOK,
            "Excel للمجموعة المحددة",
            "ملخص الطلاب والحضور والتقييمات والتحصيل وحركات الدفع.",
            state.selectedGroupId != null || state.monthlyGroupFilterId != null
        ),
        ReportExportChoice(
            ReportExportKind.GRADE_WORKBOOK,
            "Excel للصف المحدد",
            "تقرير شامل لكل طلاب الصف ومجموعاته والحضور والتقييمات والتحصيل.",
            state.selectedGradeId != null || state.monthlyGradeFilterId != null
        ),
        ReportExportChoice(
            ReportExportKind.MONTH_COMPARISON,
            "مقارنة شهر بشهر",
            "مقارنة الحضور والغياب والتسميع والامتحانات والواجبات والتحصيل."
        ),
        ReportExportChoice(
            ReportExportKind.PERFORMANCE_AND_ABSENCE,
            "أفضل الطلاب والأكثر غيابًا",
            "مع احترام شروط التأهل وترتيب المراكز المتساوية وفترة التقرير المحددة."
        ),
        ReportExportChoice(
            ReportExportKind.FEE_COLLECTION,
            "كشف تحصيل الرسوم",
            "المستحق والمحصل والمتبقي وحالة السداد لكل طالب."
        ),
        ReportExportChoice(
            ReportExportKind.TEACHER_SUMMARY,
            "التقرير الشهري للمدرس",
            "عدد الطلاب والصفوف والمجموعات والحصص والحضور والتحصيل."
        )
    )

    AlertDialog(
        onDismissRequest = { if (!isExporting) onDismiss() },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("حفظ ومشاركة التقارير", fontWeight = FontWeight.Bold)
                Text(
                    "الفترة: $reportMonth/$reportYear",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "اختر التقرير، ثم احفظه على الجهاز أو شاركه من التطبيقات المتاحة.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                choices.forEach { choice ->
                    val requiresPinNotice = ReportsExportService.isFinancialExport(choice.kind) &&
                        !state.financialPrivacy.isUnlocked
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    choice.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (requiresPinNotice) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Lock,
                                            contentDescription = "محمي برمز PIN",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            "يتطلب PIN",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            Text(
                                choice.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { onExport(choice.kind, true) },
                                    enabled = choice.enabled && !isExporting,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("export_save_${choice.kind.name}")
                                ) { Text("حفظ على الجهاز") }
                                Button(
                                    onClick = { onExport(choice.kind, false) },
                                    enabled = choice.enabled && !isExporting,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("export_share_${choice.kind.name}")
                                ) { Text("مشاركة") }
                            }
                            if (!choice.enabled) {
                                Text(
                                    when (choice.kind) {
                                        ReportExportKind.SELECTED_STUDENT_MONTHLY_PDF -> "اختر طالبًا أولًا من تبويب الطلاب."
                                        ReportExportKind.GROUP_WORKBOOK -> "اختر مجموعة أولًا."
                                        ReportExportKind.GRADE_WORKBOOK -> "اختر صفًا أولًا."
                                        else -> ""
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                if (isExporting) {
                    Spacer(Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator()
                        Text("جارٍ تجهيز التقرير...", modifier = Modifier.padding(start = 10.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !isExporting) { Text("إغلاق") }
        }
    )
}
