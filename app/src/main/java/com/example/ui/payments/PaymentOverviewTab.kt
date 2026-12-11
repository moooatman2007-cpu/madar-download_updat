package com.example.ui.payments

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningLight
import com.example.ui.theme.DangerRed
import com.example.ui.theme.DangerRedLight
import com.example.ui.theme.DarkNavyCard
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.EmeraldGreenLight
import com.example.ui.theme.MidarBlue
import com.example.ui.theme.MidarBlueDark
import com.example.ui.theme.MidarBlueLight
import com.example.ui.theme.MidarNavy

internal data class GroupCollectionSummary(
    val key: String,
    val groupId: String?,
    val groupName: String,
    val gradeName: String,
    val rows: List<PaymentCollectionRow>
) {
    val totalStudents: Int get() = rows.size
    val skippedPaidCount: Int get() = rows.count { it.remainingAmount <= 0.0001 }
    val pendingCount: Int get() = rows.count { it.remainingAmount > 0.0001 }
    val totalDue: Double get() = rows.sumOf { it.dueAmount }
    val totalCollected: Double get() = rows.sumOf { it.paidAmount }
    val totalRemaining: Double get() = rows.sumOf { it.remainingAmount }
}

@Composable
internal fun PaymentOverviewTab(
    state: PaymentManagementUiState,
    isAmountsUnlocked: Boolean,
    periodTitle: String,
    onRequestCollectGroup: (GroupCollectionSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val rows = state.rows
    val totalDue = rows.sumOf { it.dueAmount }
    val totalCollected = rows.sumOf { it.paidAmount }
    val totalRemaining = rows.sumOf { it.remainingAmount }
    val totalStudents = rows.size
    val fullyPaidCount = rows.count { it.dueAmount > 0.0 && it.remainingAmount <= 0.0001 }
    val partialCount = rows.count { it.dueAmount > 0.0 && it.paidAmount > 0.0001 && it.remainingAmount > 0.0001 }
    val overdueCount = rows.count { it.dueAmount > 0.0 && it.remainingAmount > 0.0001 }
    val collectionRatio = if (totalDue <= 0.0) 0f else (totalCollected / totalDue).toFloat().coerceIn(0f, 1f)
    val collectionPct = (collectionRatio * 100f).toInt().coerceIn(0, 100)

    val groupSummaries = rows
        .groupBy { it.groupId ?: "__no_group__" }
        .toList()
        .sortedBy { it.second.firstOrNull()?.groupName.orEmpty() }
        .map { (key, groupRows) ->
            GroupCollectionSummary(
                key = key,
                groupId = groupRows.firstOrNull()?.groupId,
                groupName = groupRows.firstOrNull()?.groupName ?: "بدون مجموعة",
                gradeName = groupRows.firstOrNull()?.gradeName ?: "صف غير محدد",
                rows = groupRows
            )
        }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("payments_overview_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "hero_dashboard") {
            FinancialHeroCard(
                periodTitle = periodTitle,
                totalDue = totalDue,
                totalCollected = totalCollected,
                totalRemaining = totalRemaining,
                collectionRatio = collectionRatio,
                collectionPct = collectionPct,
                isUnlocked = isAmountsUnlocked
            )
        }

        item(key = "student_status_grid") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OverviewMetricTile(
                        title = "عدد الطلاب",
                        value = totalStudents.toString(),
                        icon = Icons.Default.Groups,
                        accent = MidarBlue,
                        container = MidarBlueLight,
                        modifier = Modifier.weight(1f)
                    )
                    OverviewMetricTile(
                        title = "مسدد بالكامل",
                        value = fullyPaidCount.toString(),
                        icon = Icons.Default.CheckCircle,
                        accent = EmeraldGreen,
                        container = EmeraldGreenLight,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OverviewMetricTile(
                        title = "سداد جزئي",
                        value = partialCount.toString(),
                        icon = Icons.Default.Schedule,
                        accent = AmberWarning,
                        container = AmberWarningLight,
                        modifier = Modifier.weight(1f)
                    )
                    OverviewMetricTile(
                        title = "المتأخرون",
                        value = overdueCount.toString(),
                        icon = Icons.Default.WarningAmber,
                        accent = DangerRed,
                        container = DangerRedLight,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item(key = "group_section_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.AccountBalanceWallet,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "التحصيل حسب المجموعة",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "${groupSummaries.size} مجموعة",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (!state.isLoading && groupSummaries.isEmpty()) {
            item(key = "empty_overview") {
                OverviewEmptyCard()
            }
        } else {
            items(groupSummaries, key = { "group_${it.key}" }) { summary ->
                GroupCollectionCard(
                    summary = summary,
                    isUnlocked = isAmountsUnlocked,
                    isBusy = state.processingGroupId == (summary.groupId ?: "__ungrouped__"),
                    anyGroupProcessing = state.processingGroupId != null,
                    onCollectClick = { onRequestCollectGroup(summary) }
                )
            }
        }
    }
}

@Composable
private fun FinancialHeroCard(
    periodTitle: String,
    totalDue: Double,
    totalCollected: Double,
    totalRemaining: Double,
    collectionRatio: Float,
    collectionPct: Int,
    isUnlocked: Boolean
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(MidarNavy, DarkNavyCard, MidarBlueDark)
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(22.dp))
            .padding(18.dp)
            .testTag("payments_hero_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "إجمالي المتبقي للتحصيل",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFFCBD5E1)
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!isUnlocked) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = Color(0xFF93C5FD),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            text = formatDisplayMoney(totalRemaining, isUnlocked),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("hero_remaining_amount")
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isUnlocked) Color(0xFF10B981).copy(alpha = 0.2f) else Color.White.copy(alpha = 0.12f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = null,
                            tint = if (isUnlocked) Color(0xFF34D399) else Color(0xFFCBD5E1),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (isUnlocked) "$collectionPct%" else MASKED_PERCENT,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isUnlocked) Color(0xFF6EE7B7) else Color(0xFFE2E8F0)
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "نسبة التحصيل • $periodTitle",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF94A3B8)
                    )
                    Text(
                        text = if (isUnlocked) "تم تحصيل $collectionPct% من المستحق" else "مخفي لحماية الخصوصية",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUnlocked) Color(0xFF6EE7B7) else Color(0xFFCBD5E1)
                    )
                }
                LinearProgressIndicator(
                    progress = { if (isUnlocked) collectionRatio else 0f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = Color(0xFF34D399),
                    trackColor = Color.White.copy(alpha = 0.14f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HeroSubMetric(
                    label = "إجمالي المستحق",
                    value = formatDisplayMoney(totalDue, isUnlocked),
                    valueColor = Color.White,
                    modifier = Modifier.weight(1f)
                )
                HeroSubMetric(
                    label = "إجمالي المحصّل",
                    value = formatDisplayMoney(totalCollected, isUnlocked),
                    valueColor = Color(0xFF6EE7B7),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun HeroSubMetric(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.08f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFCBD5E1),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OverviewMetricTile(
    title: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    container: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(container),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun GroupCollectionCard(
    summary: GroupCollectionSummary,
    isUnlocked: Boolean,
    isBusy: Boolean,
    anyGroupProcessing: Boolean,
    onCollectClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = summary.groupName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${summary.gradeName} • ${summary.totalStudents} طالب",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (summary.pendingCount == 0) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    }
                ) {
                    Text(
                        text = if (summary.skippedPaidCount > 0) {
                            "استثناء ${summary.skippedPaidCount} مسدد"
                        } else {
                            "${summary.pendingCount} للتحصيل"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (summary.pendingCount == 0) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GroupAmountBox(
                    label = "المستحق",
                    value = formatDisplayMoney(summary.totalDue, isUnlocked),
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                GroupAmountBox(
                    label = "المحصّل",
                    value = formatDisplayMoney(summary.totalCollected, isUnlocked),
                    valueColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                GroupAmountBox(
                    label = "المتبقي",
                    value = formatDisplayMoney(summary.totalRemaining, isUnlocked),
                    valueColor = if (summary.totalRemaining > 0.0001) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
            }

            Button(
                onClick = onCollectClick,
                enabled = summary.totalRemaining > 0.0001 && !anyGroupProcessing,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("collect_group_" + summary.key)
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(
                        imageVector = if (isUnlocked) Icons.Default.Payments else Icons.Default.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (summary.totalRemaining <= 0.0001) {
                        "المجموعة مسددة بالكامل"
                    } else if (summary.skippedPaidCount > 0) {
                        "تحصيل المجموعة (استثناء ${summary.skippedPaidCount} مسدد)"
                    } else {
                        "تحصيل المجموعة"
                    },
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GroupAmountBox(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OverviewEmptyCard() {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.AccountBalanceWallet,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            )
            Text("لا توجد مجموعات أو طلاب في هذه الفترة", fontWeight = FontWeight.Bold)
            Text(
                "أضف طلابًا أو غيّر الشهر لعرض لوحة الحسابات والتحصيل.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
