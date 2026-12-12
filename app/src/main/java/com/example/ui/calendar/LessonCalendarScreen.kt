package com.example.ui.calendar

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.model.ArabicDateTimeFormatter
import com.example.core.model.LessonSession
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LessonCalendarScreen(
    onNavigateBack: () -> Unit,
    onRecordAttendance: (String, String) -> Unit,
    viewModel: LessonCalendarViewModel = viewModel(),
    onNavigateToGroups: () -> Unit = {},
    onOpenGroupDetails: (String) -> Unit = {},
    onOpenGroupAssessments: (String) -> Unit = {}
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

    var showDatePicker by remember { mutableStateOf(false) }
    var showAddExtraSheet by remember { mutableStateOf(false) }
    var detailsTarget by remember { mutableStateOf<LessonCalendarItem?>(null) }

    var makeupTarget by remember { mutableStateOf<LessonSession?>(null) }
    var makeupDate by remember { mutableStateOf(LocalDate.now(ZoneId.of("Africa/Cairo")).plusDays(1).toString()) }
    var makeupStart by remember { mutableStateOf("15:00") }
    var makeupEnd by remember { mutableStateOf("16:00") }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.actionMessage) {
        state.actionMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }

    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }

    val visibleItems = remember(state.items, state.mode, state.selectedDate) {
        when (state.mode) {
            LessonCalendarMode.DAY -> state.items
            LessonCalendarMode.WEEK,
            LessonCalendarMode.MONTH -> state.items.filter { it.session.sessionDate == state.selectedDate.toString() }
        }
    }
    val weekRange = remember(state.selectedDate) {
        viewModel.rangeFor(state.selectedDate, LessonCalendarMode.WEEK)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = Modifier.testTag("lesson_calendar_screen")
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Single compact premium header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("calendar_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Column(modifier = Modifier.padding(start = 2.dp)) {
                        Text(
                            text = "جدول حصصي",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "تابع مواعيد حصصك وإدارة يومك الدراسي",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.availableGroups.isNotEmpty()) {
                        IconButton(
                            onClick = { showAddExtraSheet = true },
                            modifier = Modifier.testTag("calendar_add_extra_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "إضافة حصة إضافية",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(
                        onClick = viewModel::refresh,
                        modifier = Modifier.testTag("calendar_refresh_button")
                    ) {
                        if (state.isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "تحديث الجدول",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            if (state.isLoading && state.items.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item(key = "segmented_mode") {
                        CalendarSegmentedModeBar(
                            selectedMode = state.mode,
                            onSelectMode = viewModel::selectMode
                        )
                    }

                    item(key = "summary_strip") {
                        CalendarCompactSummaryStrip(state = state)
                    }

                    item(key = "date_nav") {
                        CalendarDateNavigationCard(
                            selectedDate = state.selectedDate,
                            mode = state.mode,
                            weekRange = weekRange,
                            onPrevious = { viewModel.movePeriod(-1) },
                            onNext = { viewModel.movePeriod(1) },
                            onOpenDatePicker = { showDatePicker = true },
                            onJumpToToday = viewModel::jumpToToday
                        )
                    }

                    if (state.mode == LessonCalendarMode.WEEK) {
                        item(key = "week_strip") {
                            CalendarWeekStrip(
                                weekStart = weekRange.first,
                                selectedDate = state.selectedDate,
                                items = state.items,
                                onSelectDate = viewModel::selectDate
                            )
                        }
                    } else if (state.mode == LessonCalendarMode.MONTH) {
                        item(key = "month_grid") {
                            CalendarMonthGrid(
                                selectedDate = state.selectedDate,
                                items = state.items,
                                onSelectDate = viewModel::selectDate
                            )
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationsAllowed) {
                        item(key = "notif_prompt") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.NotificationsActive,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "فعّل الإشعارات للتذكير قبل الحصة بـ 15 دقيقة.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    TextButton(onClick = {
                                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }) { Text("تفعيل") }
                                }
                            }
                        }
                    }

                    if (state.scheduleIssues.isNotEmpty()) {
                        item(key = "schedule_issues") {
                            RecurringScheduleIssuesBanner(issues = state.scheduleIssues)
                        }
                    }

                    if (state.mode != LessonCalendarMode.DAY) {
                        item(key = "selected_day_subheader") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "حصص ${ArabicDateTimeFormatter.formatDateHeaderAr(state.selectedDate)}",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${visibleItems.size} حصة",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    if (visibleItems.isEmpty()) {
                        item(key = "empty_day") {
                            CalendarEmptyDayCard(
                                mode = state.mode,
                                hasActiveGroups = state.availableGroups.isNotEmpty(),
                                onSwitchToWeek = { viewModel.selectMode(LessonCalendarMode.WEEK) },
                                onManageGroups = onNavigateToGroups,
                                onAddExtraSession = { showAddExtraSheet = true }
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = visibleItems,
                            key = { _, item -> item.session.id }
                        ) { index, item ->
                            TimelineLessonRow(
                                item = item,
                                isFirst = index == 0,
                                isLast = index == visibleItems.lastIndex,
                                showTimelineRail = true,
                                onClick = { detailsTarget = item },
                                onRecordAttendance = {
                                    onRecordAttendance(item.session.groupId, item.session.sessionDate)
                                },
                                onComplete = { viewModel.markCompleted(item.session) },
                                onMakeup = {
                                    makeupTarget = item.session
                                    makeupDate = LocalDate.parse(item.session.sessionDate).plusDays(1).toString()
                                    makeupStart = ArabicDateTimeFormatter.formatHhMmForInput(item.session.startTime)
                                    makeupEnd = ArabicDateTimeFormatter.formatHhMmForInput(item.session.endTime)
                                },
                                onCancel = { viewModel.cancel(item.session) }
                            )
                        }
                    }

                    item(key = "bottom_spacer") {
                        Spacer(Modifier.height(20.dp))
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val initialMillis = remember(state.selectedDate) {
            state.selectedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { millis ->
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        viewModel.selectDate(picked)
                    }
                    showDatePicker = false
                }) { Text("اختيار") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("إلغاء") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    detailsTarget?.let { target ->
        LessonSessionDetailsBottomSheet(
            item = target,
            onDismiss = { detailsTarget = null },
            onRecordAttendance = { onRecordAttendance(target.session.groupId, target.session.sessionDate) },
            onMarkCompleted = { viewModel.markCompleted(target.session) },
            onMakeup = {
                makeupTarget = target.session
                makeupDate = LocalDate.parse(target.session.sessionDate).plusDays(1).toString()
                makeupStart = ArabicDateTimeFormatter.formatHhMmForInput(target.session.startTime)
                makeupEnd = ArabicDateTimeFormatter.formatHhMmForInput(target.session.endTime)
            },
            onCancel = { viewModel.cancel(target.session) },
            onOpenGroupDetails = onOpenGroupDetails,
            onOpenGroupAssessments = onOpenGroupAssessments
        )
    }

    if (showAddExtraSheet && state.availableGroups.isNotEmpty()) {
        AddExtraSessionBottomSheet(
            groups = state.availableGroups,
            defaultDate = state.selectedDate,
            isSaving = state.isSavingAction,
            onDismiss = { showAddExtraSheet = false },
            onConfirm = { groupId, date, start, end, notes ->
                viewModel.createExtraSession(groupId, date, start, end, notes)
                showAddExtraSheet = false
            }
        )
    }

    makeupTarget?.let { original ->
        AlertDialog(
            onDismissRequest = { makeupTarget = null },
            title = { Text("تأجيل وإضافة حصة تعويضية", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "سيتم تسجيل الحصة الأصلية كمؤجلة وحفظ الموعد التعويضي معًا حتى بدون إنترنت.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = makeupDate,
                        onValueChange = { makeupDate = it },
                        label = { Text("تاريخ الحصة YYYY-MM-DD") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = makeupStart,
                            onValueChange = { makeupStart = it },
                            label = { Text("من") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = makeupEnd,
                            onValueChange = { makeupEnd = it },
                            label = { Text("إلى") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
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
