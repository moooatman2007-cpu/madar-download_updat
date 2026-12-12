package com.example.ui.reports

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.NotificationDeliveryStatus
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.DangerRed
import com.example.ui.theme.Dimens
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.PrimaryIndigo
import java.util.Locale

@Composable
fun CompactTeacherSnapshotCard(
    summary: DashboardSummaryData,
    currentMonthFinance: FinanceSummaryData,
    privacy: FinancialPrivacyUiState,
    isExpanded: Boolean,
    pendingFollowUpCount: Int,
    onToggleExpand: () -> Unit,
    onOpenQuickActionsHub: () -> Unit,
    onUnlockFinance: () -> Unit,
    onPickDateClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val canRevealFinance = privacy.isUnlocked
    val collectionDisplay = when {
        canRevealFinance && currentMonthFinance.hasRecordsForMonth ->
            "${formatCurrencyCompact(currentMonthFinance.totalCollected)} ج.م"
        canRevealFinance -> "لا سجلات"
        else -> "••••••"
    }
    val attendanceDisplay = if (summary.totalStudents > 0 &&
        (summary.presentCount + summary.absentCount + summary.excusedCount) > 0
    ) {
        "${summary.attendanceRate.toInt()}%"
    } else {
        "—"
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("compact_snapshot_card"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Compact always-visible header strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SnapshotChipMetric(
                    label = "الطلاب",
                    value = summary.totalStudents.toString(),
                    accent = PrimaryIndigo,
                    modifier = Modifier.weight(1f)
                )
                SnapshotChipMetric(
                    label = "المجموعات",
                    value = summary.totalGroups.toString(),
                    accent = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                SnapshotChipMetric(
                    label = "حضور اليوم",
                    value = attendanceDisplay,
                    accent = EmeraldGreen,
                    modifier = Modifier.weight(1f)
                )
                SnapshotChipMetric(
                    label = "التحصيل",
                    value = collectionDisplay,
                    accent = AmberWarning,
                    isMasked = !canRevealFinance,
                    modifier = Modifier.weight(1.15f)
                )
                Icon(
                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (isExpanded) "إخفاء التفاصيل" else "عرض التفاصيل",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.CalendarToday,
                                contentDescription = null,
                                tint = PrimaryIndigo,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "تاريخ المتابعة: ${summary.date}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = onPickDateClick,
                            modifier = Modifier.defaultMinSize(minHeight = 36.dp)
                        ) {
                            Text("تغيير التاريخ", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenQuickActionsHub,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp)
                                .testTag("snapshot_quick_actions_button")
                        ) {
                            Icon(
                                Icons.Default.NotificationsActive,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (pendingFollowUpCount > 0) "إجراءات المتابعة ($pendingFollowUpCount)" else "إجراءات المتابعة",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!canRevealFinance) {
                            OutlinedButton(
                                onClick = onUnlockFinance,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.6f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = AmberWarning),
                                modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("إظهار المالية", style = MaterialTheme.typography.labelMedium)
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = EmeraldGreen.copy(alpha = 0.12f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Default.LockOpen, contentDescription = null, tint = EmeraldGreen, modifier = Modifier.size(15.dp))
                                    Text(
                                        text = if (currentMonthFinance.hasRecordsForMonth) "${currentMonthFinance.collectionRate.toInt()}% تحصيل" else "لا مدفوعات",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldGreen,
                                        fontWeight = FontWeight.Bold
                                    )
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
private fun SnapshotChipMetric(
    label: String,
    value: String,
    accent: Color,
    isMasked: Boolean = false,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Black,
            color = if (isMasked) MaterialTheme.colorScheme.onSurfaceVariant else accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ReportsSectionTabBar(
    selectedSection: ReportsSection,
    onSelectSection: (ReportsSection) -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .testTag("reports_section_tabs"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ReportsSection.entries.forEach { section ->
            val isSelected = selectedSection == section
            val icon = when (section) {
                ReportsSection.ATTENDANCE -> Icons.Default.HowToReg
                ReportsSection.PERFORMANCE -> Icons.AutoMirrored.Filled.TrendingUp
                ReportsSection.STUDENTS -> Icons.Default.Person
                ReportsSection.TOP_AND_AT_RISK -> Icons.Default.EmojiEvents
                ReportsSection.FINANCE -> Icons.Default.AccountBalanceWallet
                ReportsSection.MONTHLY_EXPORT -> Icons.Default.Summarize
            }
            val bgColor = if (isSelected) PrimaryIndigo else MaterialTheme.colorScheme.surfaceContainerLow
            val contentColor = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
            val border = if (isSelected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            Surface(
                modifier = Modifier
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSelectSection(section) }
                    .testTag("reports_tab_${section.name.lowercase(Locale.ROOT)}"),
                shape = RoundedCornerShape(14.dp),
                color = bgColor,
                border = border
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = section.titleAr,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = contentColor,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun BatchDeliveryStatusBanner(
    batch: NotificationBatchSummary,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isSuccess = batch.deliveryStatus == NotificationDeliveryStatus.SENT
    val isFailed = batch.deliveryStatus == NotificationDeliveryStatus.FAILED ||
        batch.deliveryStatus == NotificationDeliveryStatus.NO_PHONE
    val tintColor = when {
        isSuccess -> EmeraldGreen
        isFailed -> DangerRed
        else -> AmberWarning
    }
    val icon = when {
        isSuccess -> Icons.Default.CheckCircle
        isFailed -> Icons.Default.ErrorOutline
        else -> Icons.Default.Schedule
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("batch_delivery_banner"),
        shape = RoundedCornerShape(14.dp),
        color = tintColor.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, tintColor.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tintColor, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = batch.message,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "وصل: ${batch.deviceDeliveredCount} • خادم: ${batch.serverSentCount} • معلق: ${batch.pendingDeliveryCount} • فشل: ${batch.failedCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!isSuccess) {
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "تحديث الحالة", tint = tintColor, modifier = Modifier.size(18.dp))
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun AttendanceBreakdownBar(
    presentCount: Int,
    absentCount: Int,
    excusedCount: Int = 0,
    noRecordCount: Int,
    totalStudents: Int,
    modifier: Modifier = Modifier
) {
    val safeTotal = totalStudents.coerceAtLeast(presentCount + absentCount + excusedCount + noRecordCount).coerceAtLeast(1)
    val presentFraction = presentCount.toFloat() / safeTotal
    val absentFraction = absentCount.toFloat() / safeTotal
    val excusedFraction = excusedCount.toFloat() / safeTotal
    val noRecordFraction = noRecordCount.toFloat() / safeTotal

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Segmented horizontal distribution bar
        val neutralColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(7.dp))
        ) {
            val w = size.width
            val h = size.height
            var startX = 0f
            fun drawSeg(fraction: Float, color: Color) {
                if (fraction <= 0f) return
                val segW = w * fraction
                drawRect(color = color, topLeft = Offset(startX, 0f), size = Size(segW, h))
                startX += segW
            }
            drawSeg(presentFraction, EmeraldGreen)
            drawSeg(absentFraction, DangerRed)
            drawSeg(excusedFraction, AmberWarning)
            drawSeg(noRecordFraction, neutralColor)
        }

        // Single non-duplicated legend row with counts
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BreakdownLegendItem("حاضر", presentCount, EmeraldGreen)
            BreakdownLegendItem("غائب", absentCount, DangerRed)
            if (excusedCount > 0) {
                BreakdownLegendItem("بعذر", excusedCount, AmberWarning)
            }
            BreakdownLegendItem("غير مسجل", noRecordCount, MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun BreakdownLegendItem(
    label: String,
    count: Int,
    color: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = "$label: $count",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun ReportsEmptyStateCard(
    icon: ImageVector = Icons.Default.Groups,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = PrimaryIndigo.copy(alpha = 0.1f),
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = PrimaryIndigo, modifier = Modifier.size(26.dp))
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = onAction,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
fun ReportsMiniBarChart(
    items: List<Triple<String, Float?, Color>>,
    modifier: Modifier = Modifier
) {
    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items.forEach { (label, value, color) ->
            val pct = value?.coerceIn(0f, 100f)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (pct != null) "${pct.toInt()}%" else "لا توجد بيانات",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (pct != null) color else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                ) {
                    val radius = CornerRadius(size.height / 2f, size.height / 2f)
                    drawRoundRect(color = trackColor, size = size, cornerRadius = radius)
                    if (pct != null && pct > 0f) {
                        val fillW = (size.width * (pct / 100f)).coerceAtLeast(size.height)
                        drawRoundRect(
                            color = color,
                            size = Size(fillW.coerceAtMost(size.width), size.height),
                            cornerRadius = radius
                        )
                    }
                }
            }
        }
    }
}

internal fun formatCurrencyCompact(value: Double): String {
    return if (value % 1.0 == 0.0) {
        String.format(Locale.US, "%,.0f", value)
    } else {
        String.format(Locale.US, "%,.2f", value)
    }
}
