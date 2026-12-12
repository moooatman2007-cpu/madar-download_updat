package com.example.ui.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.DangerRed
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.PrimaryIndigo
import com.example.ui.theme.VioletPurple

internal fun LazyListScope.performanceSectionContent(
    uiState: ReportsUiState
) {
    val summary = uiState.performanceSummary
    if (summary == null || (summary.recitationCount == 0 && summary.examCount == 0 && summary.homeworkTotal == 0 && summary.attendancePercent == null)) {
        item(key = "performance_empty") {
            ReportsEmptyStateCard(
                icon = Icons.AutoMirrored.Filled.TrendingUp,
                title = "لا توجد بيانات أداء في هذه الفترة",
                subtitle = "جرّب توسيع الفترة الزمنية أو تسجيل تسميعات وامتحانات وواجبات للطلاب."
            )
        }
        return
    }

    item(key = "performance_overview_card") {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("performance_overview_card"),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "ملخص الأداء التعليمي",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PerformanceKpiTile(
                        label = "التسميع",
                        value = summary.recitationAvg?.let { "${it.toInt()}%" } ?: "—",
                        delta = deltaText(summary.recitationAvg, summary.prevRecitationAvg),
                        subtitle = "${summary.recitationCount} سجل",
                        color = EmeraldGreen,
                        modifier = Modifier.weight(1f)
                    )
                    PerformanceKpiTile(
                        label = "الامتحانات",
                        value = summary.examAvg?.let { "${it.toInt()}%" } ?: "—",
                        delta = deltaText(summary.examAvg, summary.prevExamAvg),
                        subtitle = "${summary.examCount} سجل",
                        color = ElectricBlue,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PerformanceKpiTile(
                        label = "الواجبات",
                        value = summary.homeworkPercent?.let { "${it.toInt()}%" } ?: "—",
                        delta = deltaText(summary.homeworkPercent, summary.prevHomeworkPercent),
                        subtitle = "${summary.homeworkCompleted}/${summary.homeworkTotal} مكتمل",
                        color = AmberWarning,
                        modifier = Modifier.weight(1f)
                    )
                    PerformanceKpiTile(
                        label = "الإتقان (≥80%)",
                        value = summary.masteryRate?.let { "${it.toInt()}%" } ?: "—",
                        delta = null,
                        subtitle = "من التسميع والامتحانات",
                        color = VioletPurple,
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                ReportsMiniBarChart(
                    items = listOf(
                        Triple("متوسط التسميع", summary.recitationAvg, EmeraldGreen),
                        Triple("متوسط الامتحانات", summary.examAvg, ElectricBlue),
                        Triple("إنجاز الواجبات", summary.homeworkPercent, AmberWarning),
                        Triple("معدل الحضور", summary.attendancePercent, PrimaryIndigo)
                    )
                )
            }
        }
    }

    if (summary.byGroup.isNotEmpty()) {
        item(key = "performance_by_group_header") {
            Text(
                text = "الأداء حسب المجموعة",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        items(summary.byGroup, key = { "perf_group_${it.id}" }) { item ->
            PerformanceBreakdownCard(item = item)
        }
    }

    if (summary.byGrade.isNotEmpty()) {
        item(key = "performance_by_grade_header") {
            Text(
                text = "الأداء حسب الصف",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        items(summary.byGrade, key = { "perf_grade_${it.id}" }) { item ->
            PerformanceBreakdownCard(item = item)
        }
    }
}

@Composable
private fun PerformanceKpiTile(
    label: String,
    value: String,
    delta: Pair<String, Color>?,
    subtitle: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = color.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.22f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                delta?.let { (text, dColor) ->
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = dColor
                    )
                }
            }
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Black,
                color = color
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PerformanceBreakdownCard(item: PerformanceBreakdownItem) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${item.studentCount} طالب",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SmallMetricColumn("حضور", item.attendancePercent, PrimaryIndigo)
                SmallMetricColumn("تسميع", item.recitationAvg, EmeraldGreen)
                SmallMetricColumn("امتحان", item.examAvg, ElectricBlue)
                SmallMetricColumn("واجب", item.homeworkPercent, AmberWarning)
            }
        }
    }
}

@Composable
private fun SmallMetricColumn(label: String, value: Float?, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value?.let { "${it.toInt()}%" } ?: "—",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (value != null) color else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun deltaText(current: Float?, previous: Float?): Pair<String, Color>? {
    if (current == null || previous == null) return null
    val diff = (current - previous).toInt()
    if (diff == 0) return "0%" to Color.Gray
    return if (diff > 0) "+$diff%" to EmeraldGreen else "$diff%" to DangerRed
}
