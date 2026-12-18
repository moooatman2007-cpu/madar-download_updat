package com.example.ui.groups

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.model.ArabicDateTimeFormatter
import com.example.core.model.EducationalStages
import com.example.core.model.GroupDayMapper
import com.example.core.model.LessonCalendarEngine
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningDark
import com.example.ui.theme.Dimens
import com.example.ui.theme.EmeraldGreen
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditGroupDialog(
    uiState: GroupsUiState,
    viewModel: GroupsViewModel
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { if (!uiState.isSaving) viewModel.closeDialog() },
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        modifier = Modifier.testTag("add_edit_group_bottom_sheet")
    ) {
        AddEditGroupFormContent(
            uiState = uiState,
            onClose = { if (!uiState.isSaving) viewModel.closeDialog() },
            onNameChange = viewModel::onFormNameChange,
            onStageChange = viewModel::onFormStageChange,
            onGradeChange = viewModel::onFormGradeChange,
            onLocationChange = viewModel::onFormLocationChange,
            onDayToggle = viewModel::onFormDayToggle,
            onStartTimeChange = viewModel::onFormStartTimeChange,
            onEndTimeChange = viewModel::onFormEndTimeChange,
            onDurationPreset = viewModel::onFormDurationPreset,
            onCapacityChange = viewModel::onFormCapacityChange,
            onActiveChange = viewModel::onFormActiveChange,
            onViewGroup = { groupId ->
                viewModel.closeDialog()
                viewModel.openGroupDetails(groupId)
            },
            onSave = viewModel::saveGroup
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupTimeWheelBottomSheet(
    initialTime: String,
    onTimeSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val view = LocalView.current

    val parsed = remember(initialTime) {
        LessonCalendarEngine.normalizeTime(initialTime) ?: java.time.LocalTime.of(13, 0)
    }

    var selectedHour12 by remember {
        mutableStateOf(
            when (val h = parsed.hour % 12) {
                0 -> 12
                else -> h
            }
        )
    }
    var selectedMinute by remember {
        mutableStateOf((parsed.minute / 5) * 5)
    }
    var selectedAmPm by remember {
        mutableStateOf(if (parsed.hour < 12) "ص" else "م")
    }

    val minutesList = remember { (0..55 step 5).toList() }
    val hoursList = remember { (1..12).toList() }
    val amPmList = listOf("ص", "م")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        modifier = Modifier.testTag("group_time_wheel_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "اختر الوقت",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TimePickerColumn(
                    title = "الساعة",
                    items = hoursList,
                    selectedItem = selectedHour12,
                    onItemSelected = {
                        selectedHour12 = it
                        runCatching { view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
                    },
                    itemFormatter = { String.format(Locale.US, "%d", it) }
                )

                TimePickerColumn(
                    title = "الدقيقة",
                    items = minutesList,
                    selectedItem = selectedMinute,
                    onItemSelected = {
                        selectedMinute = it
                        runCatching { view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
                    },
                    itemFormatter = { String.format(Locale.US, "%02d", it) }
                )

                TimePickerColumn(
                    title = "الفترة",
                    items = amPmList,
                    selectedItem = selectedAmPm,
                    onItemSelected = {
                        selectedAmPm = it
                        runCatching { view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
                    },
                    itemFormatter = { it }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = {
                        val h24 = if (selectedAmPm == "ص") {
                            if (selectedHour12 == 12) 0 else selectedHour12
                        } else {
                            if (selectedHour12 == 12) 12 else selectedHour12 + 12
                        }
                        val timeStr = String.format(Locale.US, "%02d:%02d", h24, selectedMinute)
                        onTimeSelected(timeStr)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("time_picker_confirm")
                ) {
                    Text("تأكيد", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                }
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("time_picker_cancel")
                ) {
                    Text("إلغاء", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun <T> TimePickerColumn(
    title: String,
    items: List<T>,
    selectedItem: T,
    onItemSelected: (T) -> Unit,
    itemFormatter: (T) -> String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(76.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp)
        ) {
            LazyColumn(
                contentPadding = PaddingValues(vertical = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(items.size) { index ->
                    val item = items[index]
                    val isSelected = item == selectedItem
                    Surface(
                        onClick = { onItemSelected(item) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        modifier = Modifier
                            .size(width = 60.dp, height = 36.dp)
                            .testTag("wheel_item_${itemFormatter(item)}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = itemFormatter(item),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                ),
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddEditGroupFormContent(
    uiState: GroupsUiState,
    onClose: () -> Unit,
    onNameChange: (String) -> Unit,
    onStageChange: (String?) -> Unit,
    onGradeChange: (String) -> Unit,
    onLocationChange: (String) -> Unit,
    onDayToggle: (String) -> Unit,
    onStartTimeChange: (String) -> Unit,
    onEndTimeChange: (String) -> Unit,
    onDurationPreset: (Int) -> Unit,
    onCapacityChange: (String) -> Unit,
    onActiveChange: (Boolean) -> Unit,
    onViewGroup: (String) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.red < 0.2f
    val warningColor = if (isDark) AmberWarningDark else AmberWarning

    var showStartWheel by remember { mutableStateOf(false) }
    var showEndWheel by remember { mutableStateOf(false) }

    if (showStartWheel) {
        GroupTimeWheelBottomSheet(
            initialTime = uiState.formStartTime,
            onTimeSelected = { onStartTimeChange(it) },
            onDismiss = { showStartWheel = false }
        )
    }

    if (showEndWheel) {
        GroupTimeWheelBottomSheet(
            initialTime = uiState.formEndTime,
            onTimeSelected = { onEndTimeChange(it) },
            onDismiss = { showEndWheel = false }
        )
    }

    val filteredGrades = remember(uiState.grades, uiState.formStage) {
        val stage = uiState.formStage
        if (stage.isNullOrBlank()) uiState.grades
        else uiState.grades.filter { EducationalStages.isGradeMatchingStage(it.name, stage) }
            .ifEmpty { uiState.grades }
    }

    val formattedStartTimeAr = remember(uiState.formStartTime) {
        ArabicDateTimeFormatter.formatTime12hAr(uiState.formStartTime)
    }
    val formattedEndTimeAr = remember(uiState.formEndTime) {
        ArabicDateTimeFormatter.formatTime12hAr(uiState.formEndTime)
    }
    val formattedTimePreview = remember(uiState.formStartTime, uiState.formEndTime) {
        ArabicDateTimeFormatter.formatTimeRangeAr(uiState.formStartTime, uiState.formEndTime)
    }

    val isFormValid = uiState.formName.isNotBlank() &&
        uiState.formGradeId.isNotBlank() &&
        uiState.formDays.isNotEmpty() &&
        uiState.formStartTime.isNotBlank() &&
        uiState.formEndTime.isNotBlank()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = Dimens.Spacing20)
            .padding(bottom = Dimens.Spacing20)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (uiState.editingGroup == null) "إضافة مجموعة جديدة" else "تعديل بيانات المجموعة",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "نظّم بيانات المجموعة ومواعيدها الأسبوعية بوضوح.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "إغلاق",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (uiState.formError != null) {
                item(key = "form_error") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = uiState.formError,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
            }

            // Section 1: Basic Info
            item(key = "section_basic") {
                FormSectionCard(
                    number = "1",
                    title = "البيانات الأساسية"
                ) {
                    OutlinedTextField(
                        value = uiState.formName,
                        onValueChange = onNameChange,
                        label = { Text("اسم المجموعة *") },
                        placeholder = { Text("مثال: مجموعة التفوق - السبت") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        isError = uiState.formName.isBlank() && uiState.formError != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("group_name_field")
                    )

                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val stackSelectors = maxWidth < 300.dp
                        val stageSelector: @Composable (Modifier) -> Unit = { selectorModifier ->
                            var isStageExpanded by remember { mutableStateOf(false) }
                            Box(modifier = selectorModifier) {
                                OutlinedTextField(
                                    value = uiState.formStage ?: "كل المراحل",
                                    onValueChange = {},
                                    label = { Text("المرحلة") },
                                    readOnly = true,
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    trailingIcon = {
                                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("group_stage_select")
                                )
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .clickable { isStageExpanded = true }
                                )
                                DropdownMenu(
                                    expanded = isStageExpanded,
                                    onDismissRequest = { isStageExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("كل المراحل") },
                                        onClick = {
                                            onStageChange(null)
                                            isStageExpanded = false
                                        }
                                    )
                                    EducationalStages.ALL_STAGES.forEach { stage ->
                                        DropdownMenuItem(
                                            text = { Text(stage) },
                                            onClick = {
                                                onStageChange(stage)
                                                isStageExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        val gradeSelector: @Composable (Modifier) -> Unit = { selectorModifier ->
                            var isGradeExpanded by remember { mutableStateOf(false) }
                            Box(modifier = selectorModifier) {
                                val selectedGradeName = uiState.grades.find { it.id == uiState.formGradeId }?.name
                                    ?: "اختر الصف"
                                OutlinedTextField(
                                    value = selectedGradeName,
                                    onValueChange = {},
                                    label = { Text("الصف الدراسي *") },
                                    readOnly = true,
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    trailingIcon = {
                                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("group_grade_select")
                                )
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .clickable { isGradeExpanded = true }
                                )
                                DropdownMenu(
                                    expanded = isGradeExpanded,
                                    onDismissRequest = { isGradeExpanded = false }
                                ) {
                                    if (filteredGrades.isEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text("لا توجد صفوف متاحة") },
                                            onClick = { isGradeExpanded = false },
                                            enabled = false
                                        )
                                    } else {
                                        filteredGrades.forEach { grade ->
                                            DropdownMenuItem(
                                                text = { Text(grade.name) },
                                                onClick = {
                                                    onGradeChange(grade.id)
                                                    isGradeExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (stackSelectors) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                stageSelector(Modifier.fillMaxWidth())
                                gradeSelector(Modifier.fillMaxWidth())
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                stageSelector(Modifier.weight(1f))
                                gradeSelector(Modifier.weight(1.4f))
                            }
                        }
                    }

                    OutlinedTextField(
                        value = uiState.formLocation,
                        onValueChange = onLocationChange,
                        label = { Text("المكان / القاعة (اختياري)") },
                        placeholder = { Text("مثال: سنتر النور - قاعة 2") },
                        leadingIcon = {
                            Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("location_field")
                    )
                }
            }

            // Section 2: Weekly Schedule
            item(key = "section_schedule") {
                FormSectionCard(
                    number = "2",
                    title = "المواعيد الأسبوعية"
                ) {
                    Text(
                        text = "اختر أيام انعقاد المجموعة (السبت ← الجمعة):",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GroupDayMapper.ARABIC_WEEKDAYS.forEach { day ->
                            val isSelected = uiState.formDays.any { selected ->
                                GroupDayMapper.toArabicDisplayOrNull(selected) == day || selected == day
                            }
                            Surface(
                                onClick = { onDayToggle(day) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier
                                    .height(44.dp)
                                    .testTag("day_toggle_$day")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp)
                                ) {
                                    Text(
                                        text = day,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = formattedStartTimeAr,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("من") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                trailingIcon = {
                                    Icon(Icons.Default.AccessTime, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("start_time_field")
                            )
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clickable { showStartWheel = true }
                            )
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = formattedEndTimeAr,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("إلى") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                trailingIcon = {
                                    Icon(Icons.Default.AccessTime, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("end_time_field")
                            )
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clickable { showEndWheel = true }
                            )
                        }
                    }

                    // Quick duration preset buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "مدة سريعة:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { onDurationPreset(60) },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(36.dp).testTag("preset_1h")
                        ) {
                            Text("ساعة", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = { onDurationPreset(90) },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(36.dp).testTag("preset_1h30m")
                        ) {
                            Text("ساعة ونص", style = MaterialTheme.typography.labelSmall)
                        }
                        OutlinedButton(
                            onClick = { onDurationPreset(120) },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(36.dp).testTag("preset_2h")
                        ) {
                            Text("ساعتين", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    if (formattedTimePreview.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AccessTime,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "الوقت المعروض: $formattedTimePreview",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (!uiState.formConflictHint.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = warningColor.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, warningColor.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("group_conflict_warning_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.WarningAmber,
                                        contentDescription = null,
                                        tint = warningColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = uiState.formConflictHint!!,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = warningColor,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (!uiState.formConflictGroupId.isNullOrBlank()) {
                                    TextButton(
                                        onClick = {
                                            uiState.formConflictGroupId?.let { onViewGroup(it) }
                                        },
                                        modifier = Modifier.align(Alignment.End)
                                    ) {
                                        Text(
                                            text = "عرض المجموعة المتعارفة",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = warningColor
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Section 3: Settings
            item(key = "section_settings") {
                FormSectionCard(
                    number = "3",
                    title = "الإعدادات"
                ) {
                    OutlinedTextField(
                        value = uiState.formCapacity,
                        onValueChange = onCapacityChange,
                        label = { Text("السعة القصوى (اختياري)") },
                        placeholder = { Text("20") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("capacity_field")
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "تفعيل المجموعة الدراسية",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "تظهر في جدول الحصص والحضور اليومي.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = uiState.formActive,
                                onCheckedChange = onActiveChange,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = EmeraldGreen
                                ),
                                modifier = Modifier.testTag("form_active_switch")
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Button(
            onClick = onSave,
            enabled = isFormValid && !uiState.isSaving,
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(vertical = 14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("save_group_submit")
        ) {
            if (uiState.isSaving) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp
                )
            } else {
                Text(
                    text = if (uiState.editingGroup == null) "إنشاء المجموعة" else "حفظ التعديلات",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

@Composable
private fun FormSectionCard(
    number: String,
    title: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = number,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            content()
        }
    }
}
