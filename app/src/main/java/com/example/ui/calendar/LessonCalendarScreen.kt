package com.example.ui.calendar

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.model.GroupDayMapper
import com.example.core.model.LessonSession
import com.example.core.model.RecurringScheduleIssue
import com.example.core.model.RecurringScheduleIssueType
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LessonCalendarScreen(
    onNavigateBack: () -> Unit,
    onRecordAttendance: (String, String) -> Unit,
    viewModel: LessonCalendarViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var notificationsAllowed by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted -> notificationsAllowed = granted }

    var makeupTarget by remember { mutableStateOf<LessonSession?>(null) }
    var makeupDate by remember { mutableStateOf(LocalDate.now(ZoneId.of("Africa/Cairo")).plusDays(1).toString()) }
    var makeupStart by remember { mutableStateOf("15:00") }
    var makeupEnd by remember { mutableStateOf("16:00") }
    val visibleItems = if (state.mode == LessonCalendarMode.MONTH) {
        state.items.filter { it.session.sessionDate == state.selectedDate.toString() }
    } else state.items

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("جدول الحصص") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::refresh) {
                        Icon(Icons.Default.Refresh, contentDescription = "تحديث الجدول")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ModeChip("يومي", state.mode == LessonCalendarMode.DAY, Modifier.weight(1f)) {
                    viewModel.selectMode(LessonCalendarMode.DAY)
                }
                ModeChip("أسبوعي", state.mode == LessonCalendarMode.WEEK, Modifier.weight(1f)) {
                    viewModel.selectMode(LessonCalendarMode.WEEK)
                }
                ModeChip("شهري", state.mode == LessonCalendarMode.MONTH, Modifier.weight(1f)) {
                    viewModel.selectMode(LessonCalendarMode.MONTH)
                }
            }
            Spacer(Modifier.height(12.dp))
            PeriodHeader(
                date = state.selectedDate,
                mode = state.mode,
                onPrevious = { viewModel.movePeriod(-1) },
                onNext = { viewModel.movePeriod(1) }
            )
            if (state.mode == LessonCalendarMode.MONTH) {
                MonthGrid(selectedDate = state.selectedDate, items = state.items, onSelectDate = viewModel::selectDate)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationsAllowed) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("فعّل الإشعارات حتى تصلك التذكيرات قبل الحصة بـ15 دقيقة.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }) { Text("تفعيل") }
                }
            }
            SummaryStrip(state)
            RecurringScheduleIssuesPanel(state.scheduleIssues)
            state.errorMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(6.dp))
            }
            state.actionMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
            if (state.isLoading) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.CircularProgressIndicator()
                }
            } else if (visibleItems.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (state.mode == LessonCalendarMode.MONTH) "لا توجد حصص في اليوم المحدد." else "لا توجد حصص في الفترة المحددة.",
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "أضف أيام ومواعيد للمجموعات من شاشة إدارة المجموعات.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(visibleItems, key = { it.session.id }) { item ->
                        LessonSessionCard(
                            item = item,
                            onComplete = { viewModel.markCompleted(item.session) },
                            onCancel = { viewModel.cancel(item.session) },
                            onMakeup = {
                                makeupTarget = item.session
                                makeupDate = LocalDate.parse(item.session.sessionDate).plusDays(1).toString()
                                makeupStart = item.session.startTime.take(5)
                                makeupEnd = item.session.endTime.take(5)
                            },
                            onRecordAttendance = { onRecordAttendance(item.session.groupId, item.session.sessionDate) }
                        )
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }

    makeupTarget?.let { original ->
        AlertDialog(
            onDismissRequest = { makeupTarget = null },
            title = { Text("إضافة حصة تعويضية") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("سيتم حفظ تأجيل الحصة والموعد التعويضي معًا، حتى لو لم يتوفر الإنترنت.")
                    OutlinedTextField(
                        value = makeupDate,
                        onValueChange = { makeupDate = it },
                        label = { Text("تاريخ الحصة YYYY-MM-DD") },
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = makeupStart,
                            onValueChange = { makeupStart = it },
                            label = { Text("من") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = makeupEnd,
                            onValueChange = { makeupEnd = it },
                            label = { Text("إلى") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.createMakeup(original, makeupDate, makeupStart, makeupEnd)
                    makeupTarget = null
                }) { Text("حفظ التعويض") }
            },
            dismissButton = {
                TextButton(onClick = { makeupTarget = null }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) },
        modifier = modifier.testTag("calendar_mode_$label")
    )
}

@Composable
private fun PeriodHeader(date: LocalDate, mode: LessonCalendarMode, onPrevious: () -> Unit, onNext: () -> Unit) {
    val title = when (mode) {
        LessonCalendarMode.DAY -> date.format(DateTimeFormatter.ofPattern("EEEE، dd MMMM yyyy", Locale("ar")))
        LessonCalendarMode.WEEK -> {
            val offset = (date.dayOfWeek.value + 1) % 7
            val start = date.minusDays(offset.toLong())
            "${start.format(DateTimeFormatter.ofPattern("dd/MM"))} - ${start.plusDays(6).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))}"
        }
        LessonCalendarMode.MONTH -> date.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale("ar")))
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onPrevious) { Icon(Icons.Default.ChevronRight, contentDescription = "الفترة السابقة") }
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        IconButton(onClick = onNext) { Icon(Icons.Default.ChevronLeft, contentDescription = "الفترة التالية") }
    }
}

@Composable
private fun SummaryStrip(state: LessonCalendarUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
            SummaryCell("الحصص", state.items.size.toString(), Modifier.weight(1f))
            SummaryCell("تمت", state.completedCount.toString(), Modifier.weight(1f))
            SummaryCell("ملغاة", state.cancelledCount.toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
            SummaryCell("ناقص حضور", state.missingDataCount.toString(), Modifier.weight(1f))
            SummaryCell("تأكيد الحالة", state.needsStatusConfirmationCount.toString(), Modifier.weight(1f))
            SummaryCell("تعارض", state.conflictCount.toString(), Modifier.weight(1f))
        }
    }
    if (state.missingDataCount > 0) {
        Text(
            "هناك ${state.missingDataCount} حصة تم تنفيذها ولم يكتمل تسجيل حضور جميع طلاب مجموعتها.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
    if (state.needsStatusConfirmationCount > 0) {
        Text(
            "هناك ${state.needsStatusConfirmationCount} حصة انتهى موعدها وتحتاج إلى تأكيد حالتها.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun RecurringScheduleIssuesPanel(issues: List<RecurringScheduleIssue>) {
    if (issues.isEmpty()) return
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("مراجعة مواعيد المجموعات", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
            issues.forEach { issue ->
                val message = when (issue.type) {
                    RecurringScheduleIssueType.MISSING_WEEKDAY ->
                        "المجموعة ${issue.groupName} ليس لها يوم أسبوعي محدد."
                    RecurringScheduleIssueType.TIME_OVERLAP -> {
                        val day = GroupDayMapper.toArabicDisplayOrNull(issue.dayOfWeek) ?: issue.dayOfWeek.orEmpty()
                        "تعارض يوم $day: ${issue.groupName} ${issue.startTime.take(5)}-${issue.endTime.take(5)} مع ${issue.otherGroupName.orEmpty()} ${issue.otherStartTime.orEmpty().take(5)}-${issue.otherEndTime.orEmpty().take(5)}."
                    }
                }
                Text(message, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SummaryCell(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(vertical = 8.dp, horizontal = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
private fun MonthGrid(selectedDate: LocalDate, items: List<LessonCalendarItem>, onSelectDate: (LocalDate) -> Unit) {
    val first = selectedDate.withDayOfMonth(1)
    val offset = (first.dayOfWeek.value + 1) % 7
    val days = List(offset) { null } + (1..selectedDate.lengthOfMonth()).map { first.withDayOfMonth(it) }
    val countByDate = items.groupingBy { it.session.sessionDate }.eachCount()
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            listOf("س", "ح", "ن", "ث", "ر", "خ", "ج").forEach {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        days.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    Box(
                        modifier = Modifier.weight(1f).padding(2.dp).size(36.dp).clip(CircleShape)
                            .background(if (date == selectedDate) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .clickable(enabled = date != null) { date?.let(onSelectDate) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (date != null) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    date.dayOfMonth.toString(),
                                    color = if (date == selectedDate) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelMedium
                                )
                                if ((countByDate[date.toString()] ?: 0) > 0) {
                                    Box(
                                        Modifier.size(4.dp).background(
                                            if (date == selectedDate) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                            CircleShape
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun LessonSessionCard(
    item: LessonCalendarItem,
    onComplete: () -> Unit,
    onCancel: () -> Unit,
    onMakeup: () -> Unit,
    onRecordAttendance: () -> Unit
) {
    val session = item.session
    val (statusLabel, statusColor) = when (session.status) {
        LessonSession.STATUS_COMPLETED -> "تمت" to Color(0xFF16804A)
        LessonSession.STATUS_CANCELLED -> "ملغاة" to MaterialTheme.colorScheme.error
        LessonSession.STATUS_POSTPONED -> "مؤجلة" to Color(0xFFB7791F)
        else -> "مجدولة" to MaterialTheme.colorScheme.primary
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth().testTag("lesson_card_${session.id}")
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(item.groupName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("${session.sessionDate}  •  ${session.startTime.take(5)} - ${session.endTime.take(5)}", style = MaterialTheme.typography.bodySmall)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(statusLabel, color = statusColor, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                    if (session.sessionType == LessonSession.TYPE_MAKEUP) {
                        Text("تعويضية", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                    }
                }
            }
            if (item.hasConflict) {
                Text("تعارض في موعد الحصة مع مجموعة أخرى", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
            }
            if (item.needsData) {
                Text(
                    "ناقص حضور ${item.missingAttendanceCount} طالبًا في هذه الحصة.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (item.needsStatusConfirmation) {
                Text(
                    "انتهى موعد الحصة؛ أكّد هل تمت أم أُلغيت أو أُجلت.",
                    color = MaterialTheme.colorScheme.tertiary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (session.status == LessonSession.STATUS_SCHEDULED) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = onRecordAttendance, modifier = Modifier.weight(1f)) { Text("تسجيل الحضور") }
                    OutlinedButton(onClick = onComplete, modifier = Modifier.weight(1f)) { Text("تمت") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onMakeup) { Text("تأجيل + تعويض") }
                    TextButton(onClick = onCancel) { Text("إلغاء الحصة", color = MaterialTheme.colorScheme.error) }
                }
            } else {
                Text(
                    when (session.status) {
                        LessonSession.STATUS_POSTPONED -> "تم تأجيل هذه الحصة."
                        LessonSession.STATUS_CANCELLED -> "تم إلغاء الحصة."
                        else -> "تم تسجيل تنفيذ الحصة."
                    },
                    style = MaterialTheme.typography.bodySmall
                )
                if (session.status == LessonSession.STATUS_COMPLETED && item.needsData) {
                    Button(onClick = onRecordAttendance, modifier = Modifier.fillMaxWidth()) {
                        Text("استكمال حضور هذه الحصة")
                    }
                }
            }
        }
    }
}
