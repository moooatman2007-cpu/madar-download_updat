package com.example.ui.payments

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.EducationalStages
import com.example.core.model.Grade
import com.example.core.model.GradeMonthlyFee
import com.example.core.model.GradeMonthlyFeeSyncStatus
import com.example.ui.components.EducationalStagePickerField
import com.example.ui.components.filterGradesByStage
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningLight
import com.example.ui.theme.DangerRed
import com.example.ui.theme.DangerRedLight
import com.example.ui.theme.EmeraldGreen
import com.example.ui.theme.EmeraldGreenLight

@Composable
internal fun GradeMonthlyFeesScreen(
    periodTitle: String,
    availableStages: List<String>,
    grades: List<Grade>,
    gradeFees: Map<String, GradeMonthlyFee>,
    activeStudentCountsByGrade: Map<String, Int>,
    savingGradeId: String?,
    isBusy: Boolean,
    statusMessage: String?,
    errorMessage: String?,
    onRefreshFees: () -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSaveAndApplyGradeFee: (gradeId: String, amount: Double) -> Unit,
    onRetryGradeSync: (gradeId: String) -> Unit,
    onBack: () -> Unit
) {
    var selectedStage by remember { mutableStateOf<String?>(null) }
    val dirtyGrades = remember { mutableStateMapOf<String, Boolean>() }
    var showUnsavedDialog by remember { mutableStateOf(false) }

    val hasUnsavedEdits = dirtyGrades.values.any { it }

    fun requestNavigateBack() {
        if (hasUnsavedEdits) {
            showUnsavedDialog = true
        } else {
            onBack()
        }
    }

    LaunchedEffect(Unit) {
        onRefreshFees()
    }

    BackHandler {
        requestNavigateBack()
    }

    val filteredGrades = remember(grades, selectedStage) {
        filterGradesByStage(grades, selectedStage)
            .sortedWith(compareBy<Grade> { it.displayOrder }.thenBy { it.name })
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Top + WindowInsetsSides.Bottom
        )
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .testTag("grade_monthly_fees_screen")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = ::requestNavigateBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("grade_fees_back_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "إعداد اشتراكات الصفوف",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "تحديد وتطبيق الاشتراك الشهري لكل صف دراسي",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Period selector & Stage filter
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = onPreviousMonth,
                            enabled = !isBusy,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("grade_fees_prev_month_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "الشهر السابق")
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = periodTitle,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.testTag("grade_fees_period_title")
                            )
                            Text(
                                text = "الشهر المستهدف للتطبيق",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        IconButton(
                            onClick = onNextMonth,
                            enabled = !isBusy,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("grade_fees_next_month_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "الشهر التالي")
                        }
                    }
                }

                if (availableStages.isNotEmpty()) {
                    EducationalStagePickerField(
                        stages = availableStages,
                        selectedStage = selectedStage,
                        onSelectStage = { selectedStage = it },
                        allowAllOption = true,
                        allOptionLabel = "كل المراحل التعليمية",
                        label = "المرحلة التعليمية",
                        fieldTestTag = "sub_stage_picker"
                    )
                }
            }

            statusMessage?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = msg,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("grade_fees_status_msg")
                    )
                }
            }

            errorMessage?.let { err ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("grade_fees_error_msg")
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("grade_fees_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "grade_fees_guide") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                    ) {
                        Text(
                            text = "لكل صف سعر اشتراك مستقل. الحفظ يطبّق الاشتراك على طلاب الصف في الشهر المختار ($periodTitle) دون تغيير أي إيصال سابق.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                if (filteredGrades.isEmpty()) {
                    item(key = "grade_fees_empty") {
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.School,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(34.dp)
                                )
                                Text("لا توجد صفوف دراسية مسجلة", fontWeight = FontWeight.Bold)
                                Text(
                                    "أضف الصفوف الدراسية في حسابك أولاً لتحديد الاشتراك الشهري لكل صف.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    items(filteredGrades, key = { it.id }) { grade ->
                        val fee = gradeFees[grade.id]
                        val activeCount = activeStudentCountsByGrade[grade.id] ?: grade.studentCount
                        val stageLabel = remember(grade.name) {
                            EducationalStages.ALL_STAGES.firstOrNull {
                                EducationalStages.isGradeMatchingStage(grade.name, it)
                            }
                        }
                        GradeMonthlyFeeCard(
                            grade = grade,
                            stageLabel = stageLabel,
                            periodTitle = periodTitle,
                            fee = fee,
                            activeStudentsCount = activeCount,
                            isSaving = savingGradeId == grade.id,
                            isAnyBusy = isBusy || savingGradeId != null,
                            onDirtyChanged = { isDirty -> dirtyGrades[grade.id] = isDirty },
                            onSaveAndApply = { amount -> onSaveAndApplyGradeFee(grade.id, amount) },
                            onRetrySync = { onRetryGradeSync(grade.id) }
                        )
                    }
                }
            }
        }
    }

    if (showUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedDialog = false },
            modifier = Modifier.testTag("unsaved_grade_fees_dialog"),
            title = { Text("تعديلات غير محفوظة", fontWeight = FontWeight.Bold) },
            text = {
                Text("قمت بتعديل سعر اشتراك صف أو أكثر دون حفظه وتطبيقه بعد. هل تريد المغادرة وتجاهل التعديلات؟")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showUnsavedDialog = false
                        dirtyGrades.clear()
                        onBack()
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("discard_grade_fees_btn")
                ) {
                    Text("مغادرة وتجاهل التعديلات")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showUnsavedDialog = false },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("stay_on_grade_fees_btn")
                ) {
                    Text("البقاء للحفظ")
                }
            }
        )
    }
}

@Composable
private fun GradeMonthlyFeeCard(
    grade: Grade,
    stageLabel: String?,
    periodTitle: String,
    fee: GradeMonthlyFee?,
    activeStudentsCount: Int,
    isSaving: Boolean,
    isAnyBusy: Boolean,
    onDirtyChanged: (Boolean) -> Unit,
    onSaveAndApply: (Double) -> Unit,
    onRetrySync: () -> Unit
) {
    val savedText = remember(fee?.monthlyFee) {
        if (fee == null) "" else formatMoneyPlain(fee.monthlyFee)
    }
    var feeInput by remember(grade.id, fee?.monthlyFee) {
        mutableStateOf(savedText)
    }
    var validationError by remember(grade.id, fee?.monthlyFee) { mutableStateOf<String?>(null) }

    LaunchedEffect(feeInput, savedText) {
        val currentNormalized = feeInput.trim().replace(',', '.')
        val currentDouble = currentNormalized.toDoubleOrNull()
        val savedDouble = fee?.monthlyFee
        val isDirty = when {
            currentNormalized.isEmpty() && fee == null -> false
            currentNormalized.isEmpty() && fee != null -> true
            savedDouble == null -> currentNormalized.isNotEmpty()
            currentDouble == null -> true
            else -> kotlin.math.abs(currentDouble - savedDouble) > 0.0001
        }
        onDirtyChanged(isDirty)
    }

    DisposableEffect(grade.id) {
        onDispose { onDirtyChanged(false) }
    }

    val statusText: String
    val statusBg: Color
    val statusFg: Color
    when {
        fee == null -> {
            statusText = "غير محدد"
            statusBg = AmberWarningLight
            statusFg = AmberWarning
        }
        fee.monthlyFee <= 0.0 -> {
            statusText = "بدون اشتراك شهري (0)"
            statusBg = MaterialTheme.colorScheme.surfaceVariant
            statusFg = MaterialTheme.colorScheme.onSurfaceVariant
        }
        else -> {
            statusText = "محدد"
            statusBg = EmeraldGreenLight
            statusFg = EmeraldGreen
        }
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("grade_fee_card_${grade.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = grade.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = if (stageLabel != null) {
                        "المرحلة: $stageLabel • $activeStudentsCount طالب نشط"
                    } else {
                        "$activeStudentsCount طالب نشط"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(shape = RoundedCornerShape(999.dp), color = statusBg) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusFg,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (fee == null) {
                        "الاشتراك الحالي: غير محدد"
                    } else if (fee.monthlyFee <= 0.0) {
                        "الاشتراك الحالي: 0.00 ج.م (بدون اشتراك)"
                    } else {
                        "الاشتراك الحالي: ${formatMoneyPlain(fee.monthlyFee)} ج.م"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )

                if (fee != null) {
                    GradeFeeSyncChip(syncStatus = fee.syncStatus)
                }
            }

            if (fee?.syncStatus == GradeMonthlyFeeSyncStatus.FAILED) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = DangerRedLight
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = fee.lastError?.takeIf { it.isNotBlank() } ?: "فشلت المزامنة مع السيرفر",
                            style = MaterialTheme.typography.labelSmall,
                            color = DangerRed,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = onRetrySync,
                            enabled = !isAnyBusy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("retry_grade_fee_btn_${grade.id}")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("إعادة المحاولة")
                        }
                    }
                }
            }

            OutlinedTextField(
                value = feeInput,
                onValueChange = { next ->
                    feeInput = next
                    validationError = null
                },
                label = { Text("سعر الاشتراك الشهري (ج.م)") },
                placeholder = { Text("0 = بدون اشتراك") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                isError = validationError != null,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("grade_fee_input_${grade.id}")
            )

            Button(
                onClick = {
                    val normalized = feeInput.trim().replace(',', '.')
                    val parsed = normalized.toDoubleOrNull()
                    if (parsed == null || !parsed.isFinite() || parsed < 0.0) {
                        validationError = "أدخل رقمًا صحيحًا أكبر من أو يساوي 0"
                    } else {
                        validationError = null
                        onSaveAndApply(parsed)
                    }
                },
                enabled = !isAnyBusy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("grade_fee_save_btn_${grade.id}")
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "حفظ وتطبيق على $periodTitle",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            validationError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun GradeFeeSyncChip(syncStatus: GradeMonthlyFeeSyncStatus) {
    val (label, icon, bg, fg) = when (syncStatus) {
        GradeMonthlyFeeSyncStatus.SYNCED -> Quad("تمت المزامنة", Icons.Default.CloudDone, EmeraldGreenLight, EmeraldGreen)
        GradeMonthlyFeeSyncStatus.PENDING -> Quad("في انتظار المزامنة", Icons.Default.CloudQueue, AmberWarningLight, AmberWarning)
        GradeMonthlyFeeSyncStatus.FAILED -> Quad("فشل المزامنة", Icons.Default.CloudOff, DangerRedLight, DangerRed)
    }
    Surface(shape = RoundedCornerShape(999.dp), color = bg) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fg
            )
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
