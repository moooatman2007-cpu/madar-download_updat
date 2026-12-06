package com.example.ui.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.NotificationDeliveryStatus
import com.example.ui.theme.*
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun ReportsDashboardSection(
    summary: DashboardSummaryData,
    lastBatchSummary: NotificationBatchSummary?,
    onPickDateClick: () -> Unit,
    onDismissBatchSummary: () -> Unit,
    onRefreshBatchStatus: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val formattedDate = remember(summary.date) {
        val formatter = DateTimeFormatter.ofPattern("EEEE، d MMMM yyyy", Locale.forLanguageTag("ar"))
        summary.date.format(formatter)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("reports_dashboard_section"),
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing12)
    ) {
        // 1. Primary Hero Dashboard Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(Dimens.Radius20),
            colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
            elevation = CardDefaults.cardElevation(defaultElevation = Dimens.ElevationMedium)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Dimens.Spacing16),
                verticalArrangement = Arrangement.spacedBy(Dimens.Spacing14)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "لوحة الملخص اليومي",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = formattedDate,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(Dimens.Radius12),
                        color = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(Dimens.Radius12))
                            .clickable(onClick = onPickDateClick)
                            .testTag("dashboard_date_picker_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CalendarToday,
                                contentDescription = "اختيار التاريخ",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "تغيير اليوم",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                        }
                    }
                }

                // Total Entities Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Dimens.Radius12))
                        .background(Color.White.copy(alpha = 0.07f))
                        .padding(vertical = 10.dp, horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DashboardEntityCounter(
                        label = "الطلاب",
                        count = summary.totalStudents,
                        icon = Icons.Default.People,
                        tint = Color.White,
                        tag = "dashboard_total_students"
                    )
                    VerticalDivider(
                        modifier = Modifier.height(28.dp),
                        color = Color.White.copy(alpha = 0.15f)
                    )
                    DashboardEntityCounter(
                        label = "المجموعات",
                        count = summary.totalGroups,
                        icon = Icons.Default.Groups,
                        tint = PrimaryIndigoDark,
                        tag = "dashboard_total_groups"
                    )
                    VerticalDivider(
                        modifier = Modifier.height(28.dp),
                        color = Color.White.copy(alpha = 0.15f)
                    )
                    DashboardEntityCounter(
                        label = "الصفوف",
                        count = summary.totalGrades,
                        icon = Icons.Default.School,
                        tint = WarmAmberLight,
                        tag = "dashboard_total_grades"
                    )
                }

                // Segmented Attendance Distribution Chart Bar
                AttendanceBreakdownBar(
                    summary = summary,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 2. Three Quick Attendance / Absence Stat Cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.Spacing8)
        ) {
            DashboardStatMiniCard(
                label = "حاضر",
                count = summary.presentCount,
                accentColor = EmeraldGreen,
                bgTint = EmeraldGreenLight,
                icon = Icons.Default.CheckCircle,
                tag = "dashboard_present_card",
                modifier = Modifier.weight(1f)
            )
            DashboardStatMiniCard(
                label = "غائب",
                count = summary.absentCount,
                accentColor = DangerRed,
                bgTint = DangerRedLight,
                icon = Icons.Default.Cancel,
                tag = "dashboard_absent_card",
                modifier = Modifier.weight(1f)
            )
            DashboardStatMiniCard(
                label = "لم يسجل",
                count = summary.noRecordCount,
                accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                bgTint = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                icon = Icons.Default.Schedule,
                tag = "dashboard_norecord_card",
                modifier = Modifier.weight(1f)
            )
        }

        // 3. Batch Delivery Status Summary Banner (shown after manual sends)
        lastBatchSummary?.let { batch ->
            BatchDeliveryStatusBanner(
                summary = batch,
                onDismiss = onDismissBatchSummary,
                onRefresh = onRefreshBatchStatus
            )
        }
    }
}

@Composable
private fun DashboardEntityCounter(
    label: String,
    count: Int,
    icon: ImageVector,
    tint: Color,
    tag: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.testTag(tag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Text(
                text = "$count",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                color = Color.White
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.72f)
        )
    }
}

@Composable
private fun AttendanceBreakdownBar(
    summary: DashboardSummaryData,
    modifier: Modifier = Modifier
) {
    val total = summary.totalStudents.coerceAtLeast(1)
    val presentFraction = summary.presentCount.toFloat() / total
    val absentFraction = summary.absentCount.toFloat() / total
    val excusedFraction = summary.excusedCount.toFloat() / total
    val rateText = String.format(Locale.US, "%.0f%%", summary.attendanceRate)

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "توزيع الحضور اليوم",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White.copy(alpha = 0.9f)
            )
            Text(
                text = "نسبة الحضور: $rateText",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = EmeraldGreenLight
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(6.dp))
        ) {
            val w = size.width
            val h = size.height
            drawRoundRect(
                color = Color.White.copy(alpha = 0.16f),
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = CornerRadius(h / 2f, h / 2f)
            )
            if (summary.totalStudents > 0) {
                var offsetX = 0f
                val presentW = w * presentFraction
                if (presentW > 0f) {
                    drawRect(color = EmeraldGreen, topLeft = Offset(offsetX, 0f), size = Size(presentW, h))
                    offsetX += presentW
                }
                val excusedW = w * excusedFraction
                if (excusedW > 0f) {
                    drawRect(color = ElectricBlue, topLeft = Offset(offsetX, 0f), size = Size(excusedW, h))
                    offsetX += excusedW
                }
                val absentW = w * absentFraction
                if (absentW > 0f) {
                    drawRect(color = DangerRed, topLeft = Offset(offsetX, 0f), size = Size(absentW, h))
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            BreakdownLegendDot(label = "حاضر (${summary.presentCount})", color = EmeraldGreen)
            BreakdownLegendDot(label = "غائب (${summary.absentCount})", color = DangerRed)
            if (summary.excusedCount > 0) {
                BreakdownLegendDot(label = "بعذر (${summary.excusedCount})", color = ElectricBlue)
            }
            BreakdownLegendDot(label = "لم يسجل (${summary.noRecordCount})", color = Color.White.copy(alpha = 0.55f))
        }
    }
}

@Composable
private fun BreakdownLegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
    }
}

@Composable
private fun DashboardStatMiniCard(
    label: String,
    count: Int,
    accentColor: Color,
    bgTint: Color,
    icon: ImageVector,
    tag: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.testTag(tag),
        shape = RoundedCornerShape(Dimens.Radius16),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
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
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(bgTint)
                ) {
                    Icon(icon, contentDescription = label, tint = accentColor, modifier = Modifier.size(16.dp))
                }
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black),
                    color = accentColor
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BatchDeliveryStatusBanner(
    summary: NotificationBatchSummary,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit
) {
    val isSuccess = summary.deliveryStatus == NotificationDeliveryStatus.SENT
    val accent = when (summary.deliveryStatus) {
        NotificationDeliveryStatus.SENT -> EmeraldGreen
        NotificationDeliveryStatus.ALREADY_SENT -> PrimaryIndigo
        NotificationDeliveryStatus.NO_ELIGIBLE_EVENT, NotificationDeliveryStatus.NO_PHONE -> WarmAmber
        NotificationDeliveryStatus.FAILED -> DangerRed
        else -> PrimaryIndigo
    }
    val bg = accent.copy(alpha = 0.08f)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("batch_delivery_summary_banner"),
        shape = RoundedCornerShape(Dimens.Radius12),
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (isSuccess) Icons.Default.CheckCircle else Icons.Default.Info,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = summary.message,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (summary.deliveryStatus != NotificationDeliveryStatus.SENT &&
                    (summary.pendingDeliveryCount > 0 || summary.serverSentCount > 0)
                ) {
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "تحديث حالة وصول الإشعارات", tint = MaterialTheme.colorScheme.primary)
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "إغلاق الملخص", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("مسجل: ${summary.createdCount + summary.alreadyExistsCount}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("وصل للجهاز: ${summary.deviceDeliveredCount}", style = MaterialTheme.typography.labelSmall, color = EmeraldGreen)
                    Text("أرسل للخادم: ${summary.serverSentCount}", style = MaterialTheme.typography.labelSmall, color = PrimaryIndigo)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("قيد التأكيد: ${summary.pendingDeliveryCount}", style = MaterialTheme.typography.labelSmall, color = WarmAmber)
                    Text("فشل/مفقود: ${summary.failedCount + summary.missingDeliveryCount}", style = MaterialTheme.typography.labelSmall, color = DangerRed)
                    Text("متخطى: ${summary.skippedCount}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
