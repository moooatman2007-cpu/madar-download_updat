package com.example.ui.home

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private const val DEFAULT_VISIBLE_TASKS = 4

@Composable
fun DailyTasksCard(
    summary: DailyTasksSummary,
    palette: HomePalette,
    onTaskClick: (DailyTaskItem) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .testTag("home_daily_tasks_card"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.border),
        elevation = CardDefaults.cardElevation(defaultElevation = if (palette.isDark) 0.dp else 1.5.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.goldSoft)
                    ) {
                        Icon(
                            imageVector = Icons.Default.TaskAlt,
                            contentDescription = null,
                            tint = palette.gold,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "مهامك اليوم",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                            color = palette.textPrimary
                        )
                        Text(
                            text = when {
                                !summary.hasAnyTasks -> "جدول متوازن وخالٍ من المهام المعلقة"
                                summary.pendingTasksCount == 0 -> "أنجزت مهام اليوم المجدولة"
                                else -> "أولوياتك المرتبة لمتابعة اليوم"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                }

                val pillBg = when {
                    !summary.hasAnyTasks -> palette.successBg
                    summary.pendingTasksCount == 0 -> palette.successBg
                    summary.tasks.any { it.priority == DailyTaskPriority.CRITICAL } -> palette.criticalBg
                    else -> palette.goldSoft
                }
                val pillText = when {
                    !summary.hasAnyTasks -> "صافٍ"
                    summary.pendingTasksCount == 0 -> "مكتمل ✓"
                    summary.pendingTasksCount == 1 -> "مهمة واحدة"
                    else -> "${summary.pendingTasksCount} مهام"
                }
                val pillTextColor = when {
                    !summary.hasAnyTasks -> palette.successText
                    summary.pendingTasksCount == 0 -> palette.successText
                    summary.tasks.any { it.priority == DailyTaskPriority.CRITICAL } -> palette.criticalText
                    else -> palette.gold
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = pillBg
                ) {
                    Text(
                        text = pillText,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = pillTextColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            if (summary.hasProgressToShow) {
                Spacer(modifier = Modifier.height(12.dp))
                val pct = (summary.completionProgress * 100f).toInt().coerceIn(0, 100)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "التقدم الفعلي (${summary.completedStepsCount} من ${summary.totalStepsCount})",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (pct == 100) palette.successText else palette.textPrimary
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { summary.completionProgress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(CircleShape)
                        .testTag("home_tasks_progress_bar"),
                    color = if (pct == 100) palette.successText else palette.gold,
                    trackColor = palette.surfaceMuted,
                    strokeCap = StrokeCap.Round
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (!summary.hasAnyTasks) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.successBg,
                    border = BorderStroke(1.dp, palette.successBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_tasks_empty_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = palette.successText,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = "ممتاز! لا توجد مهام عاجلة عليك الآن.",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.successText
                        )
                    }
                }
            } else {
                val visibleTasks = if (expanded) summary.tasks else summary.tasks.take(DEFAULT_VISIBLE_TASKS)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    visibleTasks.forEach { task ->
                        DailyTaskRow(
                            task = task,
                            palette = palette,
                            onClick = { onTaskClick(task) }
                        )
                    }
                }

                if (summary.tasks.size > DEFAULT_VISIBLE_TASKS) {
                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = palette.border.copy(alpha = 0.6f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { expanded = !expanded }
                            .padding(vertical = 8.dp)
                            .testTag("home_tasks_expand_btn"),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (expanded) {
                                "عرض المهام الأساسية فقط"
                            } else {
                                "عرض كل المهام (${summary.tasks.size})"
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = palette.gold
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = palette.gold,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyTaskRow(
    task: DailyTaskItem,
    palette: HomePalette,
    onClick: () -> Unit
) {
    val (bg, border, accent) = when (task.statusStyle) {
        DailyTaskStatusStyle.CRITICAL -> Triple(palette.criticalBg, palette.criticalBorder, palette.criticalText)
        DailyTaskStatusStyle.WARNING -> Triple(palette.warningBg, palette.warningBorder, palette.warningText)
        DailyTaskStatusStyle.SUCCESS -> Triple(palette.successBg, palette.successBorder, palette.successText)
        DailyTaskStatusStyle.NEUTRAL -> Triple(palette.neutralBg, palette.neutralBorder, palette.neutralText)
    }

    val icon = when (task.category) {
        DailyTaskCategory.SYSTEM_SYNC_ALERT -> Icons.Default.ErrorOutline
        DailyTaskCategory.GROUP_ATTENDANCE -> if (task.isCompleted) Icons.Default.CheckCircle else Icons.Default.Groups
        DailyTaskCategory.PENDING_RECITATION -> Icons.AutoMirrored.Filled.MenuBook
        DailyTaskCategory.HOMEWORK_REVIEW -> Icons.AutoMirrored.Filled.Assignment
        DailyTaskCategory.FOLLOW_UP_STUDENTS -> Icons.Default.Warning
        DailyTaskCategory.MONTHLY_PAYMENTS -> Icons.Default.AccountBalanceWallet
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.surfaceElevated,
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("daily_task_item_${task.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(bg)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = bg
                    ) {
                        Text(
                            text = task.badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = accent,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = task.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = task.actionLabel,
                tint = palette.textMuted,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
