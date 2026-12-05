package com.example.ui.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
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
import com.example.ui.theme.*

private data class QuickActionCardConfig(
    val type: QuickActionType,
    val title: String,
    val description: String,
    val badgeText: String,
    val buttonText: String,
    val icon: ImageVector,
    val accentColor: Color,
    val bgTint: Color,
    val tag: String
)

@Composable
fun ReportsQuickActionsSection(
    quickActionsData: QuickActionsData,
    selectedMonth: Int,
    selectedYear: Int,
    totalStudents: Int,
    onActionClick: (QuickActionType) -> Unit,
    modifier: Modifier = Modifier
) {
    val absentEligible = quickActionsData.absentCases.count { it.student.parentPhone.isNotBlank() }
    val absentTotal = quickActionsData.absentCases.size

    val recToday = quickActionsData.todayRecitationCount
    val recAll = quickActionsData.allRecitationCount

    val examToday = quickActionsData.todayExamCount
    val examAll = quickActionsData.allExamCount

    val hwToday = quickActionsData.todayIncompleteHomeworkCount
    val hwAll = quickActionsData.allIncompleteHomeworkCount

    val cards = listOf(
        QuickActionCardConfig(
            type = QuickActionType.ABSENCE,
            title = QuickActionType.ABSENCE.titleAr,
            description = if (absentTotal > 0) {
                "مسجل اليوم: $absentTotal غائب ($absentEligible برقم ولي أمر)"
            } else {
                "لا توجد حالات غياب مسجلة في هذا اليوم"
            },
            badgeText = "$absentTotal حالة",
            buttonText = "مراجعة وإرسال",
            icon = Icons.Default.PersonOff,
            accentColor = DangerRed,
            bgTint = DangerRedLight,
            tag = "quick_action_absence"
        ),
        QuickActionCardConfig(
            type = QuickActionType.RECITATION,
            title = QuickActionType.RECITATION.titleAr,
            description = if (recToday > 0) {
                "تسميعات مسجلة اليوم: $recToday • الإجمالي: $recAll"
            } else if (recAll > 0) {
                "لا يوجد اليوم ($recAll في تواريخ أخرى)"
            } else {
                "لم يتم تسجيل تسميعات بعد"
            },
            badgeText = "$recToday اليوم",
            buttonText = "عرض التسميعات",
            icon = Icons.Default.AutoStories,
            accentColor = EmeraldGreen,
            bgTint = EmeraldGreenLight,
            tag = "quick_action_recitation"
        ),
        QuickActionCardConfig(
            type = QuickActionType.EXAM,
            title = QuickActionType.EXAM.titleAr,
            description = if (examToday > 0) {
                "امتحانات مسجلة اليوم: $examToday • الإجمالي: $examAll"
            } else if (examAll > 0) {
                "لا يوجد اليوم ($examAll في تواريخ أخرى)"
            } else {
                "لم يتم تسجيل امتحانات بعد"
            },
            badgeText = "$examToday اليوم",
            buttonText = "عرض الامتحانات",
            icon = Icons.Default.School,
            accentColor = PrimaryIndigo,
            bgTint = PrimaryIndigoLight,
            tag = "quick_action_exam"
        ),
        QuickActionCardConfig(
            type = QuickActionType.INCOMPLETE_HOMEWORK,
            title = QuickActionType.INCOMPLETE_HOMEWORK.titleAr,
            description = if (hwToday > 0) {
                "واجبات لم تُنجز اليوم: $hwToday • الإجمالي: $hwAll"
            } else if (hwAll > 0) {
                "لا يوجد اليوم ($hwAll واجب غير مكتمل إجمالاً)"
            } else {
                "لا توجد واجبات غير مكتملة مسجلة"
            },
            badgeText = "$hwToday اليوم",
            buttonText = "مراجعة الواجبات",
            icon = Icons.AutoMirrored.Filled.Assignment,
            accentColor = WarmAmber,
            bgTint = WarmAmberLight,
            tag = "quick_action_homework"
        ),
        QuickActionCardConfig(
            type = QuickActionType.MONTHLY_REPORTS,
            title = QuickActionType.MONTHLY_REPORTS.titleAr,
            description = "ملخص شهر $selectedMonth / $selectedYear وإرسال تقارير أولياء الأمور",
            badgeText = "$totalStudents طالب",
            buttonText = "فتح التقارير",
            icon = Icons.Default.CalendarMonth,
            accentColor = VioletPurple,
            bgTint = VioletPurpleLight,
            tag = "quick_action_monthly"
        )
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("reports_quick_actions_section"),
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing12)
    ) {
        Column {
            Text(
                text = "الإجراءات السريعة",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "راجع الحالات الفعلية المسجلة قبل تأكيد إرسال إشعارات واتساب",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isWide = maxWidth >= 560.dp
            if (isWide) {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.Spacing10)) {
                    cards.chunked(2).forEach { rowCards ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing10)
                        ) {
                            rowCards.forEach { card ->
                                QuickActionCardItem(
                                    config = card,
                                    onClick = { onActionClick(card.type) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (rowCards.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(Dimens.Spacing10)) {
                    cards.forEach { card ->
                        QuickActionCardItem(
                            config = card,
                            onClick = { onActionClick(card.type) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionCardItem(
    config: QuickActionCardConfig,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier.testTag(config.tag),
        shape = RoundedCornerShape(Dimens.Radius16),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, config.accentColor.copy(alpha = 0.25f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Dimens.Spacing14),
            verticalArrangement = Arrangement.spacedBy(Dimens.Spacing10)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing12)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(config.bgTint)
                ) {
                    Icon(
                        imageVector = config.icon,
                        contentDescription = config.title,
                        tint = config.accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = config.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(Dimens.Radius8),
                            color = config.bgTint
                        ) {
                            Text(
                                text = config.badgeText,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = config.accentColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = config.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            FilledTonalButton(
                onClick = onClick,
                shape = RoundedCornerShape(Dimens.Radius12),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = config.bgTint,
                    contentColor = config.accentColor
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("${config.tag}_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = config.buttonText,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}
