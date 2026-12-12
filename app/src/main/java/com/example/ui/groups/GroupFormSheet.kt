package com.example.ui.groups

import android.app.TimePickerDialog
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.model.ArabicDateTimeFormatter
import com.example.core.model.EducationalStages
import com.example.core.model.GroupDayMapper
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningDark
import com.example.ui.theme.Dimens
import com.example.ui.theme.EmeraldGreen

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
            onCapacityChange = viewModel::onFormCapacityChange,
            onActiveChange = viewModel::onFormActiveChange,
            onSave = viewModel::saveGroup
        )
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
    onCapacityChange: (String) -> Unit,
    onActiveChange: (Boolean) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.red < 0.2f
    val warningColor = if (isDark) AmberWarningDark else AmberWarning

    val context = LocalContext.current
    fun showTimePicker(initialValue: String, onTimeSelected: (String) -> Unit) {
        val parts = initialValue.split(":")
        val initialHour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 13
        val initialMinute = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        TimePickerDialog(
            context,
            { _, hourOfDay, minute ->
                onTimeSelected("${hourOfDay.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}")
            },
            initialHour,
            initialMinute,
            true
        ).show()
    }

    val filteredGrades = remember(uiState.grades, uiState.formStage) {
        val stage = uiState.formStage
        if (stage.isNullOrBlank()) uiState.grades
        else uiState.grades.filter { EducationalStages.isGradeMatchingStage(it.name, stage) }
            .ifEmpty { uiState.grades }
    }

    val formattedTimePreview = remember(uiState.formStartTime, uiState.formEndTime) {
        ArabicDateTimeFormatter.formatTimeRangeAr(uiState.formStartTime, uiState.formEndTime)
    }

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
                        label = { Text("اسم المجموعة") },
                        placeholder = { Text("مثال: مجموعة التفوق - السبت") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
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
                                    label = { Text("الصف الدراسي") },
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
                        text = "اختر أيام انعقاد المجموعة:",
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
                                modifier = Modifier.testTag("day_toggle_$day")
                            ) {
                                Text(
                                    text = day,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = uiState.formStartTime,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("من (24 ساعة)") },
                            placeholder = { Text("13:00") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { showTimePicker(uiState.formStartTime, onStartTimeChange) }
                                .testTag("start_time_field")
                        )
                        OutlinedTextField(
                            value = uiState.formEndTime,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("إلى (24 ساعة)") },
                            placeholder = { Text("14:30") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { showTimePicker(uiState.formEndTime, onEndTimeChange) }
                                .testTag("end_time_field")
                        )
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
                            shape = RoundedCornerShape(10.dp),
                            color = warningColor.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, warningColor.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = warningColor,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = uiState.formConflictHint,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = warningColor
                                )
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
            enabled = !uiState.isSaving,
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
