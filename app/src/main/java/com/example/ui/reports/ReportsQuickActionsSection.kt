package com.example.ui.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AssignmentLate
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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

@Composable
fun ReportsQuickActionsTriggerButton(
    quickActionsData: QuickActionsData,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalPending = quickActionsData.absentCases.size +
        quickActionsData.todayIncompleteHomeworkCount

    Button(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = PrimaryIndigo.copy(alpha = 0.12f),
            contentColor = PrimaryIndigo
        ),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .testTag("open_quick_actions_hub_button")
    ) {
        Icon(
            imageVector = Icons.Default.NotificationsActive,
            contentDescription = null,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "إجراءات المتابعة والإرسال",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (totalPending > 0) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = DangerRed
            ) {
                Text(
                    text = totalPending.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
            Spacer(Modifier.width(4.dp))
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = null,
            modifier = Modifier.size(20.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsQuickActionsHubSheet(
    quickActionsData: QuickActionsData,
    selectedMonth: Int,
    selectedYear: Int,
    totalStudents: Int,
    onDismiss: () -> Unit,
    onActionClick: (QuickActionType) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
                .testTag("quick_actions_hub_sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "إجراءات المتابعة والإرسال",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black
            )
            Text(
                text = "اختر نوع الإشعار أو المتابعة لإرساله عبر واتساب بعد المراجعة والتأكيد.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))

            QuickActionHubRow(
                icon = Icons.Default.PersonOff,
                title = "الغياب وإشعارات أولياء الأمور",
                subtitle = if (quickActionsData.absentCases.isEmpty()) "لا توجد حالات غياب اليوم" else "${quickActionsData.absentCases.size} حالة غياب في اليوم المحدد",
                badgeCount = quickActionsData.absentCases.size,
                accentColor = DangerRed,
                testTag = "quick_action_absence",
                onClick = { onActionClick(QuickActionType.ABSENCE) }
            )
            QuickActionHubRow(
                icon = Icons.Default.MenuBook,
                title = "التسميعات وإرسال النتائج",
                subtitle = "اليوم: ${quickActionsData.todayRecitationCount} • الكل: ${quickActionsData.allRecitationCount}",
                badgeCount = quickActionsData.todayRecitationCount,
                accentColor = EmeraldGreen,
                testTag = "quick_action_recitation",
                onClick = { onActionClick(QuickActionType.RECITATION) }
            )
            QuickActionHubRow(
                icon = Icons.Default.Quiz,
                title = "الامتحانات وإرسال الدرجات",
                subtitle = "اليوم: ${quickActionsData.todayExamCount} • الكل: ${quickActionsData.allExamCount}",
                badgeCount = quickActionsData.todayExamCount,
                accentColor = ElectricBlue,
                testTag = "quick_action_exam",
                onClick = { onActionClick(QuickActionType.EXAM) }
            )
            QuickActionHubRow(
                icon = Icons.Default.AssignmentLate,
                title = "الواجبات غير المكتملة",
                subtitle = "اليوم: ${quickActionsData.todayIncompleteHomeworkCount} • الكل: ${quickActionsData.allIncompleteHomeworkCount}",
                badgeCount = quickActionsData.todayIncompleteHomeworkCount,
                accentColor = AmberWarning,
                testTag = "quick_action_homework",
                onClick = { onActionClick(QuickActionType.INCOMPLETE_HOMEWORK) }
            )
            QuickActionHubRow(
                icon = Icons.Default.Summarize,
                title = "التقارير الشهرية",
                subtitle = "شهر $selectedMonth/$selectedYear • $totalStudents طالب",
                badgeCount = 0,
                accentColor = VioletPurple,
                testTag = "quick_action_monthly",
                onClick = { onActionClick(QuickActionType.MONTHLY_REPORTS) }
            )
        }
    }
}

@Composable
private fun QuickActionHubRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeCount: Int,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = accentColor.copy(alpha = 0.14f),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(22.dp))
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (badgeCount > 0) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accentColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = badgeCount.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
