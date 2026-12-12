package com.example.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.ArabicDateTimeFormatter
import com.example.core.model.Group
import com.example.core.model.GroupDayMapper
import com.example.core.model.LessonSession
import com.example.core.model.RecurringScheduleIssue
import com.example.core.model.RecurringScheduleIssueType
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningDark
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.MidarBlue
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun statusColorFor(
    session: LessonSession,
    hasConflict: Boolean,
    needsAttention: Boolean
): Color {
    val isDark = MaterialTheme.colorScheme.background.red < 0.2f
    return when {
        hasConflict || session.status == LessonSession.STATUS_CANCELLED -> MaterialTheme.colorScheme.error
        session.status == LessonSession.STATUS_COMPLETED && !needsAttention -> if (isDark) Color(0xFF34D399) else EmeraldGreen
        session.status == LessonSession.STATUS_POSTPONED || needsAttention -> if (isDark) AmberWarningDark else AmberWarning
        else -> MaterialTheme.colorScheme.primary
    }
}

@Composable
internal fun CalendarSegmentedModeBar(
    selectedMode: LessonCalendarMode,
    onSelectMode: (LessonCalendarMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(
                LessonCalendarMode.DAY to "يومي",
                LessonCalendarMode.WEEK to "أسبوعي",
                LessonCalendarMode.MONTH to "شهري"
            ).forEach { (mode, label) ->
                val isSelected = selectedMode == mode
                Surface(
                    onClick = { onSelectMode(mode) },
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .testTag("calendar_mode_$label"),
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    shadowElevation = if (isSelected) 1.dp else 0.dp
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CalendarCompactSummaryStrip(
    state: LessonCalendarUiState,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.red < 0.2f
    val completedColor = if (isDark) Color(0xFF34D399) else EmeraldGreen
    val warningColor = if (isDark) AmberWarningDark else AmberWarning
    val attentionCount = state.missingDataCount + state.needsStatusConfirmationCount

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SummaryMetricPill(
            label = "الكل",
            count = state.items.size,
            accentColor = MaterialTheme.colorScheme.onSurface
        )
        SummaryMetricPill(
            label = "قادمة",
            count = state.upcomingCount,
            accentColor = MaterialTheme.colorScheme.primary
        )
        SummaryMetricPill(
            label = "تمت",
            count = state.completedCount,
            accentColor = completedColor
        )
        if (attentionCount > 0) {
            SummaryMetricPill(
                label = "تحتاج إجراء",
                count = attentionCount,
                accentColor = warningColor,
                highlighted = true
            )
        }
        if (state.conflictCount > 0) {
            SummaryMetricPill(
                label = "تعارض",
                count = state.conflictCount,
                accentColor = MaterialTheme.colorScheme.error,
                highlighted = true
            )
        }
        if (state.cancelledCount > 0) {
            SummaryMetricPill(
                label = "ملغاة",
                count = state.cancelledCount,
                accentColor = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun SummaryMetricPill(
    label: String,
    count: Int,
    accentColor: Color,
    highlighted: Boolean = false
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (highlighted) accentColor.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (highlighted) accentColor.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
internal fun CalendarDateNavigationCard(
    selectedDate: LocalDate,
    mode: LessonCalendarMode,
    weekRange: Pair<LocalDate, LocalDate>,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onOpenDatePicker: () -> Unit,
    onJumpToToday: () -> Unit,
    modifier: Modifier = Modifier
) {
    val today = remember { LocalDate.now(ZoneId.of("Africa/Cairo")) }
    val title = when (mode) {
        LessonCalendarMode.DAY -> ArabicDateTimeFormatter.formatDateHeaderAr(selectedDate)
        LessonCalendarMode.WEEK -> ArabicDateTimeFormatter.formatWeekRangeAr(weekRange.first, weekRange.second)
        LessonCalendarMode.MONTH -> ArabicDateTimeFormatter.formatMonthYearAr(selectedDate)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
        shadowElevation = 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onPrevious,
                modifier = Modifier
                    .size(40.dp)
                    .testTag("calendar_prev_period")
            ) {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "الفترة السابقة",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenDatePicker)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("calendar_date_picker_trigger"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarMonth,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (selectedDate != today) {
                TextButton(
                    onClick = onJumpToToday,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text(
                        text = "اليوم",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            IconButton(
                onClick = onNext,
                modifier = Modifier
                    .size(40.dp)
                    .testTag("calendar_next_period")
            ) {
                Icon(
                    imageVector = Icons.Default.ChevronLeft,
                    contentDescription = "الفترة التالية",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
internal fun CalendarWeekStrip(
    weekStart: LocalDate,
    selectedDate: LocalDate,
    items: List<LessonCalendarItem>,
    onSelectDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    val today = remember { LocalDate.now(ZoneId.of("Africa/Cairo")) }
    val countByDate = remember(items) {
        items.groupingBy { it.session.sessionDate }.eachCount()
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            (0L..6L).forEach { offset ->
                val dayDate = weekStart.plusDays(offset)
                val isSelected = dayDate == selectedDate
                val isToday = dayDate == today
                val sessionCount = countByDate[dayDate.toString()] ?: 0
                val dayLabel = ArabicDateTimeFormatter.shortDayNameAr(dayDate.dayOfWeek)

                Surface(
                    onClick = { onSelectDate(dayDate) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("week_day_${dayDate}"),
                    shape = RoundedCornerShape(12.dp),
                    color = when {
                        isSelected -> MaterialTheme.colorScheme.primary
                        isToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                        else -> Color.Transparent
                    },
                    border = if (isToday && !isSelected) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                    } else null
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = dayLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = dayDate.dayOfMonth.toString(),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                        if (sessionCount > 0) {
                            Surface(
                                shape = CircleShape,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.22f)
                                } else {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                }
                            ) {
                                Text(
                                    text = sessionCount.toString(),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        } else {
                            Spacer(Modifier.height(14.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CalendarMonthGrid(
    selectedDate: LocalDate,
    items: List<LessonCalendarItem>,
    onSelectDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier
) {
    val today = remember { LocalDate.now(ZoneId.of("Africa/Cairo")) }
    val first = selectedDate.withDayOfMonth(1)
    val offset = (first.dayOfWeek.value + 1) % 7
    val days = remember(selectedDate.year, selectedDate.monthValue) {
        List(offset) { null } + (1..selectedDate.lengthOfMonth()).map { first.withDayOfMonth(it) }
    }
    val countByDate = remember(items) {
        items.groupingBy { it.session.sessionDate }.eachCount()
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf("سبت", "أحد", "اثنين", "ثلاثاء", "أربعاء", "خميس", "جمعة").forEach { header ->
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            text = header,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            days.chunked(7).forEach { week ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    week.forEach { date ->
                        if (date == null) {
                            Spacer(modifier = Modifier.weight(1f).height(42.dp))
                        } else {
                            val isSelected = date == selectedDate
                            val isToday = date == today
                            val count = countByDate[date.toString()] ?: 0
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(2.dp)
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when {
                                            isSelected -> MaterialTheme.colorScheme.primary
                                            isToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                                            else -> Color.Transparent
                                        }
                                    )
                                    .border(
                                        width = if (isToday && !isSelected) 1.dp else 0.dp,
                                        color = if (isToday && !isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else Color.Transparent,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable { onSelectDate(date) }
                                    .testTag("month_day_${date}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = date.dayOfMonth.toString(),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Medium
                                        ),
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                    if (count > 0) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            val dotCount = count.coerceAtMost(3)
                                            repeat(dotCount) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(4.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (isSelected) MaterialTheme.colorScheme.onPrimary
                                                            else MaterialTheme.colorScheme.primary
                                                        )
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    repeat(7 - week.size) {
                        Spacer(modifier = Modifier.weight(1f).height(42.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TimelineLessonRow(
    item: LessonCalendarItem,
    isFirst: Boolean,
    isLast: Boolean,
    showTimelineRail: Boolean,
    onClick: () -> Unit,
    onRecordAttendance: () -> Unit,
    onComplete: () -> Unit,
    onMakeup: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val session = item.session
    val accent = statusColorFor(
        session = session,
        hasConflict = item.hasConflict,
        needsAttention = item.needsData || item.needsStatusConfirmation
    )
    val startText = ArabicDateTimeFormatter.formatTime12hAr(session.startTime)
    val startParts = startText.split(" ")
    val hourPart = startParts.getOrElse(0) { startText }
    val periodPart = startParts.getOrElse(1) { "" }
    val timeRangeText = ArabicDateTimeFormatter.formatTimeRangeAr(session.startTime, session.endTime)
    val durationText = ArabicDateTimeFormatter.formatDurationAr(session.startTime, session.endTime)
    var showOverflowMenu by remember(session.id) { mutableStateOf(false) }

    val (statusLabel, _) = when {
        item.isHappeningNow -> "جارية الآن" to accent
        session.status == LessonSession.STATUS_COMPLETED -> "تمت" to accent
        session.status == LessonSession.STATUS_CANCELLED -> "ملغاة" to accent
        session.status == LessonSession.STATUS_POSTPONED -> "مؤجلة" to accent
        else -> "مجدولة" to accent
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .testTag("lesson_card_${session.id}")
    ) {
        if (showTimelineRail) {
            Box(modifier = Modifier.matchParentSize()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .width(54.dp)
                        .fillMaxHeight()
                        .padding(top = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = hourPart,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (item.isHappeningNow) accent else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false
                    )
                    if (periodPart.isNotBlank()) {
                        Text(
                            text = periodPart,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .size(if (item.isHappeningNow) 14.dp else 10.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = if (item.isHappeningNow) 0.25f else 1f))
                            .padding(if (item.isHappeningNow) 3.dp else 0.dp)
                    ) {
                        if (item.isHappeningNow) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(accent)
                            )
                        }
                    }
                    if (!isLast) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .weight(1f)
                                .padding(vertical = 4.dp)
                                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        )
                    }
                }
            }
        }

        Card(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (showTimelineRail) 60.dp else 0.dp,
                    bottom = if (isLast) 2.dp else 10.dp
                ),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (item.isHappeningNow) {
                    accent.copy(alpha = 0.06f)
                } else {
                    MaterialTheme.colorScheme.surface
                }
            ),
            border = BorderStroke(
                width = if (item.isHappeningNow || item.hasConflict) 1.5.dp else 1.dp,
                color = if (item.isHappeningNow || item.hasConflict) {
                    accent.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
                }
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = if (item.isHappeningNow) 2.dp else 0.dp)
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.groupName,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (item.gradeName.isNotBlank()) {
                            Text(
                                text = item.gradeName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = accent.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = accent,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }

                        if (session.sessionType == LessonSession.TYPE_MAKEUP) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = if (session.sourceSessionId != null) "تعويضية" else "إضافية",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.tertiary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MetaIconText(
                        icon = Icons.Default.AccessTime,
                        text = if (durationText.isNotBlank()) "$timeRangeText ($durationText)" else timeRangeText
                    )
                    MetaIconText(
                        icon = Icons.Default.People,
                        text = if (item.studentCount == 0) "لا يوجد طلاب" else "${item.studentCount} طالب"
                    )
                    if (!item.location.isNullOrBlank()) {
                        MetaIconText(
                            icon = Icons.Default.LocationOn,
                            text = item.location
                        )
                    }
                }

                if (item.hasConflict) {
                    InlineStatusNotice(
                        color = MaterialTheme.colorScheme.error,
                        text = "تعارض في موعد الحصة مع مجموعة أخرى"
                    )
                }
                if (item.needsData) {
                    val warningColor = if (MaterialTheme.colorScheme.background.red < 0.2f) AmberWarningDark else AmberWarning
                    InlineStatusNotice(
                        color = warningColor,
                        text = "ناقص تسجيل حضور ${item.missingAttendanceCount} طالب"
                    )
                }
                if (item.needsStatusConfirmation) {
                    val warningColor = if (MaterialTheme.colorScheme.background.red < 0.2f) AmberWarningDark else AmberWarning
                    InlineStatusNotice(
                        color = warningColor,
                        text = "انتهى وقت الحصة — أكّد الحالة (تمت / أُلغيت / أُجلت)"
                    )
                }

                if (session.status == LessonSession.STATUS_SCHEDULED) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onRecordAttendance,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 38.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "تسجيل الحضور",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onComplete,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 38.dp)
                        ) {
                            Text(
                                text = "تمت",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                softWrap = false
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "خيارات الحصة",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("تأجيل + تعويض") },
                                    leadingIcon = { Icon(Icons.Default.Schedule, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        onMakeup()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("إلغاء الحصة", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = {
                                        Icon(Icons.Default.Cancel, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        onCancel()
                                    }
                                )
                            }
                        }
                    }
                } else if (session.status == LessonSession.STATUS_COMPLETED && item.needsData) {
                    Button(
                        onClick = onRecordAttendance,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 38.dp)
                    ) {
                        Text(
                            text = "استكمال حضور هذه الحصة",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaIconText(
    icon: ImageVector,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun InlineStatusNotice(color: Color, text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.1f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = color, modifier = Modifier.size(15.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = color
            )
        }
    }
}

@Composable
internal fun CalendarEmptyDayCard(
    mode: LessonCalendarMode,
    hasActiveGroups: Boolean,
    onSwitchToWeek: () -> Unit,
    onManageGroups: () -> Unit,
    onAddExtraSession: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("calendar_empty_state_card"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.EventAvailable,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            }
            Text(
                text = "يوم هادئ بدون حصص",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = "لا توجد حصص مجدولة في هذا التاريخ. يمكنك استعراض أيام الأسبوع أو إضافة حصة استثنائية أو ضبط مواعيد المجموعات.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (mode != LessonCalendarMode.WEEK) {
                    OutlinedButton(
                        onClick = onSwitchToWeek,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                    ) {
                        Text(
                            text = "عرض أيام الأسبوع",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = onManageGroups,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                    ) {
                        Text(
                            text = "مواعيد المجموعات",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (hasActiveGroups) {
                    Button(
                        onClick = onAddExtraSession,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "حصة إضافية",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecurringScheduleIssuesBanner(
    issues: List<RecurringScheduleIssue>,
    modifier: Modifier = Modifier
) {
    if (issues.isEmpty()) return
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.1f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                Text(
                    text = "تنبيه مواعيد المجموعات",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.error
                )
            }
            issues.forEach { issue ->
                val message = when (issue.type) {
                    RecurringScheduleIssueType.MISSING_WEEKDAY ->
                        "المجموعة \"${issue.groupName}\" ليس لها يوم أسبوعي محدد."
                    RecurringScheduleIssueType.TIME_OVERLAP -> {
                        val day = GroupDayMapper.toArabicDisplayOrNull(issue.dayOfWeek) ?: issue.dayOfWeek.orEmpty()
                        val rangeA = ArabicDateTimeFormatter.formatTimeRangeAr(issue.startTime, issue.endTime)
                        val rangeB = ArabicDateTimeFormatter.formatTimeRangeAr(issue.otherStartTime, issue.otherEndTime)
                        "تعارض يوم $day: ${issue.groupName} ($rangeA) مع ${issue.otherGroupName.orEmpty()} ($rangeB)"
                    }
                }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LessonSessionDetailsBottomSheet(
    item: LessonCalendarItem,
    onDismiss: () -> Unit,
    onRecordAttendance: () -> Unit,
    onMarkCompleted: () -> Unit,
    onMakeup: () -> Unit,
    onCancel: () -> Unit,
    onOpenGroupDetails: (String) -> Unit,
    onOpenGroupAssessments: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val session = item.session
    val dateFormatted = runCatching {
        ArabicDateTimeFormatter.formatDateHeaderAr(LocalDate.parse(session.sessionDate))
    }.getOrDefault(session.sessionDate)
    val timeRange = ArabicDateTimeFormatter.formatTimeRangeAr(session.startTime, session.endTime)
    val duration = ArabicDateTimeFormatter.formatDurationAr(session.startTime, session.endTime)
    val accent = statusColorFor(session, item.hasConflict, item.needsData || item.needsStatusConfirmation)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        modifier = Modifier.testTag("lesson_session_details_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.groupName,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (item.gradeName.isNotBlank()) {
                        Text(
                            text = item.gradeName,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "إغلاق")
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetaIconText(Icons.Default.CalendarMonth, dateFormatted)
                    MetaIconText(
                        Icons.Default.AccessTime,
                        if (duration.isNotBlank()) "$timeRange • $duration" else timeRange
                    )
                    if (!item.location.isNullOrBlank()) {
                        MetaIconText(Icons.Default.LocationOn, item.location)
                    }
                    MetaIconText(
                        Icons.Default.People,
                        if (item.studentCount == 0) "لا يوجد طلاب في المجموعة" else "${item.studentCount} طالب مسجل"
                    )
                }
            }

            if (item.attendanceStats.expectedCount > 0) {
                val stats = item.attendanceStats
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = accent.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "ملخص الحضور لهذه الحصة",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = accent
                        )
                        Text(
                            text = "تم تسجيل ${stats.recordedCount} من ${stats.expectedCount} • حاضر: ${stats.presentCount} • غائب: ${stats.absentCount} • متأخر: ${stats.lateCount}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        onDismiss()
                        onRecordAttendance()
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sheet_record_attendance_button")
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("تسجيل الحضور", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (session.status == LessonSession.STATUS_SCHEDULED) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onMarkCompleted()
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("تأكيد أنها تمت", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenGroupDetails(session.groupId)
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sheet_open_group_details_button")
                ) {
                    Icon(Icons.Default.Groups, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("عرض المجموعة", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenGroupAssessments(session.groupId)
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Assignment, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("الامتحانات والواجبات", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            if (session.status == LessonSession.STATUS_SCHEDULED) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = {
                        onDismiss()
                        onMakeup()
                    }) { Text("تأجيل وإضافة تعويضية") }
                    TextButton(
                        onClick = {
                            onDismiss()
                            onCancel()
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) { Text("إلغاء الحصة") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddExtraSessionBottomSheet(
    groups: List<Group>,
    defaultDate: LocalDate,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (groupId: String, date: String, startTime: String, endTime: String, notes: String?) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedGroupId by remember(groups) { mutableStateOf(groups.firstOrNull()?.id.orEmpty()) }
    var groupMenuExpanded by remember { mutableStateOf(false) }
    var dateText by remember(defaultDate) { mutableStateOf(defaultDate.toString()) }
    var startTime by remember {
        mutableStateOf(
            groups.firstOrNull()?.startTime?.let(ArabicDateTimeFormatter::formatHhMmForInput) ?: "15:00"
        )
    }
    var endTime by remember {
        mutableStateOf(
            groups.firstOrNull()?.endTime?.let(ArabicDateTimeFormatter::formatHhMmForInput) ?: "16:30"
        )
    }
    var notes by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = { if (!isSaving) onDismiss() },
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "إضافة حصة استثنائية",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = "أضف حصة إضافية أو مراجعة لمجموعة محددة مع التحقق التلقائي من عدم التعارض.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Box(modifier = Modifier.fillMaxWidth()) {
                val selectedGroup = groups.firstOrNull { it.id == selectedGroupId }
                OutlinedTextField(
                    value = selectedGroup?.name ?: "اختر المجموعة",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("المجموعة") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clickable { groupMenuExpanded = true }
                )
                DropdownMenu(
                    expanded = groupMenuExpanded,
                    onDismissRequest = { groupMenuExpanded = false }
                ) {
                    groups.forEach { group ->
                        DropdownMenuItem(
                            text = { Text(group.name) },
                            onClick = {
                                selectedGroupId = group.id
                                startTime = ArabicDateTimeFormatter.formatHhMmForInput(group.startTime)
                                endTime = ArabicDateTimeFormatter.formatHhMmForInput(group.endTime)
                                groupMenuExpanded = false
                            }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = dateText,
                onValueChange = { dateText = it },
                label = { Text("التاريخ (YYYY-MM-DD)") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = startTime,
                    onValueChange = { startTime = it },
                    label = { Text("من (24 ساعة)") },
                    placeholder = { Text("15:00") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = endTime,
                    onValueChange = { endTime = it },
                    label = { Text("إلى (24 ساعة)") },
                    placeholder = { Text("16:30") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("ملاحظة (اختياري)") },
                placeholder = { Text("مراجعة قبل الامتحان") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { onConfirm(selectedGroupId, dateText, startTime, endTime, notes) },
                enabled = !isSaving && selectedGroupId.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("حفظ الحصة", fontWeight = FontWeight.Bold)
            }
        }
    }
}
