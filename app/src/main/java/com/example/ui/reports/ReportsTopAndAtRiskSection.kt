package com.example.ui.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AssignmentLate
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.DangerRed
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.PrimaryIndigo

internal fun LazyListScope.topAndAtRiskSectionContent(
    uiState: ReportsUiState,
    viewModel: ReportsViewModel,
    onNavigateToStudentDetail: (String) -> Unit
) {
    when (uiState.selectedTopRiskSubTab) {
        TopRiskSubTab.TOP -> topStudentsReportContent(
            uiState = uiState,
            viewModel = viewModel
        )
        TopRiskSubTab.MOST_ABSENT -> {
            val list = uiState.atRiskData.mostAbsent
            if (list.isEmpty()) {
                item(key = "most_absent_empty") {
                    ReportsEmptyStateCard(
                        icon = Icons.Default.PersonOff,
                        title = "لا توجد حالات غياب في هذه الفترة",
                        subtitle = "جميع الطلاب المسجلين التزموا بالحضور خلال النطاق المحدد."
                    )
                }
            } else {
                items(list, key = { "absent_${it.student.studentId}" }) { item ->
                    AtRiskStudentCard(
                        item = item,
                        badgeText = "${item.absentCount} غياب",
                        accentColor = DangerRed,
                        onClick = { onNavigateToStudentDetail(item.student.studentId) }
                    )
                }
            }
        }
        TopRiskSubTab.DECLINING -> {
            val list = uiState.atRiskData.declining
            val insufficient = uiState.atRiskData.insufficientDeclineDataCount
            if (insufficient > 0) {
                item(key = "declining_guard_note") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = PrimaryIndigo.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, PrimaryIndigo.copy(alpha = 0.2f))
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null, tint = PrimaryIndigo, modifier = Modifier.size(18.dp))
                            Text(
                                text = "لا يُصنَّف الطالب ضمن التراجع قبل توفر 4 درجات موثقة على الأقل ($insufficient طالب ببيانات غير كافية بعد).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
            if (list.isEmpty()) {
                item(key = "declining_empty") {
                    ReportsEmptyStateCard(
                        icon = Icons.AutoMirrored.Filled.TrendingDown,
                        title = "لا توجد حالات تراجع مؤكدة",
                        subtitle = "عند توفر بيانات كافية وتراجع متوسط الطالب بنسبة 10% فأكثر سيظهر هنا تلقائيًا."
                    )
                }
            } else {
                items(list, key = { "declining_${it.student.studentId}" }) { item ->
                    AtRiskStudentCard(
                        item = item,
                        badgeText = item.scoreDelta?.let { "${it.toInt()}%" } ?: "تراجع",
                        accentColor = DangerRed,
                        onClick = { onNavigateToStudentDetail(item.student.studentId) }
                    )
                }
            }
        }
        TopRiskSubTab.INCOMPLETE_HOMEWORK -> {
            val list = uiState.atRiskData.incompleteHomework
            if (list.isEmpty()) {
                item(key = "incomplete_hw_empty") {
                    ReportsEmptyStateCard(
                        icon = Icons.Default.AssignmentLate,
                        title = "لا توجد واجبات ناقصة",
                        subtitle = "جميع الواجبات المسجلة خلال هذه الفترة مكتملة."
                    )
                }
            } else {
                items(list, key = { "hw_${it.student.studentId}" }) { item ->
                    AtRiskStudentCard(
                        item = item,
                        badgeText = "${item.incompleteHomeworkCount} ناقص",
                        accentColor = AmberWarning,
                        onClick = { onNavigateToStudentDetail(item.student.studentId) }
                    )
                }
            }
        }
        TopRiskSubTab.FOLLOW_UP -> {
            val list = uiState.atRiskData.needsFollowUp
            if (list.isEmpty()) {
                item(key = "follow_up_empty") {
                    ReportsEmptyStateCard(
                        icon = Icons.Default.NotificationsActive,
                        title = "لا توجد حالات عاجلة للمتابعة",
                        subtitle = "تظهر هنا حالات الغياب المتكرر أو الواجبات الناقصة أو التراجع المؤكد."
                    )
                }
            } else {
                items(list, key = { "followup_${it.student.studentId}" }) { item ->
                    AtRiskStudentCard(
                        item = item,
                        badgeText = "متابعة",
                        accentColor = AmberWarning,
                        onClick = { onNavigateToStudentDetail(item.student.studentId) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AtRiskStudentCard(
    item: AtRiskStudentItem,
    badgeText: String,
    accentColor: Color,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("at_risk_card_${item.student.studentId}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = accentColor.copy(alpha = 0.14f),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = item.student.fullName.take(1),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Black,
                        color = accentColor
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.student.fullName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.gradeName} • ${item.groupName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.reasonAr,
                    style = MaterialTheme.typography.bodySmall,
                    color = accentColor,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = accentColor.copy(alpha = 0.12f)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "عرض ملف الطالب",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
