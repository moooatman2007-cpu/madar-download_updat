package com.example.ui.student_detail

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Quiz
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.DangerRed
import com.example.ui.theme.Dimens
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.PrimaryIndigo
import com.example.ui.theme.WarmAmber
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudentStatusSummaryCard(
    statusSummary: StudentStatusSummary,
    onSelectTab: (StudentDetailTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val (accent, icon) = when (statusSummary.overallLevel) {
        StatusLevel.EXCELLENT -> EmeraldGreen to Icons.Default.Verified
        StatusLevel.GOOD -> PrimaryIndigo to Icons.Default.CheckCircle
        StatusLevel.NEEDS_ATTENTION -> DangerRed to Icons.Default.WarningAmber
        StatusLevel.INSUFFICIENT_DATA -> MaterialTheme.colorScheme.onSurfaceVariant to Icons.AutoMirrored.Filled.HelpOutline
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("overview_status_summary_card"),
        shape = RoundedCornerShape(Dimens.Radius20),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Dimens.Spacing16),
            verticalArrangement = Arrangement.spacedBy(Dimens.Spacing12)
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
                        .background(accent.copy(alpha = 0.14f))
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "الحالة العامة للطالب",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = statusSummary.overallLabel,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = accent
                    )
                    Text(
                        text = statusSummary.overallDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                statusSummary.domainBadges.forEach { badge ->
                    val badgeColor = when (badge.level) {
                        StatusLevel.EXCELLENT -> EmeraldGreen
                        StatusLevel.GOOD -> PrimaryIndigo
                        StatusLevel.NEEDS_ATTENTION -> DangerRed
                        StatusLevel.INSUFFICIENT_DATA -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = badgeColor.copy(alpha = 0.1f),
                        modifier = Modifier.clickable { onSelectTab(badge.tab) }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = badge.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = badge.valueText,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = badgeColor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OverviewPerformanceGrid(
    metrics: StudentRecordAnalyzer.StudentOverviewMetrics,
    onSelectTab: (StudentDetailTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("overview_performance_grid"),
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing10)
    ) {
        Text(
            text = "ملخص الأداء والمؤشرات",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing10),
            modifier = Modifier.fillMaxWidth()
        ) {
            PerformanceStatCard(
                title = "نسبة الحضور",
                timeframe = "آخر 30 يومًا",
                valueText = metrics.attendanceRate?.let { "$it%" } ?: "غير مسجل",
                detailText = if (metrics.attendanceRate != null) {
                    "${metrics.attendancePresent} حضور • ${metrics.attendanceAbsent} غياب"
                } else {
                    "لا يوجد حضور مسجل"
                },
                progress = metrics.attendanceRate?.div(100f),
                accent = when (val r = metrics.attendanceRate) {
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                    in 85..100 -> EmeraldGreen
                    in 70..84 -> WarmAmber
                    else -> DangerRed
                },
                icon = Icons.Default.EventAvailable,
                onClick = { onSelectTab(StudentDetailTab.ATTENDANCE) },
                modifier = Modifier.weight(1f)
            )
            PerformanceStatCard(
                title = "متوسط التسميع",
                timeframe = "إجمالي السجل",
                valueText = metrics.recitationAverage?.let { "$it%" } ?: "غير مسجل",
                detailText = if (metrics.recitationCount > 0) {
                    "${metrics.recitationCount} تسميع مسجل"
                } else {
                    "لا توجد تسميعات"
                },
                progress = metrics.recitationAverage?.div(100f),
                accent = when (val avg = metrics.recitationAverage) {
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                    in 85..100 -> EmeraldGreen
                    in 70..84 -> PrimaryIndigo
                    else -> DangerRed
                },
                icon = Icons.AutoMirrored.Filled.MenuBook,
                onClick = { onSelectTab(StudentDetailTab.RECITATIONS) },
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing10),
            modifier = Modifier.fillMaxWidth()
        ) {
            PerformanceStatCard(
                title = "متوسط الامتحانات",
                timeframe = "إجمالي السجل",
                valueText = metrics.examAverage?.let { "$it%" } ?: "غير مسجل",
                detailText = if (metrics.examCount > 0) {
                    val highest = metrics.examHighest?.let { " • أعلى $it%" }.orEmpty()
                    "${metrics.examCount} امتحان$highest"
                } else {
                    "لا توجد امتحانات"
                },
                progress = metrics.examAverage?.div(100f),
                accent = when (val avg = metrics.examAverage) {
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                    in 85..100 -> ElectricBlue
                    in 70..84 -> WarmAmber
                    else -> DangerRed
                },
                icon = Icons.Default.Quiz,
                onClick = { onSelectTab(StudentDetailTab.EXAMS) },
                modifier = Modifier.weight(1f)
            )
            PerformanceStatCard(
                title = "الواجبات",
                timeframe = "إجمالي السجل",
                valueText = metrics.homeworkRate?.let { "$it%" } ?: "غير مسجل",
                detailText = if (metrics.homeworkTotal > 0) {
                    "مكتمل ${metrics.homeworkCompleted} • ناقص ${metrics.homeworkIncomplete}"
                } else {
                    "لا توجد واجبات"
                },
                progress = metrics.homeworkRate?.div(100f),
                accent = when (val rate = metrics.homeworkRate) {
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                    in 80..100 -> EmeraldGreen
                    in 60..79 -> WarmAmber
                    else -> DangerRed
                },
                icon = Icons.AutoMirrored.Filled.Assignment,
                onClick = { onSelectTab(StudentDetailTab.HOMEWORK) },
                modifier = Modifier.weight(1f)
            )
        }

        // Financial Summary Tile (Full width for clean readability on 320dp)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onSelectTab(StudentDetailTab.PAYMENTS) },
            shape = RoundedCornerShape(Dimens.Radius16),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            val finAccent = when {
                metrics.overduePaymentMonths > 0 -> DangerRed
                metrics.paymentRemaining > 0.0 -> WarmAmber
                metrics.totalPaymentPaid > 0.0 -> EmeraldGreen
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Dimens.Spacing14),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(finAccent.copy(alpha = 0.12f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.AccountBalanceWallet,
                            contentDescription = null,
                            tint = finAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "الحالة المالية (كامل الأشهر)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = when {
                                metrics.overduePaymentMonths > 0 ->
                                    "${metrics.overduePaymentMonths} شهر متأخر • متبقي ${money(metrics.paymentRemaining)}"
                                metrics.paymentRemaining > 0.0 ->
                                    "متبقي غير مسدد: ${money(metrics.paymentRemaining)}"
                                metrics.totalPaymentPaid > 0.0 ->
                                    "منتظم — محصّل ${money(metrics.totalPaymentPaid)}"
                                else -> "لا توجد مستحقات مسجلة بعد"
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Text(
                    text = "التفاصيل",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun PerformanceStatCard(
    title: String,
    timeframe: String,
    valueText: String,
    detailText: String,
    progress: Float?,
    accent: Color,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(Dimens.Radius16),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Dimens.Spacing12),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
            }

            Text(
                text = timeframe,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )

            Text(
                text = valueText,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = accent,
                maxLines = 1
            )

            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    color = accent,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                )
            }

            Text(
                text = detailText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun RecentActivityTimelineCard(
    items: List<RecentActivityItem>,
    onSelectTab: (StudentDetailTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("overview_recent_activity_card"),
        shape = RoundedCornerShape(Dimens.Radius20),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Dimens.Spacing16),
            verticalArrangement = Arrangement.spacedBy(Dimens.Spacing10)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "أحدث الأنشطة والسجلات",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (items.isEmpty()) {
                Text(
                    text = "لا توجد أنشطة مسجلة لهذا الطالب بعد.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                items.forEachIndexed { index, activity ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    }
                    val (icon, typeColor) = when (activity.type) {
                        ActivityType.ATTENDANCE -> Icons.Default.EventAvailable to PrimaryIndigo
                        ActivityType.RECITATION -> Icons.AutoMirrored.Filled.MenuBook to EmeraldGreen
                        ActivityType.EXAM -> Icons.Default.Quiz to ElectricBlue
                        ActivityType.HOMEWORK -> Icons.AutoMirrored.Filled.Assignment to WarmAmber
                        ActivityType.PAYMENT -> Icons.Default.Payments to EmeraldGreen
                    }
                    val badgeColor = when (activity.isPositive) {
                        true -> EmeraldGreen
                        false -> DangerRed
                        null -> WarmAmber
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectTab(activity.targetTab) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(typeColor.copy(alpha = 0.12f))
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = typeColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activity.title,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${activity.date} • ${activity.subtitle}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = badgeColor.copy(alpha = 0.12f)
                        ) {
                            Text(
                                text = activity.badgeText,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = badgeColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OverviewQuickActionsCard(
    onRecordAttendance: () -> Unit,
    onRecordRecitation: () -> Unit,
    onRecordExam: () -> Unit,
    onRecordHomework: () -> Unit,
    onOpenPayments: () -> Unit,
    onOpenMonthlyReport: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("overview_quick_actions_card"),
        shape = RoundedCornerShape(Dimens.Radius20),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Dimens.Spacing16),
            verticalArrangement = Arrangement.spacedBy(Dimens.Spacing10)
        ) {
            Text(
                text = "إجراءات سريعة",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing8)
            ) {
                QuickActionTile(
                    label = "تسجيل حضور",
                    icon = Icons.Default.EventAvailable,
                    color = EmeraldGreen,
                    onClick = onRecordAttendance,
                    testTag = "quick_action_attendance",
                    modifier = Modifier.weight(1f)
                )
                QuickActionTile(
                    label = "تسجيل تسميع",
                    icon = Icons.AutoMirrored.Filled.MenuBook,
                    color = PrimaryIndigo,
                    onClick = onRecordRecitation,
                    testTag = "quick_action_recitation",
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing8)
            ) {
                QuickActionTile(
                    label = "تسجيل امتحان",
                    icon = Icons.Default.Quiz,
                    color = ElectricBlue,
                    onClick = onRecordExam,
                    testTag = "quick_action_exam",
                    modifier = Modifier.weight(1f)
                )
                QuickActionTile(
                    label = "تسجيل واجب",
                    icon = Icons.AutoMirrored.Filled.Assignment,
                    color = WarmAmber,
                    onClick = onRecordHomework,
                    testTag = "quick_action_homework",
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing8)
            ) {
                QuickActionTile(
                    label = "المدفوعات",
                    icon = Icons.Default.Payments,
                    color = EmeraldGreen,
                    onClick = onOpenPayments,
                    testTag = "quick_action_payments",
                    modifier = Modifier.weight(1f)
                )
                QuickActionTile(
                    label = "التقرير الشهري",
                    icon = Icons.Default.Assessment,
                    color = PrimaryIndigo,
                    onClick = onOpenMonthlyReport,
                    testTag = "quick_action_monthly_report",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    label: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    FilledTonalButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = color.copy(alpha = 0.11f),
            contentColor = color
        ),
        modifier = modifier
            .height(48.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun money(value: Double): String =
    (if (value % 1.0 == 0.0) value.toLong().toString() else "%.2f".format(Locale.US, value)) + " ج.م"
