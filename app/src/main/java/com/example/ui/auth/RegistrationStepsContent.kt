package com.example.ui.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.EducationalStageOption
import com.example.core.model.EducationalStages
import com.example.core.model.StageSubjectCatalog
import com.example.core.model.SubjectOption

@Composable
internal fun WizardStepTitleBlock(
    title: String,
    subtitle: String,
    palette: RegistrationPalette
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 21.sp
            ),
            color = palette.textPrimary,
            modifier = Modifier.testTag("wizard_step_title")
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.sp,
                lineHeight = 20.sp
            ),
            color = palette.textSecondary
        )
    }
}

@Composable
internal fun PersonalInfoStep(
    state: RegistrationWizardState,
    palette: RegistrationPalette,
    onFullNameChange: (String) -> Unit,
    onPhoneChange: (String) -> Unit,
    onSubmitStep: () -> Unit
) {
    val phonePreview = remember(state.phone) {
        RegistrationValidators.validateAndNormalizeEgyptianPhone(state.phone)
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        WizardStepTitleBlock(
            title = "خلينا نتعرف عليك",
            subtitle = "أدخل بياناتك الأساسية للبدء في استخدام مدار.",
            palette = palette
        )

        Column {
            WizardFieldLabel(
                label = "الاسم الكامل",
                icon = Icons.Outlined.Person,
                palette = palette
            )
            Spacer(modifier = Modifier.height(8.dp))
            WizardInputField(
                value = state.fullName,
                onValueChange = onFullNameChange,
                placeholder = "مثال: أ. محمود أحمد",
                palette = palette,
                inputTestTag = "signup_fullname_input",
                errorText = state.fullNameError,
                errorTestTag = "signup_fullname_error",
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Next
                )
            )
        }

        Column {
            WizardFieldLabel(
                label = "رقم الهاتف المحمول",
                icon = Icons.Outlined.Phone,
                palette = palette
            )
            Spacer(modifier = Modifier.height(8.dp))
            WizardInputField(
                value = state.phone,
                onValueChange = onPhoneChange,
                placeholder = "01xxxxxxxxx",
                palette = palette,
                inputTestTag = "signup_phone_input",
                errorText = state.phoneError,
                errorTestTag = "signup_phone_error",
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { onSubmitStep() })
            )

            AnimatedVisibility(visible = phonePreview.isValid) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = palette.emeraldSoft,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = palette.emerald,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "رقم مصري صحيح (${phonePreview.normalizedPhone})",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp
                            ),
                            color = palette.emerald,
                            modifier = Modifier.testTag("signup_phone_normalized_preview")
                        )
                    }
                }
            }

            if (state.phoneError == null && !phonePreview.isValid) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "يدعم الأرقام المصرية (010 / 011 / 012 / 015) بالأرقام العربية أو الإنجليزية",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = palette.textMuted
                )
            }
        }
    }
}

@Composable
internal fun EducationalStageStep(
    state: RegistrationWizardState,
    palette: RegistrationPalette,
    onStageSelected: (String) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        WizardStepTitleBlock(
            title = "ما المرحلة التعليمية التي تدرسها؟",
            subtitle = "سيتم تجهيز الصفوف والمواد الدراسية المناسبة لمرحلتك تلقائياً.",
            palette = palette
        )

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StageSubjectCatalog.STAGE_OPTIONS.forEach { option ->
                val accent = when (option.id) {
                    EducationalStages.PRIMARY -> Color(0xFF2563EB)
                    EducationalStages.PREPARATORY -> palette.emerald
                    else -> palette.goldAccent
                }
                WizardStageOptionCard(
                    option = option,
                    accentColor = accent,
                    isSelected = state.educationalStage == option.id,
                    palette = palette,
                    onClick = { onStageSelected(option.id) }
                )
            }
        }

        if (state.stageError != null) {
            Text(
                text = state.stageError,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = palette.errorText,
                modifier = Modifier.testTag("signup_stage_error")
            )
        }
    }
}

@Composable
private fun WizardStageOptionCard(
    option: EducationalStageOption,
    accentColor: Color,
    isSelected: Boolean,
    palette: RegistrationPalette,
    onClick: () -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (isSelected) 1.01f else 1f,
        animationSpec = tween(180),
        label = "stageCardScale"
    )
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) accentColor.copy(alpha = if (palette.isDark) 0.18f else 0.08f) else palette.elevatedSurface,
        animationSpec = tween(180),
        label = "stageCardBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) accentColor else palette.elevatedBorder,
        animationSpec = tween(180),
        label = "stageCardBorder"
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .heightIn(min = 76.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("stage_card_${option.id}"),
        shape = RoundedCornerShape(18.dp),
        color = bgColor,
        border = BorderStroke(if (isSelected) 2.dp else 1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = accentColor.copy(alpha = if (palette.isDark) 0.24f else 0.12f),
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.School,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column {
                    Text(
                        text = option.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        ),
                        color = palette.textPrimary
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = option.description,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = palette.textSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) accentColor else Color.Transparent)
                    .border(
                        width = 2.dp,
                        color = if (isSelected) accentColor else palette.textMuted.copy(alpha = 0.5f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun SubjectSelectionStep(
    state: RegistrationWizardState,
    palette: RegistrationPalette,
    onSubjectSelected: (String) -> Unit,
    onSelectAllPrimarySubjects: () -> Unit = {},
    onClearAllPrimarySubjects: () -> Unit = {},
    onCustomSubjectChange: (String) -> Unit,
    onSubmitStep: () -> Unit
) {
    val subjects = remember(state.educationalStage) {
        StageSubjectCatalog.getSubjectsForStage(state.educationalStage, includeOtherOption = true)
    }
    val catalogSubjectsCount = remember(state.educationalStage) {
        StageSubjectCatalog.getCatalogSubjectIds(state.educationalStage).size
    }
    val stageTitle = StageSubjectCatalog.getStageOption(state.educationalStage)?.title ?: "المرحلة المختارة"
    val isMultiSelect = state.isMultiSubjectStage
    val selectedIds = state.effectiveSelectedSubjectIds
    val selectedCount = selectedIds.size
    val rows = remember(subjects) { subjects.chunked(2) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        WizardStepTitleBlock(
            title = if (isMultiSelect) "ما المواد التي تقوم بتدريسها؟" else "ما المادة التي تقوم بتدريسها؟",
            subtitle = if (isMultiSelect) {
                "يمكنك اختيار مادة واحدة أو أكثر، أو تحديد كل مواد المرحلة الابتدائية."
            } else {
                "اختر المادة المناسبة لتخصصك حتى نجهز لك تجربة مدار."
            },
            palette = palette
        )

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = palette.goldSoft,
            border = BorderStroke(1.dp, palette.goldBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.MenuBook,
                    contentDescription = null,
                    tint = palette.goldAccent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isMultiSelect) {
                        "المواد المتاحة لـ $stageTitle (متعدد الاختيار)"
                    } else {
                        "المواد المتاحة لـ $stageTitle"
                    },
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    ),
                    color = palette.goldAccent
                )
            }
        }

        if (isMultiSelect) {
            val allSelected = state.isAllPrimarySubjectsSelected
            val selectAllBg by animateColorAsState(
                targetValue = if (allSelected) {
                    palette.navyPrimary.copy(alpha = if (palette.isDark) 0.28f else 0.08f)
                } else {
                    palette.elevatedSurface
                },
                animationSpec = tween(160),
                label = "selectAllBg"
            )
            val selectAllBorder by animateColorAsState(
                targetValue = if (allSelected) palette.navyPrimary else palette.goldBorder,
                animationSpec = tween(160),
                label = "selectAllBorder"
            )

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onSelectAllPrimarySubjects)
                    .testTag("primary_select_all_subjects_card"),
                shape = RoundedCornerShape(16.dp),
                color = selectAllBg,
                border = BorderStroke(if (allSelected) 2.dp else 1.2.dp, selectAllBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "اختيار كل مواد المرحلة الابتدائية",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            ),
                            color = palette.textPrimary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "تحديد المواد الأساسية ($catalogSubjectsCount مواد) بضغطة واحدة",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                            color = palette.textSecondary
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (allSelected) palette.navyPrimary else Color.Transparent)
                            .border(
                                width = 2.dp,
                                color = if (allSelected) palette.navyPrimary else palette.textMuted.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(7.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (allSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = palette.navyOnPrimary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { subject ->
                        WizardSubjectCard(
                            option = subject,
                            isSelected = subject.id in selectedIds,
                            isMultiSelect = isMultiSelect,
                            palette = palette,
                            onClick = { onSubjectSelected(subject.id) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        if (isMultiSelect && selectedCount > 0) {
            val summaryText = if (state.isAllPrimarySubjectsSelected) {
                val customExtra = if (state.isCustomSubjectSelected) " + مادة أخرى" else ""
                "تم اختيار ${StageSubjectCatalog.ALL_PRIMARY_SUBJECTS_LABEL} ($catalogSubjectsCount مواد)$customExtra"
            } else {
                val unit = when (selectedCount) {
                    1 -> "مادة واحدة"
                    2 -> "مادتين"
                    in 3..10 -> "$selectedCount مواد"
                    else -> "$selectedCount مادة"
                }
                "تم اختيار $unit"
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.emeraldSoft,
                border = BorderStroke(1.dp, palette.emerald.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("primary_selected_subjects_summary")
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
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = palette.emerald,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = summaryText,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            ),
                            color = palette.emerald
                        )
                    }

                    TextButton(
                        onClick = onClearAllPrimarySubjects,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("primary_clear_subjects_button")
                    ) {
                        Text(
                            text = "مسح الكل",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp
                            ),
                            color = palette.textSecondary
                        )
                    }
                }
            }
        }

        if (state.subjectError != null) {
            Text(
                text = state.subjectError,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = palette.errorText,
                modifier = Modifier.testTag("signup_subject_error")
            )
        }

        AnimatedVisibility(
            visible = state.isCustomSubjectSelected,
            enter = fadeIn(tween(180)) + expandVertically(tween(180)),
            exit = fadeOut(tween(150)) + shrinkVertically(tween(150))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                WizardFieldLabel(
                    label = "اسم المادة الدراسية",
                    icon = Icons.Outlined.Edit,
                    palette = palette
                )
                Spacer(modifier = Modifier.height(8.dp))
                WizardInputField(
                    value = state.customSubject,
                    onValueChange = onCustomSubjectChange,
                    placeholder = "اكتب اسم المادة (مثال: القرآن الكريم أو الخط العربي)",
                    palette = palette,
                    inputTestTag = "signup_custom_subject_input",
                    errorText = state.customSubjectError,
                    errorTestTag = "signup_custom_subject_error",
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { onSubmitStep() })
                )
            }
        }
    }
}

@Composable
private fun WizardSubjectCard(
    option: SubjectOption,
    isSelected: Boolean,
    isMultiSelect: Boolean,
    palette: RegistrationPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeAccent = if (option.isCustomOption) palette.goldAccent else palette.accentBlue
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) {
            activeAccent.copy(alpha = if (palette.isDark) 0.2f else 0.09f)
        } else {
            palette.elevatedSurface
        },
        animationSpec = tween(160),
        label = "subjectBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) activeAccent else palette.elevatedBorder,
        animationSpec = tween(160),
        label = "subjectBorder"
    )

    Surface(
        modifier = modifier
            .heightIn(min = 68.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag("subject_card_${option.id}"),
        shape = RoundedCornerShape(16.dp),
        color = bgColor,
        border = BorderStroke(if (isSelected) 2.dp else 1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = activeAccent.copy(alpha = if (palette.isDark) 0.22f else 0.12f),
                modifier = Modifier.size(32.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = option.iconType.toVectorIcon(),
                        contentDescription = null,
                        tint = activeAccent,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = option.name,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp
                    ),
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!option.subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = option.subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isMultiSelect || isSelected) {
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(if (isMultiSelect) RoundedCornerShape(6.dp) else CircleShape)
                        .background(if (isSelected) activeAccent else Color.Transparent)
                        .border(
                            width = 1.6.dp,
                            color = if (isSelected) activeAccent else palette.textMuted.copy(alpha = 0.45f),
                            shape = if (isMultiSelect) RoundedCornerShape(6.dp) else CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CredentialsStep(
    state: RegistrationWizardState,
    palette: RegistrationPalette,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onConfirmPasswordChange: (String) -> Unit,
    onSubmitStep: () -> Unit
) {
    var isPasswordVisible by remember { mutableStateOf(false) }
    var isConfirmPasswordVisible by remember { mutableStateOf(false) }
    val reqs = state.passwordRequirements

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        WizardStepTitleBlock(
            title = "أمّن حسابك",
            subtitle = "أدخل بريدك الإلكتروني وكلمة مرور قوية لحماية حسابك وبيانات طلابك.",
            palette = palette
        )

        Column {
            WizardFieldLabel(
                label = "البريد الإلكتروني",
                icon = Icons.Outlined.Email,
                palette = palette
            )
            Spacer(modifier = Modifier.height(8.dp))
            WizardInputField(
                value = state.email,
                onValueChange = onEmailChange,
                placeholder = "teacher@example.com",
                palette = palette,
                inputTestTag = "signup_email_input",
                errorText = state.emailError,
                errorTestTag = "signup_email_error",
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    imeAction = ImeAction.Next
                )
            )
        }

        Column {
            WizardFieldLabel(
                label = "كلمة المرور",
                icon = Icons.Outlined.Lock,
                palette = palette
            )
            Spacer(modifier = Modifier.height(8.dp))
            WizardInputField(
                value = state.password,
                onValueChange = onPasswordChange,
                placeholder = "أدخل كلمة مرور قوية",
                palette = palette,
                inputTestTag = "signup_password_input",
                errorText = state.passwordError,
                errorTestTag = "signup_password_error",
                trailingIcon = {
                    IconButton(
                        onClick = { isPasswordVisible = !isPasswordVisible },
                        modifier = Modifier.testTag("signup_password_toggle")
                    ) {
                        Icon(
                            imageVector = if (isPasswordVisible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                            contentDescription = if (isPasswordVisible) "إخفاء كلمة المرور" else "إظهار كلمة المرور",
                            tint = palette.textMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                },
                visualTransformation = if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next
                )
            )

            Spacer(modifier = Modifier.height(10.dp))

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.elevatedSurface,
                border = BorderStroke(1.dp, palette.elevatedBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "شروط أمان كلمة المرور:",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.textSecondary
                    )
                    WizardPasswordRuleRow("8 أحرف أو أرقام على الأقل", reqs.hasMinLength, palette)
                    WizardPasswordRuleRow("حرف إنجليزي كبير (A–Z)", reqs.hasUppercase, palette)
                    WizardPasswordRuleRow("حرف إنجليزي صغير (a–z)", reqs.hasLowercase, palette)
                    WizardPasswordRuleRow("رقم واحد على الأقل (0–9)", reqs.hasDigit, palette)
                    WizardPasswordRuleRow("رمز خاص واحد على الأقل (!@#$%)", reqs.hasSpecialChar, palette)
                }
            }
        }

        Column {
            WizardFieldLabel(
                label = "تأكيد كلمة المرور",
                icon = Icons.Outlined.Lock,
                palette = palette
            )
            Spacer(modifier = Modifier.height(8.dp))
            WizardInputField(
                value = state.confirmPassword,
                onValueChange = onConfirmPasswordChange,
                placeholder = "أعد كتابة كلمة المرور",
                palette = palette,
                inputTestTag = "signup_confirm_password_input",
                errorText = state.confirmPasswordError,
                errorTestTag = "signup_confirm_password_error",
                trailingIcon = {
                    IconButton(
                        onClick = { isConfirmPasswordVisible = !isConfirmPasswordVisible },
                        modifier = Modifier.testTag("signup_confirm_password_toggle")
                    ) {
                        Icon(
                            imageVector = if (isConfirmPasswordVisible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                            contentDescription = if (isConfirmPasswordVisible) "إخفاء تأكيد كلمة المرور" else "إظهار تأكيد كلمة المرور",
                            tint = palette.textMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                },
                visualTransformation = if (isConfirmPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { onSubmitStep() })
            )

            if (state.confirmPassword.isNotEmpty() && state.confirmPasswordError == null) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (state.isPasswordMatching) Icons.Default.CheckCircle else Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = if (state.isPasswordMatching) palette.emerald else palette.errorText,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (state.isPasswordMatching) "كلمتا المرور متطابقتان" else "كلمتا المرور غير متطابقتين",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = if (state.isPasswordMatching) palette.emerald else palette.errorText
                    )
                }
            }
        }
    }
}

@Composable
private fun WizardPasswordRuleRow(
    text: String,
    met: Boolean,
    palette: RegistrationPalette
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(
            imageVector = if (met) Icons.Default.CheckCircle else Icons.Outlined.CheckCircleOutline,
            contentDescription = null,
            tint = if (met) palette.emerald else palette.textMuted,
            modifier = Modifier.size(15.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
                fontWeight = if (met) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (met) palette.emerald else palette.textSecondary
        )
    }
}

@Composable
internal fun ReviewAndSubmitStep(
    state: RegistrationWizardState,
    palette: RegistrationPalette,
    onEditStep: (RegistrationStep) -> Unit
) {
    val stageTitle = StageSubjectCatalog.getStageOption(state.educationalStage)?.title ?: state.educationalStage
    val normalizedPhone = state.normalizedPhone.ifBlank { state.phone.trim() }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        WizardStepTitleBlock(
            title = "راجع بياناتك قبل الانضمام",
            subtitle = "تأكد من صحة معلوماتك أدناه، ويمكنك تعديل أي جزء قبل إنشاء الحساب.",
            palette = palette
        )

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = palette.elevatedSurface,
            border = BorderStroke(1.dp, palette.elevatedBorder),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("review_summary_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                ReviewInfoRow(
                    label = "الاسم الكامل",
                    value = state.fullName.trim(),
                    icon = Icons.Outlined.Person,
                    palette = palette,
                    valueTag = "review_name_value",
                    editTag = "review_edit_personal_button",
                    onEdit = { onEditStep(RegistrationStep.PERSONAL_INFO) }
                )

                HorizontalDivider(color = palette.cardBorder.copy(alpha = 0.7f))

                ReviewInfoRow(
                    label = "رقم الهاتف",
                    value = normalizedPhone,
                    icon = Icons.Outlined.Phone,
                    palette = palette,
                    valueTag = "review_phone_value",
                    editTag = null,
                    onEdit = null,
                    isLtrValue = true
                )

                HorizontalDivider(color = palette.cardBorder.copy(alpha = 0.7f))

                ReviewInfoRow(
                    label = "المرحلة التعليمية",
                    value = stageTitle,
                    icon = Icons.Outlined.School,
                    palette = palette,
                    valueTag = "review_stage_value",
                    editTag = "review_edit_stage_button",
                    onEdit = { onEditStep(RegistrationStep.EDUCATIONAL_STAGE) }
                )

                HorizontalDivider(color = palette.cardBorder.copy(alpha = 0.7f))

                val resolvedSubjects = state.resolvedSubjects
                val isMultiSubjects = resolvedSubjects.size > 1 || state.isAllPrimarySubjectsSelected
                if (isMultiSubjects) {
                    ReviewMultiSubjectsRow(
                        subjects = resolvedSubjects,
                        isAllPrimarySelected = state.isAllPrimarySubjectsSelected,
                        palette = palette,
                        onEdit = { onEditStep(RegistrationStep.SUBJECT_SELECTION) }
                    )
                } else {
                    ReviewInfoRow(
                        label = "المادة الدراسية",
                        value = state.resolvedSubject,
                        icon = Icons.AutoMirrored.Filled.MenuBook,
                        palette = palette,
                        valueTag = "review_subject_value",
                        editTag = "review_edit_subject_button",
                        onEdit = { onEditStep(RegistrationStep.SUBJECT_SELECTION) }
                    )
                }

                HorizontalDivider(color = palette.cardBorder.copy(alpha = 0.7f))

                ReviewInfoRow(
                    label = "البريد الإلكتروني",
                    value = state.email.trim(),
                    icon = Icons.Outlined.Email,
                    palette = palette,
                    valueTag = "review_email_value",
                    editTag = "review_edit_credentials_button",
                    onEdit = { onEditStep(RegistrationStep.CREDENTIALS) },
                    isLtrValue = true
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.accentBlueSoft,
            border = BorderStroke(1.dp, palette.accentBlue.copy(alpha = 0.25f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("review_notice_banner")
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Shield,
                    contentDescription = null,
                    tint = palette.accentBlue,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "بعد إنشاء الحساب، قد يُطلب تأكيد البريد الإلكتروني، وسيدخل الحساب قيد المراجعة الإدارية قبل التفعيل.",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    ),
                    color = palette.textSecondary
                )
            }
        }
    }
}

@Composable
private fun ReviewInfoRow(
    label: String,
    value: String,
    icon: ImageVector,
    palette: RegistrationPalette,
    valueTag: String,
    editTag: String?,
    onEdit: (() -> Unit)?,
    isLtrValue: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = palette.accentBlue.copy(alpha = if (palette.isDark) 0.2f else 0.1f),
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = palette.accentBlue,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = palette.textMuted
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        textDirection = if (isLtrValue) TextDirection.Ltr else TextDirection.Content
                    ),
                    color = palette.textPrimary,
                    modifier = Modifier.testTag(valueTag)
                )
            }
        }

        if (onEdit != null && editTag != null) {
            TextButton(
                onClick = onEdit,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.testTag(editTag)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "تعديل $label",
                    tint = palette.goldAccent,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = "تعديل",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    ),
                    color = palette.goldAccent,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewMultiSubjectsRow(
    subjects: List<String>,
    isAllPrimarySelected: Boolean,
    palette: RegistrationPalette,
    onEdit: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = palette.accentBlue.copy(alpha = if (palette.isDark) 0.2f else 0.1f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.MenuBook,
                            contentDescription = null,
                            tint = palette.accentBlue,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "المواد الدراسية (${subjects.size})",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = palette.textMuted
                    )
                    if (isAllPrimarySelected) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = palette.goldSoft,
                            border = BorderStroke(1.dp, palette.goldBorder),
                            modifier = Modifier.testTag("review_all_primary_badge")
                        ) {
                            Text(
                                text = StageSubjectCatalog.ALL_PRIMARY_SUBJECTS_LABEL,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp
                                ),
                                color = palette.goldAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            TextButton(
                onClick = onEdit,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier.testTag("review_edit_subject_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "تعديل المواد الدراسية",
                    tint = palette.goldAccent,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = "تعديل",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    ),
                    color = palette.goldAccent,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 44.dp)
                .testTag("review_subject_value"),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            subjects.forEach { subjectName ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = palette.accentBlueSoft,
                    border = BorderStroke(1.dp, palette.accentBlue.copy(alpha = 0.25f))
                ) {
                    Text(
                        text = subjectName,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.5.sp
                        ),
                        color = palette.textPrimary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}
