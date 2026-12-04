package com.example.ui.start_lesson

import android.media.AudioManager
import android.media.ToneGenerator
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.example.core.model.AttendanceStatus
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.model.Grade
import com.example.core.model.Group
import com.example.core.model.HomeworkStatus
import com.example.core.model.Student
import com.example.ui.attendance.BarcodeCameraScannerView
import com.example.ui.attendance.ScanResultType
import com.example.ui.components.EmptyStateView
import com.example.ui.components.OnlineInlineErrorBanner
import com.example.ui.components.OnlineStatusStateView
import com.example.ui.theme.DangerRed
import com.example.ui.theme.DangerRedLight
import com.example.ui.theme.DarkNavyCard
import com.example.ui.theme.Dimens
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.EmeraldGreenLight
import com.example.ui.theme.WarmAmberLight
import com.example.ui.theme.PrimaryIndigo
import com.example.ui.theme.PrimaryIndigoLight
import com.example.ui.theme.VioletPurple

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StartLessonScreen(
    onNavigateBack: () -> Unit,
    viewModel: StartLessonViewModel = viewModel(),
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val toneGenerator = remember {
        runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90) }.getOrNull()
    }

    DisposableEffect(toneGenerator) {
        onDispose { toneGenerator?.release() }
    }

    LaunchedEffect(uiState.scanFeedback?.eventId) {
        val feedback = uiState.scanFeedback ?: return@LaunchedEffect
        val tone = when (feedback.type) {
            ScanResultType.SUCCESS_PRESENT -> ToneGenerator.TONE_PROP_ACK
            ScanResultType.SUCCESS_PRESENT_AFTER_PREVIOUS_ABSENCE -> ToneGenerator.TONE_PROP_BEEP2
            ScanResultType.MARKED_ABSENT -> ToneGenerator.TONE_PROP_BEEP
            ScanResultType.WRONG_GROUP, ScanResultType.NOT_FOUND -> ToneGenerator.TONE_PROP_NACK
            ScanResultType.ALREADY_PRESENT, ScanResultType.ALREADY_ABSENT -> null
        }
        if (tone != null) {
            toneGenerator?.startTone(tone, 220)
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let { err ->
            Toast.makeText(context, err, Toast.LENGTH_LONG).show()
            viewModel.clearErrorMessage()
        }
    }

    LaunchedEffect(uiState.isFinished) {
        if (uiState.isFinished && uiState.currentStep != StartLessonStep.NOTIFICATION_REVIEW) {
            Toast.makeText(context, "تم إنهاء الحصة بنجاح 🎉", Toast.LENGTH_LONG).show()
            onNavigateBack()
        }
    }

    val stepTitle = when (uiState.currentStep) {
        StartLessonStep.SELECT_GROUP -> "1. اختيار المجموعة"
        StartLessonStep.ATTENDANCE -> "2. تسجيل الحضور"
        StartLessonStep.ATTENDANCE_SUMMARY -> "3. ملخص حضور اليوم"
        StartLessonStep.RECITATION_CHOICE -> "4. التسميع اليومي؟"
        StartLessonStep.RECITATION -> "5. تسجيل التسميع"
        StartLessonStep.HOMEWORK_CHOICE -> "6. الواجب اليومي؟"
        StartLessonStep.HOMEWORK -> "7. تسجيل الواجب"
        StartLessonStep.EXAM_CHOICE -> "8. الامتحان اليومي؟"
        StartLessonStep.EXAM -> "9. تسجيل الامتحان"
        StartLessonStep.REVIEW -> "10. إنهاء الحصة"
        StartLessonStep.NOTIFICATION_REVIEW -> "11. مراجعة الإشعارات"
    }

    val stepProgress = when (uiState.currentStep) {
        StartLessonStep.SELECT_GROUP -> 0.09f
        StartLessonStep.ATTENDANCE -> 0.18f
        StartLessonStep.ATTENDANCE_SUMMARY -> 0.27f
        StartLessonStep.RECITATION_CHOICE -> 0.36f
        StartLessonStep.RECITATION -> 0.45f
        StartLessonStep.HOMEWORK_CHOICE -> 0.54f
        StartLessonStep.HOMEWORK -> 0.63f
        StartLessonStep.EXAM_CHOICE -> 0.72f
        StartLessonStep.EXAM -> 0.81f
        StartLessonStep.REVIEW -> 0.90f
        StartLessonStep.NOTIFICATION_REVIEW -> 1.0f
    }

    val handleBack: () -> Unit = {
        if (!uiState.isSaving && !uiState.isSubmittingNotifications) {
            when (uiState.currentStep) {
                StartLessonStep.SELECT_GROUP -> onNavigateBack()
                StartLessonStep.ATTENDANCE -> viewModel.goToStep(StartLessonStep.SELECT_GROUP)
                StartLessonStep.ATTENDANCE_SUMMARY -> viewModel.goToStep(StartLessonStep.ATTENDANCE)
                StartLessonStep.RECITATION_CHOICE -> viewModel.goToStep(StartLessonStep.ATTENDANCE_SUMMARY)
                StartLessonStep.RECITATION -> viewModel.goToStep(StartLessonStep.RECITATION_CHOICE)
                StartLessonStep.HOMEWORK_CHOICE -> {
                    if (uiState.skipRecitation) {
                        viewModel.goToStep(StartLessonStep.RECITATION_CHOICE)
                    } else {
                        viewModel.goToStep(StartLessonStep.RECITATION)
                    }
                }
                StartLessonStep.HOMEWORK -> viewModel.goToStep(StartLessonStep.HOMEWORK_CHOICE)
                StartLessonStep.EXAM_CHOICE -> {
                    if (uiState.skipHomework) {
                        viewModel.goToStep(StartLessonStep.HOMEWORK_CHOICE)
                    } else {
                        viewModel.goToStep(StartLessonStep.HOMEWORK)
                    }
                }
                StartLessonStep.EXAM -> viewModel.goToStep(StartLessonStep.EXAM_CHOICE)
                StartLessonStep.REVIEW -> {
                    if (uiState.skipExam) {
                        viewModel.goToStep(StartLessonStep.EXAM_CHOICE)
                    } else {
                        viewModel.goToStep(StartLessonStep.EXAM)
                    }
                }
                StartLessonStep.NOTIFICATION_REVIEW -> onNavigateBack()
            }
        }
    }

    BackHandler(onBack = handleBack)

    val activeScopeLabel = uiState.selectedGroupName.ifBlank { uiState.selectedGradeName }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "ابدأ الحصة: $stepTitle",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (activeScopeLabel.isNotBlank() && uiState.currentStep != StartLessonStep.SELECT_GROUP) {
                            Text(
                                text = "المجموعة: $activeScopeLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = PrimaryIndigo
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = handleBack,
                        modifier = Modifier.testTag("start_lesson_back_button")
                    ) {
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                LinearProgressIndicator(
                    progress = { stepProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                    color = PrimaryIndigo,
                )
            }
        },
        modifier = modifier.testTag("start_lesson_screen")
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (uiState.currentStep) {
                StartLessonStep.SELECT_GROUP -> StepSelectGroupContent(uiState, viewModel)
                StartLessonStep.ATTENDANCE -> StepAttendanceContent(uiState, viewModel)
                StartLessonStep.ATTENDANCE_SUMMARY -> StepAttendanceSummaryContent(uiState, viewModel)
                StartLessonStep.RECITATION_CHOICE -> StepRecitationChoiceContent(uiState, viewModel)
                StartLessonStep.RECITATION -> StepRecitationContent(uiState, viewModel)
                StartLessonStep.HOMEWORK_CHOICE -> StepHomeworkChoiceContent(uiState, viewModel)
                StartLessonStep.HOMEWORK -> StepHomeworkContent(uiState, viewModel)
                StartLessonStep.EXAM_CHOICE -> StepExamChoiceContent(uiState, viewModel)
                StartLessonStep.EXAM -> StepExamContent(uiState, viewModel)
                StartLessonStep.REVIEW -> StepReviewContent(uiState, viewModel)
                StartLessonStep.NOTIFICATION_REVIEW -> {
                    val review = uiState.reviewState ?: NotificationReviewState()
                    NotificationReviewContent(
                        reviewState = review,
                        isSubmitting = uiState.isSubmittingNotifications,
                        creationSummary = uiState.notificationCreationSummary,
                        onConfirmAndProceed = {
                            viewModel.submitNotificationEvents(onComplete = onNavigateBack)
                        }
                    )
                }
            }
        }
    }

    // Unrecorded Attendance Warning Dialog
    if (uiState.showUnrecordedWarning) {
        val unrecorded = uiState.studentsInGroup.size - uiState.presentStudentIds.size
        AlertDialog(
            onDismissRequest = viewModel::dismissUnrecordedWarning,
            title = { Text("تنبيه الحضور", fontWeight = FontWeight.Bold) },
            text = { Text("يوجد $unrecorded طلاب لم يتم تسجيل حضورهم.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissUnrecordedWarning()
                        viewModel.finishLesson()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed)
                ) {
                    Text("إنهاء الحصة على أي حال", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    viewModel.dismissUnrecordedWarning()
                    viewModel.goToStep(StartLessonStep.ATTENDANCE)
                }) {
                    Text("مراجعة الحضور")
                }
            }
        )
    }
}

@Composable
fun StepSelectGroupContent(uiState: StartLessonUiState, viewModel: StartLessonViewModel) {
    val gradesById = uiState.grades.associateBy { it.id }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Dimens.Spacing20),
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing16)
    ) {
        Text(
            text = "اختر المجموعة الدراسية لبدء الحصة:",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        val loadError = uiState.loadError
        when {
            uiState.isLoading && uiState.groups.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = PrimaryIndigo)
                }
            }
            loadError != null && uiState.groups.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    OnlineStatusStateView(
                        isOffline = uiState.isOfflineError,
                        message = loadError,
                        onRetry = viewModel::retry
                    )
                }
            }
            uiState.groups.isEmpty() -> {
                EmptyStateView(
                    title = "لا توجد مجموعات مفعّلة",
                    description = "يرجى إضافة مجموعة دراسية وتعيين طلابها من قسم المجموعات أولاً",
                    buttonText = null
                )
            }
            else -> {
                if (loadError != null) {
                    OnlineInlineErrorBanner(
                        isOffline = uiState.isOfflineError,
                        message = loadError,
                        onRetry = viewModel::retry
                    )
                }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(Dimens.Spacing12),
                    modifier = Modifier.weight(1f)
                ) {
                    items(uiState.groups, key = { it.id }) { group: Group ->
                    val isSelected = uiState.selectedGroupId == group.id
                    val gradeName = gradesById[group.gradeId]?.name ?: ""
                    val studentCount = uiState.groupStudentCounts[group.id] ?: 0
                    val timeLabel = if (group.startTime.isNotBlank() && group.endTime.isNotBlank()) {
                        "${group.startTime} - ${group.endTime}"
                    } else {
                        ""
                    }

                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) PrimaryIndigoLight else MaterialTheme.colorScheme.surface
                        ),
                        border = if (isSelected) androidx.compose.foundation.BorderStroke(2.dp, PrimaryIndigo) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.selectGroup(group.id) }
                            .testTag("start_lesson_group_card_${group.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(Dimens.Spacing16),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) PrimaryIndigo else MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Groups,
                                        contentDescription = null,
                                        tint = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column {
                                    Text(
                                        text = group.name,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val metaParts = listOfNotNull(
                                        gradeName.takeIf { it.isNotBlank() },
                                        "الطلاب: $studentCount",
                                        timeLabel.takeIf { it.isNotBlank() }
                                    )
                                    Text(
                                        text = metaParts.joinToString(" • "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (isSelected) {
                                Icon(imageVector = Icons.Default.CheckCircle, contentDescription = "مختار", tint = PrimaryIndigo)
                            }
                        }
                    }
                }
                }

                Button(
                    onClick = { viewModel.goToStep(StartLessonStep.ATTENDANCE) },
                    enabled = uiState.selectedGroupId != null,
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryIndigo),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("start_lesson_proceed_attendance_button")
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        Text("ابدأ الحضور", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(imageVector = Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                    }
                }
            }
        }
    }
}

@OptIn(com.google.accompanist.permissions.ExperimentalPermissionsApi::class)
@Composable
fun StepAttendanceContent(uiState: StartLessonUiState, viewModel: StartLessonViewModel) {
    val total = uiState.studentsInGroup.size
    val present = uiState.presentStudentIds.size
    val absent = (total - present).coerceAtLeast(0)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Dimens.Spacing16)
    ) {
        // Summary bar
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = DarkNavyCard),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("تسجيل حضور المجموعة", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                    val scopeLabel = uiState.selectedGroupName.ifBlank { uiState.selectedGradeName }
                    Text("$scopeLabel ($total طالب)", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = Color.White)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(shape = RoundedCornerShape(8.dp), color = EmeraldGreenLight, contentColor = EmeraldGreen) {
                        Text("حاضر: $present", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                    Surface(shape = RoundedCornerShape(8.dp), color = DangerRedLight, contentColor = DangerRed) {
                        Text("غائب: $absent", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Scanner / List Toggle
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { viewModel.toggleScanner(false) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (!uiState.isScannerActive) PrimaryIndigo else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (!uiState.isScannerActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("قائمة الطلاب", fontWeight = FontWeight.Bold)
            }
            Button(
                onClick = { viewModel.toggleScanner(true) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (uiState.isScannerActive) PrimaryIndigo else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (uiState.isScannerActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text("📷 مسح بالباركود", fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (uiState.isScannerActive) {
            Column(modifier = Modifier.weight(1f)) {
                BarcodeCameraScannerView(
                    onBarcodeScanned = viewModel::processScannedBarcode,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                uiState.scanFeedback?.let { feedback ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = when (feedback.type) {
                                ScanResultType.SUCCESS_PRESENT -> EmeraldGreenLight
                                ScanResultType.SUCCESS_PRESENT_AFTER_PREVIOUS_ABSENCE -> WarmAmberLight
                                ScanResultType.MARKED_ABSENT -> DangerRedLight
                                ScanResultType.ALREADY_PRESENT -> Color(0xFFFFF8E1)
                                ScanResultType.ALREADY_ABSENT -> DangerRedLight
                                ScanResultType.NOT_FOUND -> DangerRedLight
                                ScanResultType.WRONG_GROUP -> Color(0xFFFFF3E0)
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when (feedback.type) {
                                        ScanResultType.SUCCESS_PRESENT -> "${feedback.student?.fullName} ✓ حاضر"
                                        ScanResultType.SUCCESS_PRESENT_AFTER_PREVIOUS_ABSENCE -> "${feedback.student?.fullName} ✓ حاضر — كان غائبًا في آخر حصة"
                                        ScanResultType.MARKED_ABSENT -> "${feedback.student?.fullName ?: "الطالب"} تم تسجيله غائبًا"
                                        ScanResultType.ALREADY_PRESENT -> "⚠️ تم تسجيل حضوره مسبقاً"
                                        ScanResultType.ALREADY_ABSENT -> "⚠️ ${feedback.student?.fullName ?: "الطالب"} مسجل غائب بالفعل"
                                        ScanResultType.NOT_FOUND -> "❌ طالب غير مسجل (${feedback.rawCode})"
                                        ScanResultType.WRONG_GROUP -> "⚠️ الطالب ليس ضمن هذه المجموعة"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                                if (feedback.type == ScanResultType.ALREADY_ABSENT && feedback.student != null) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Button(
                                        onClick = { viewModel.changeAbsentToPresent(feedback.student.studentId) },
                                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Text("تحويل إلى حاضر ✓", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                                    }
                                }
                            }
                            IconButton(onClick = viewModel::clearScanFeedback) {
                                Icon(imageVector = Icons.Default.Clear, contentDescription = null)
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(uiState.studentsInGroup, key = { it.studentId }) { student ->
                    val isPresent = uiState.presentStudentIds.contains(student.studentId)
                    val isExplicitlyAbsent = uiState.absentStudentIds.contains(student.studentId) || 
                        uiState.attendanceStatusMap[student.studentId] == AttendanceStatus.ABSENT
                    val isPaid = uiState.paymentsMap[student.studentId]?.isPaid ?: false

                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = when {
                                isPresent -> EmeraldGreenLight.copy(alpha = 0.4f)
                                isExplicitlyAbsent -> DangerRedLight.copy(alpha = 0.35f)
                                else -> MaterialTheme.colorScheme.surface
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.toggleStudentPresent(student.studentId) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isPresent -> EmeraldGreen
                                                isExplicitlyAbsent -> DangerRed
                                                else -> MaterialTheme.colorScheme.surfaceVariant
                                            }
                                        )
                                ) {
                                    if (isPresent) {
                                        Icon(imageVector = Icons.Default.Check, contentDescription = "حاضر", tint = Color.White)
                                    } else if (isExplicitlyAbsent) {
                                        Icon(imageVector = Icons.Default.Clear, contentDescription = "مسجل غائب", tint = Color.White)
                                    }
                                }
                                Column {
                                    Text(text = student.fullName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(text = "كود: ${student.studentCode}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (isExplicitlyAbsent && !isPresent) {
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = DangerRedLight,
                                                contentColor = DangerRed
                                            ) {
                                                Text(
                                                    text = "مسجل غائب بالفعل ⚠️",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            val isTogglingPayment = student.studentId in uiState.togglingPaymentStudentIds
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isTogglingPayment) MaterialTheme.colorScheme.surfaceVariant else if (isPaid) EmeraldGreenLight else DangerRedLight,
                                contentColor = if (isTogglingPayment) MaterialTheme.colorScheme.onSurfaceVariant else if (isPaid) EmeraldGreen else DangerRed,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isTogglingPayment) { viewModel.togglePaymentStatus(student.studentId) }
                                    .testTag("start_lesson_payment_chip_${student.studentId}")
                            ) {
                                if (isTogglingPayment) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(12.dp),
                                            strokeWidth = 2.dp,
                                            color = PrimaryIndigo
                                        )
                                        Text(
                                            text = "جارٍ التحديث...",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                    }
                                } else {
                                    Text(
                                        text = if (isPaid) "🟢 دفع" else "🔴 لم يدفع",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Button(
            onClick = { viewModel.goToStep(StartLessonStep.ATTENDANCE_SUMMARY) },
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryIndigo),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("التالي: ملخص الحضور", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
fun StepRecitationContent(uiState: StartLessonUiState, viewModel: StartLessonViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Dimens.Spacing16)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "تسجيل التسميع (اختياري)",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
            OutlinedButton(
                onClick = {
                    viewModel.setSkipRecitation(true)
                    viewModel.goToStep(StartLessonStep.HOMEWORK_CHOICE)
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("start_lesson_skip_recitation_button")
            ) {
                Icon(imageVector = Icons.Default.SkipNext, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("تخطي التسميع")
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "لا يتم إنشاء سجل تسميع لأي طالب إلا إذا أدخلت التسميع له صراحةً.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(uiState.studentsInGroup, key = { it.studentId }) { student ->
                val rec = uiState.recitationsMap[student.studentId] ?: StudentRecitationInput()

                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = student.fullName,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = PrimaryIndigo
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (rec.isRecorded) {
                                    Text(
                                        text = "سيتم الحفظ ✓",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = EmeraldGreen
                                    )
                                    IconButton(
                                        onClick = { viewModel.clearRecitationInput(student.studentId) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Clear,
                                            contentDescription = "مسح تسميع ${student.fullName}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "غير مسجل",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = rec.title,
                                onValueChange = { t ->
                                    viewModel.setSkipRecitation(false)
                                    viewModel.updateRecitationInput(studentId = student.studentId) {
                                        it.copy(title = t)
                                    }
                                },
                                label = { Text("عنوان التسميع (مثال: سورة النبأ)") },
                                modifier = Modifier.weight(1.5f),
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp)
                            )
                            OutlinedTextField(
                                value = rec.scoreStr,
                                onValueChange = { s ->
                                    viewModel.setSkipRecitation(false)
                                    viewModel.updateRecitationInput(studentId = student.studentId) {
                                        it.copy(scoreStr = s)
                                    }
                                },
                                label = { Text("الدرجة (من ${rec.maxScoreStr.ifBlank { "10" }})") },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Button(
            onClick = {
                viewModel.setSkipRecitation(false)
                viewModel.goToStep(StartLessonStep.HOMEWORK_CHOICE)
            },
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryIndigo),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("التالي: اختيار الواجب", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
fun StepHomeworkContent(uiState: StartLessonUiState, viewModel: StartLessonViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Dimens.Spacing16)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "تسجيل الواجب (اختياري)",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
            OutlinedButton(
                onClick = {
                    viewModel.setSkipHomework(true)
                    viewModel.goToStep(StartLessonStep.EXAM_CHOICE)
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("start_lesson_skip_homework_button")
            ) {
                Icon(imageVector = Icons.Default.SkipNext, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("تخطي الواجب")
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "اختر حالة الواجب أو أدخل عنوانه للطلاب الذين تريد تسجيل الواجب لهم فقط.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(uiState.studentsInGroup, key = { it.studentId }) { student ->
                val hw = uiState.homeworkMap[student.studentId] ?: StudentHomeworkInput()

                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = student.fullName,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = PrimaryIndigo
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (hw.isRecorded) "سيتم الحفظ ✓" else "غير مسجل",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (hw.isRecorded) FontWeight.Bold else FontWeight.Normal
                                    ),
                                    color = if (hw.isRecorded) EmeraldGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (hw.isRecorded) {
                                    IconButton(
                                        onClick = { viewModel.clearHomeworkInput(student.studentId) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Clear,
                                            contentDescription = "مسح واجب ${student.fullName}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = hw.title,
                            onValueChange = { t ->
                                viewModel.setSkipHomework(false)
                                viewModel.updateHomeworkInput(student.studentId) {
                                    it.copy(title = t)
                                }
                            },
                            label = { Text("عنوان الواجب (مثال: واجب الحصة)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            shape = RoundedCornerShape(8.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            val isDone = hw.isRecorded && hw.status == HomeworkStatus.COMPLETED
                            val isNotDone = hw.isRecorded && hw.status == HomeworkStatus.NOT_COMPLETED
                            OutlinedButton(
                                onClick = {
                                    viewModel.setSkipHomework(false)
                                    if (isDone) {
                                        viewModel.clearHomeworkInput(student.studentId)
                                    } else {
                                        viewModel.updateHomeworkInput(student.studentId) {
                                            it.copy(status = HomeworkStatus.COMPLETED, isRecorded = true)
                                        }
                                    }
                                },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (isDone) EmeraldGreen else Color.Transparent,
                                    contentColor = if (isDone) Color.White else EmeraldGreen
                                ),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("مكتمل ✓", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    viewModel.setSkipHomework(false)
                                    if (isNotDone) {
                                        viewModel.clearHomeworkInput(student.studentId)
                                    } else {
                                        viewModel.updateHomeworkInput(student.studentId) {
                                            it.copy(status = HomeworkStatus.NOT_COMPLETED, isRecorded = true)
                                        }
                                    }
                                },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (isNotDone) DangerRed else Color.Transparent,
                                    contentColor = if (isNotDone) Color.White else DangerRed
                                ),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("غير مكتمل ✗", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Button(
            onClick = {
                viewModel.setSkipHomework(false)
                viewModel.goToStep(StartLessonStep.EXAM_CHOICE)
            },
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryIndigo),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("التالي: اختيار الامتحان", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
fun StepExamContent(uiState: StartLessonUiState, viewModel: StartLessonViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Dimens.Spacing16)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "تسجيل الامتحان (اختياري)",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
            OutlinedButton(
                onClick = {
                    viewModel.setSkipExam(true)
                    viewModel.goToStep(StartLessonStep.REVIEW)
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("start_lesson_skip_exam_button")
            ) {
                Icon(imageVector = Icons.Default.SkipNext, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("تخطي الامتحان")
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "لا يتم حفظ نتيجة امتحان إلا للطلاب الذين تم إدخال بياناتهم.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(uiState.studentsInGroup, key = { it.studentId }) { student ->
                val ex = uiState.examsMap[student.studentId] ?: StudentExamInput()

                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = student.fullName,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = PrimaryIndigo
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (ex.isRecorded) {
                                    Text(
                                        text = "سيتم الحفظ ✓",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = EmeraldGreen
                                    )
                                    IconButton(
                                        onClick = { viewModel.clearExamInput(student.studentId) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Clear,
                                            contentDescription = "مسح امتحان ${student.fullName}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "غير مسجل",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = ex.examName,
                                onValueChange = { t ->
                                    viewModel.setSkipExam(false)
                                    viewModel.updateExamInput(student.studentId) {
                                        it.copy(examName = t)
                                    }
                                },
                                label = { Text("اسم الامتحان (مثال: اختبار الحصة)") },
                                modifier = Modifier.weight(1.5f),
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp)
                            )
                            OutlinedTextField(
                                value = ex.scoreStr,
                                onValueChange = { s ->
                                    viewModel.setSkipExam(false)
                                    viewModel.updateExamInput(student.studentId) {
                                        it.copy(scoreStr = s)
                                    }
                                },
                                label = { Text("الدرجة (من ${ex.maxScoreStr.ifBlank { "10" }})") },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                shape = RoundedCornerShape(8.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Button(
            onClick = {
                viewModel.setSkipExam(false)
                viewModel.goToStep(StartLessonStep.REVIEW)
            },
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryIndigo),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("التالي: مراجعة الحصة", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
fun StepReviewContent(uiState: StartLessonUiState, viewModel: StartLessonViewModel) {
    val total = uiState.studentsInGroup.size
    val present = uiState.presentStudentIds.size
    val absent = (total - present).coerceAtLeast(0)
    val recordedRecitations = uiState.recitationsMap.values.count { it.isRecorded }
    val recordedHomework = uiState.homeworkMap.values.count { it.isRecorded }
    val recordedExams = uiState.examsMap.values.count { it.isRecorded }
    val groupDisplayName = uiState.selectedGroupName.ifBlank { uiState.selectedGradeName }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Dimens.Spacing20),
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing16)
    ) {
        Text(
            text = "مراجعة الحصة قبل الإنهاء",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
        )

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Dimens.Spacing20),
                verticalArrangement = Arrangement.spacedBy(Dimens.Spacing12)
            ) {
                Text(
                    text = "المجموعة: $groupDisplayName",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = PrimaryIndigo
                )
                if (uiState.selectedGradeName.isNotBlank() && uiState.selectedGroupName.isNotBlank()) {
                    Text(
                        text = "الصف: ${uiState.selectedGradeName}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "إجمالي الطلاب: $total",
                    style = MaterialTheme.typography.bodyLarge
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("✅ حاضر: $present", color = EmeraldGreen, fontWeight = FontWeight.Bold)
                    Text("❌ غائب: $absent", color = DangerRed, fontWeight = FontWeight.Bold)
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("التسميع:")
                    Text(
                        when {
                            uiState.skipRecitation -> "تم التخطي"
                            recordedRecitations == 0 -> "لم يُسجَّل لأي طالب"
                            else -> "مسجل ($recordedRecitations طالب)"
                        }
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("الواجب:")
                    Text(
                        when {
                            uiState.skipHomework -> "تم التخطي"
                            recordedHomework == 0 -> "لم يُسجَّل لأي طالب"
                            else -> "مسجل ($recordedHomework طالب)"
                        }
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("الامتحان:")
                    Text(
                        when {
                            uiState.skipExam -> "تم التخطي"
                            recordedExams == 0 -> "لم يُسجَّل لأي طالب"
                            else -> "مسجل ($recordedExams طالب)"
                        }
                    )
                }
            }
        }

        uiState.partialSaveReport?.let { report ->
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DangerRedLight.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("start_lesson_partial_save_report")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(Dimens.Spacing16),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (!report.attendanceSaved) "فشل حفظ الحضور" else "تم حفظ جزء من بيانات الحصة",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = DangerRed
                    )
                    Text(
                        text = if (report.attendanceSaved) {
                            "✅ تم حفظ سجل الحضور بنجاح على السيرفر"
                        } else {
                            "❌ ${report.attendanceError ?: "تعذر حفظ سجل الحضور"}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (report.attendanceSaved) EmeraldGreen else DangerRed
                    )
                    if (report.savedRecitationCount > 0 || report.failedRecitations.isNotEmpty()) {
                        Text(
                            text = "التسميع: تم حفظ ${report.savedRecitationCount} • تعذر حفظ ${report.failedRecitations.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (report.savedHomeworkCount > 0 || report.failedHomework.isNotEmpty()) {
                        Text(
                            text = "الواجب: تم حفظ ${report.savedHomeworkCount} • تعذر حفظ ${report.failedHomework.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (report.savedExamCount > 0 || report.failedExams.isNotEmpty()) {
                        Text(
                            text = "الامتحان: تم حفظ ${report.savedExamCount} • تعذر حفظ ${report.failedExams.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    val allFailed = report.failedRecitations.map { "تسميع ${it.studentName}: ${it.message}" } +
                        report.failedHomework.map { "واجب ${it.studentName}: ${it.message}" } +
                        report.failedExams.map { "امتحان ${it.studentName}: ${it.message}" }
                    allFailed.take(4).forEach { line ->
                        Text(
                            text = "• $line",
                            style = MaterialTheme.typography.labelSmall,
                            color = DangerRed
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Button(
            onClick = viewModel::checkReviewBeforeFinish,
            enabled = !uiState.isSaving,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (uiState.partialSaveReport?.hasFailures == true) PrimaryIndigo else EmeraldGreen
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .testTag("start_lesson_finish_button")
        ) {
            if (uiState.isSaving) {
                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(24.dp))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (uiState.partialSaveReport?.hasFailures == true) "إعادة محاولة حفظ المتبقي" else "إنهاء الحصة",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    }
}

@Composable
fun StepAttendanceSummaryContent(uiState: StartLessonUiState, viewModel: StartLessonViewModel) {
    val total = uiState.studentsInGroup.size
    val present = uiState.presentStudentIds.size
    val absent = (total - present).coerceAtLeast(0)
    val absentStudents = uiState.studentsInGroup.filter { !uiState.presentStudentIds.contains(it.studentId) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Dimens.Spacing20),
        verticalArrangement = Arrangement.spacedBy(Dimens.Spacing16)
    ) {
        Text(
            text = "ملخص حضور الحصة اليوم",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Dimens.Spacing16),
                verticalArrangement = Arrangement.spacedBy(Dimens.Spacing12)
            ) {
                Text(
                    text = "إحصائيات المجموعة الحالية",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = PrimaryIndigo
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("إجمالي الطلاب: $total", style = MaterialTheme.typography.bodyLarge)
                    Text("حاضر: $present", color = EmeraldGreen, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                    Text("غائب: $absent", color = DangerRed, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        Text(
            text = "الطلاب الغائبون (${absentStudents.size}):",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        if (absentStudents.isEmpty()) {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = EmeraldGreenLight),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(Dimens.Spacing16),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null, tint = EmeraldGreen)
                    Text("ممتاز! جميع طلاب المجموعة حاضرون اليوم 🎉", fontWeight = FontWeight.Bold, color = EmeraldGreen)
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(absentStudents, key = { it.studentId }) { student ->
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(DangerRed)
                                )
                                Text(text = student.fullName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                            }
                            Text(text = "كود: ${student.studentCode}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(imageVector = Icons.Default.Notifications, contentDescription = null, tint = PrimaryIndigo)
                Text(
                    text = "سيتم تجهيز إشعارات الغياب لأولياء أمور الطلاب الغائبين في قائمة الانتظار لمراجعتها فور إنهاء الحصة.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Button(
            onClick = { viewModel.goToStep(StartLessonStep.RECITATION_CHOICE) },
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryIndigo),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("متابعة إلى اختيار التسميع", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
fun StepRecitationChoiceContent(uiState: StartLessonUiState, viewModel: StartLessonViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Dimens.Spacing24),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(100.dp)
                .clip(CircleShape)
                .background(PrimaryIndigoLight)
        ) {
            Icon(
                imageVector = Icons.Default.AutoStories,
                contentDescription = null,
                tint = PrimaryIndigo,
                modifier = Modifier.size(56.dp)
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "هل يوجد تسميع اليوم؟",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "يمكنك تسجيل وحفظ درجات الحفظ والتلاوة والملاحظات لكل طالب في هذه الحصة.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(modifier = Modifier.height(32.dp))

        Button(
            onClick = {
                viewModel.setSkipRecitation(false)
                viewModel.goToStep(StartLessonStep.RECITATION)
            },
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryIndigo),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("نعم، تسجيل التسميع", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedButton(
            onClick = {
                viewModel.setSkipRecitation(true)
                viewModel.goToStep(StartLessonStep.HOMEWORK_CHOICE)
            },
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("تخطي ومتابعة للواجب", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
fun StepHomeworkChoiceContent(uiState: StartLessonUiState, viewModel: StartLessonViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Dimens.Spacing24),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(100.dp)
                .clip(CircleShape)
                .background(PrimaryIndigoLight)
        ) {
            Icon(
                imageVector = Icons.Default.Assignment,
                contentDescription = null,
                tint = PrimaryIndigo,
                modifier = Modifier.size(56.dp)
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "هل يوجد واجب اليوم؟",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "حدد حالة تسليم الواجب (مكتمل / غير مكتمل) لتسجيل الالتزام ومتابعته.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(modifier = Modifier.height(32.dp))

        Button(
            onClick = {
                viewModel.setSkipHomework(false)
                viewModel.goToStep(StartLessonStep.HOMEWORK)
            },
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryIndigo),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("نعم، تسجيل الواجب", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedButton(
            onClick = {
                viewModel.setSkipHomework(true)
                viewModel.goToStep(StartLessonStep.EXAM_CHOICE)
            },
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("تخطي ومتابعة للامتحان", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
fun StepExamChoiceContent(uiState: StartLessonUiState, viewModel: StartLessonViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(Dimens.Spacing24),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(100.dp)
                .clip(CircleShape)
                .background(PrimaryIndigoLight)
        ) {
            Icon(
                imageVector = Icons.Default.School,
                contentDescription = null,
                tint = PrimaryIndigo,
                modifier = Modifier.size(56.dp)
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "هل يوجد امتحان اليوم؟",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "سجل نتائج الامتحان والدرجات لتوثيق مستوى الطلاب الشهري والأكاديمي.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(modifier = Modifier.height(32.dp))

        Button(
            onClick = {
                viewModel.setSkipExam(false)
                viewModel.goToStep(StartLessonStep.EXAM)
            },
            colors = ButtonDefaults.buttonColors(containerColor = PrimaryIndigo),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("نعم، تسجيل الامتحان", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedButton(
            onClick = {
                viewModel.setSkipExam(true)
                viewModel.goToStep(StartLessonStep.REVIEW)
            },
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("تخطي ومتابعة لإنهاء الحصة", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
        }
    }
}
