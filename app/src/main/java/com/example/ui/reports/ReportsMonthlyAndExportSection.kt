package com.example.ui.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableView
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.model.MonthlyReport
import com.example.core.model.NotificationDeliveryStatus
import com.example.core.model.Student
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.DangerRed
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.PrimaryIndigo
import com.example.util.ReportExportKind

internal fun LazyListScope.monthlyAndExportSectionContent(
    uiState: ReportsUiState,
    viewModel: ReportsViewModel,
    isExporting: Boolean,
    onExport: (ReportExportKind, Boolean) -> Unit,
    onOpenExportDialog: () -> Unit,
    onNavigateToStudentDetail: (String) -> Unit
) {
    val comparison = uiState.monthlyComparison
    if (comparison != null) {
        item(key = "monthly_comparison_card") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("monthly_comparison_card"),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.CompareArrows, contentDescription = null, tint = PrimaryIndigo, modifier = Modifier.size(20.dp))
                        Text(
                            text = "مقارنة شهرية (${comparison.currentLabelAr} مقابل ${comparison.previousLabelAr})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Black
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ComparisonMiniTile("الحضور", comparison.currentAttendance, comparison.previousAttendance, PrimaryIndigo, Modifier.weight(1f))
                        ComparisonMiniTile("التسميع", comparison.currentRecitation, comparison.previousRecitation, EmeraldGreen, Modifier.weight(1f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ComparisonMiniTile("الامتحانات", comparison.currentExam, comparison.previousExam, ElectricBlue, Modifier.weight(1f))
                        ComparisonMiniTile("الواجبات", comparison.currentHomework, comparison.previousHomework, AmberWarning, Modifier.weight(1f))
                    }
                    Text(
                        text = "عدد أيام الحضور المسجلة: ${comparison.currentSessionsCount} (الشهر السابق: ${comparison.previousSessionsCount})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    // Export hub cards
    item(key = "monthly_export_hub_card") {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("monthly_export_hub_card"),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("تصدير ومشاركة التقارير", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
                    OutlinedButton(
                        onClick = onOpenExportDialog,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                    ) {
                        Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("كل الخيارات", style = MaterialTheme.typography.labelSmall)
                    }
                }

                val isExportLocked = !uiState.financialPrivacy.isUnlocked
                ExportQuickRow(
                    icon = Icons.Default.PictureAsPdf,
                    title = "ملخص المدرس الشهري",
                    accentColor = DangerRed,
                    enabled = !isExporting,
                    requiresPin = isExportLocked,
                    exportKind = ReportExportKind.TEACHER_SUMMARY,
                    onSave = { onExport(ReportExportKind.TEACHER_SUMMARY, true) },
                    onShare = { onExport(ReportExportKind.TEACHER_SUMMARY, false) }
                )
                ExportQuickRow(
                    icon = Icons.Default.TableView,
                    title = "دفتر المجموعة (Excel)",
                    accentColor = EmeraldGreen,
                    enabled = !isExporting,
                    requiresPin = isExportLocked,
                    exportKind = ReportExportKind.GROUP_WORKBOOK,
                    onSave = { onExport(ReportExportKind.GROUP_WORKBOOK, true) },
                    onShare = { onExport(ReportExportKind.GROUP_WORKBOOK, false) }
                )
                ExportQuickRow(
                    icon = Icons.Default.FolderZip,
                    title = "حزمة تقارير الطلاب الشهرية (PDF/ZIP)",
                    accentColor = PrimaryIndigo,
                    enabled = !isExporting,
                    requiresPin = isExportLocked,
                    exportKind = ReportExportKind.ALL_STUDENTS_MONTHLY_PDF,
                    onSave = { onExport(ReportExportKind.ALL_STUDENTS_MONTHLY_PDF, true) },
                    onShare = { onExport(ReportExportKind.ALL_STUDENTS_MONTHLY_PDF, false) }
                )
                ExportQuickRow(
                    icon = Icons.Default.CompareArrows,
                    title = "تقرير مقارنة الأشهر",
                    accentColor = ElectricBlue,
                    enabled = !isExporting,
                    requiresPin = isExportLocked,
                    exportKind = ReportExportKind.MONTH_COMPARISON,
                    onSave = { onExport(ReportExportKind.MONTH_COMPARISON, true) },
                    onShare = { onExport(ReportExportKind.MONTH_COMPARISON, false) }
                )
            }
        }
    }

    // Selected student monthly report (reuses existing studentReportContent)
    if (uiState.monthlyStudentReport != null) {
        item(key = "monthly_student_report_header") {
            Text(
                text = "تقرير الطالب الشهري (${uiState.selectedMonth}/${uiState.selectedYear})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }
        studentReportContent(
            uiState = uiState,
            onNavigateToStudentDetail = onNavigateToStudentDetail,
            viewModel = viewModel
        )
    } else {
        item(key = "monthly_student_not_selected") {
            ReportsEmptyStateCard(
                title = "اختر طالبًا لعرض تقريره الشهري",
                subtitle = "يمكنك اختيار طالب من شريط الفلاتر بالأعلى لمراجعة تقريره الشهري أو إرساله لولي الأمر."
            )
        }
    }
}

@Composable
private fun ComparisonMiniTile(
    label: String,
    current: Float?,
    previous: Float?,
    color: Color,
    modifier: Modifier = Modifier
) {
    val diffText = if (current != null && previous != null) {
        val d = (current - previous).toInt()
        when {
            d > 0 -> "+$d%"
            d < 0 -> "$d%"
            else -> "ثابت"
        }
    } else null
    val diffColor = when {
        current == null || previous == null -> MaterialTheme.colorScheme.onSurfaceVariant
        current > previous -> EmeraldGreen
        current < previous -> DangerRed
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = color.copy(alpha = 0.08f)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = current?.let { "${it.toInt()}%" } ?: "لا بيانات",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = if (current != null) color else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (diffText != null) "مقابل السابق: $diffText" else "السابق: ${previous?.let { "${it.toInt()}%" } ?: "—"}",
                style = MaterialTheme.typography.labelSmall,
                color = diffColor
            )
        }
    }
}

@Composable
private fun ExportQuickRow(
    icon: ImageVector,
    title: String,
    accentColor: Color,
    enabled: Boolean,
    requiresPin: Boolean,
    exportKind: ReportExportKind,
    onSave: () -> Unit,
    onShare: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(22.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (requiresPin) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = "يتطلب PIN",
                            tint = PrimaryIndigo,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "يتطلب رمز PIN",
                            style = MaterialTheme.typography.labelSmall,
                            color = PrimaryIndigo
                        )
                    }
                }
            }
            OutlinedButton(
                onClick = onSave,
                enabled = enabled,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 36.dp)
                    .testTag("quick_export_save_${exportKind.name}")
            ) {
                Text("حفظ", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
                onClick = onShare,
                enabled = enabled,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 36.dp)
                    .testTag("quick_export_share_${exportKind.name}")
            ) {
                Icon(Icons.Default.Share, contentDescription = "مشاركة", modifier = Modifier.size(14.dp))
            }
        }
    }
}
