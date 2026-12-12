package com.example.ui.auth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.MidarLogoIcon

@Composable
fun SignUpWizardScreen(
    state: RegistrationWizardState,
    isLoading: Boolean,
    errorMessage: String?,
    onFullNameChange: (String) -> Unit,
    onPhoneChange: (String) -> Unit,
    onStageSelected: (String) -> Unit,
    onSubjectSelected: (String) -> Unit,
    onSelectAllPrimarySubjects: () -> Unit = {},
    onClearAllPrimarySubjects: () -> Unit = {},
    onCustomSubjectChange: (String) -> Unit,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onConfirmPasswordChange: (String) -> Unit,
    onNextStep: () -> Unit,
    onPreviousStep: () -> Unit,
    onGoToStep: (RegistrationStep) -> Unit,
    onBackToLogin: () -> Unit,
    onSubmitSignUp: () -> Unit
) {
    val palette = rememberRegistrationPalette()
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val scrollState = rememberScrollState()
    val currentStep = state.currentStep
    val progressTarget = currentStep.index.toFloat() / RegistrationStep.TOTAL_STEPS.toFloat()
    val animatedProgress by animateFloatAsState(
        targetValue = progressTarget,
        animationSpec = tween(250),
        label = "wizardProgress"
    )

    LaunchedEffect(currentStep) {
        scrollState.scrollTo(0)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        palette.backgroundTop,
                        palette.backgroundBottom
                    )
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Zone 1: Anchored Top Header & Progress Stepper
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = {
                            focusManager.clearFocus()
                            if (currentStep == RegistrationStep.PERSONAL_INFO) {
                                onBackToLogin()
                            } else {
                                onPreviousStep()
                            }
                        },
                        enabled = !isLoading,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("wizard_top_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع",
                            tint = palette.textPrimary
                        )
                    }

                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        MidarLogoIcon(size = 24.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "حساب مدرس جديد",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            ),
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.goldSoft,
                        border = BorderStroke(1.dp, palette.goldBorder)
                    ) {
                        Text(
                            text = "الخطوة ${currentStep.index} من ${RegistrationStep.TOTAL_STEPS}",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp
                            ),
                            color = palette.goldAccent,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("wizard_step_indicator")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .testTag("wizard_progress_bar"),
                    color = palette.goldAccent,
                    trackColor = palette.cardBorder,
                    strokeCap = StrokeCap.Round
                )

                AnimatedVisibility(
                    visible = !isImeVisible,
                    enter = fadeIn(tween(150)) + expandVertically(tween(150)),
                    exit = fadeOut(tween(120)) + shrinkVertically(tween(120))
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        WizardStepsStepperRow(
                            currentStep = currentStep,
                            palette = palette
                        )
                    }
                }
            }

            // Zone 2: Single Scrollable Middle Viewport Occupying All Remaining Height
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("wizard_scroll_viewport")
            ) {
                val viewportMinHeight = maxHeight
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .heightIn(min = viewportMinHeight)
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = if (isImeVisible) Arrangement.Top else Arrangement.Center
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 560.dp)
                            .testTag("wizard_content_card"),
                        shape = RoundedCornerShape(24.dp),
                        color = palette.cardSurface,
                        border = BorderStroke(1.dp, palette.cardBorder),
                        shadowElevation = if (palette.isDark) 0.dp else 4.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            if (!errorMessage.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = palette.errorBg,
                                    border = BorderStroke(1.dp, palette.errorBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 14.dp)
                                        .testTag("signup_error_banner")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.ErrorOutline,
                                            contentDescription = null,
                                            tint = palette.errorText,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = errorMessage,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 12.sp
                                            ),
                                            color = palette.errorText,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }

                            AnimatedContent(
                                targetState = currentStep,
                                transitionSpec = {
                                    val movingForward = targetState.ordinal >= initialState.ordinal
                                    val contentTransition = if (movingForward) {
                                        (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { -it / 5 })
                                            .togetherWith(fadeOut(tween(160)) + slideOutHorizontally(tween(160)) { it / 5 })
                                    } else {
                                        (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { it / 5 })
                                            .togetherWith(fadeOut(tween(160)) + slideOutHorizontally(tween(160)) { -it / 5 })
                                    }
                                    contentTransition.using(SizeTransform(clip = false))
                                },
                                label = "registrationWizardStepTransition"
                            ) { step ->
                                when (step) {
                                    RegistrationStep.PERSONAL_INFO -> PersonalInfoStep(
                                        state = state,
                                        palette = palette,
                                        onFullNameChange = onFullNameChange,
                                        onPhoneChange = onPhoneChange,
                                        onSubmitStep = {
                                            focusManager.clearFocus()
                                            onNextStep()
                                        }
                                    )

                                    RegistrationStep.EDUCATIONAL_STAGE -> EducationalStageStep(
                                        state = state,
                                        palette = palette,
                                        onStageSelected = onStageSelected
                                    )

                                    RegistrationStep.SUBJECT_SELECTION -> SubjectSelectionStep(
                                        state = state,
                                        palette = palette,
                                        onSubjectSelected = onSubjectSelected,
                                        onSelectAllPrimarySubjects = onSelectAllPrimarySubjects,
                                        onClearAllPrimarySubjects = onClearAllPrimarySubjects,
                                        onCustomSubjectChange = onCustomSubjectChange,
                                        onSubmitStep = {
                                            focusManager.clearFocus()
                                            onNextStep()
                                        }
                                    )

                                    RegistrationStep.CREDENTIALS -> CredentialsStep(
                                        state = state,
                                        palette = palette,
                                        onEmailChange = onEmailChange,
                                        onPasswordChange = onPasswordChange,
                                        onConfirmPasswordChange = onConfirmPasswordChange,
                                        onSubmitStep = {
                                            focusManager.clearFocus()
                                            onNextStep()
                                        }
                                    )

                                    RegistrationStep.REVIEW_AND_SUBMIT -> ReviewAndSubmitStep(
                                        state = state,
                                        palette = palette,
                                        onEditStep = onGoToStep
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Zone 3: Pinned Bottom Action Bar (Always Accessible Above Navigation Bar & IME)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wizard_bottom_action_bar"),
                color = palette.cardSurface.copy(alpha = 0.96f),
                shadowElevation = if (palette.isDark) 0.dp else 8.dp
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    HorizontalDivider(color = palette.cardBorder.copy(alpha = 0.7f))

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 560.dp)
                            .padding(
                                start = 20.dp,
                                end = 20.dp,
                                top = 8.dp,
                                bottom = if (isImeVisible) 8.dp else 4.dp
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (currentStep == RegistrationStep.REVIEW_AND_SUBMIT) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        focusManager.clearFocus()
                                        onPreviousStep()
                                    },
                                    enabled = !isLoading,
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.dp, palette.cardBorder),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.textSecondary),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(0.35f)
                                        .height(52.dp)
                                        .testTag("wizard_back_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "السابق",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }

                                Button(
                                    onClick = {
                                        focusManager.clearFocus()
                                        onSubmitSignUp()
                                    },
                                    enabled = !isLoading,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.navyPrimary,
                                        contentColor = palette.navyOnPrimary
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(0.65f)
                                        .height(52.dp)
                                        .testTag("signup_submit_button")
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            color = palette.navyOnPrimary,
                                            strokeWidth = 2.5.dp
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "جاري الإنشاء...",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Outlined.PersonAdd,
                                            contentDescription = null,
                                            modifier = Modifier.size(19.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "إنشاء حساب مدار",
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.sp
                                            ),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (currentStep != RegistrationStep.PERSONAL_INFO) {
                                    OutlinedButton(
                                        onClick = {
                                            focusManager.clearFocus()
                                            onPreviousStep()
                                        },
                                        enabled = !isLoading,
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.dp, palette.cardBorder),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.textSecondary),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .weight(0.36f)
                                            .height(50.dp)
                                            .testTag("wizard_back_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = null,
                                            modifier = Modifier.size(17.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "السابق",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }

                                Button(
                                    onClick = {
                                        focusManager.clearFocus()
                                        onNextStep()
                                    },
                                    enabled = !isLoading,
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.navyPrimary,
                                        contentColor = palette.navyOnPrimary
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(if (currentStep == RegistrationStep.PERSONAL_INFO) 1f else 0.64f)
                                        .height(50.dp)
                                        .testTag("wizard_next_button")
                                ) {
                                    Text(
                                        text = "التالي",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp
                                        ),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = !isImeVisible,
                            enter = fadeIn(tween(150)) + expandVertically(tween(150)),
                            exit = fadeOut(tween(120)) + shrinkVertically(tween(120))
                        ) {
                            TextButton(
                                onClick = onBackToLogin,
                                enabled = !isLoading,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .testTag("wizard_switch_to_login_button")
                            ) {
                                Text(
                                    text = "لديك حساب بالفعل؟ تسجيل الدخول",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    ),
                                    color = palette.accentBlue,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WizardStepsStepperRow(
    currentStep: RegistrationStep,
    palette: RegistrationPalette
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        RegistrationStep.ALL.forEach { step ->
            val isCompleted = step.ordinal < currentStep.ordinal
            val isCurrent = step == currentStep
            val shortLabel = when (step) {
                RegistrationStep.PERSONAL_INFO -> "البيانات"
                RegistrationStep.EDUCATIONAL_STAGE -> "المرحلة"
                RegistrationStep.SUBJECT_SELECTION -> "المادة"
                RegistrationStep.CREDENTIALS -> "الدخول"
                RegistrationStep.REVIEW_AND_SUBMIT -> "المراجعة"
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                isCompleted -> palette.emerald
                                isCurrent -> palette.navyPrimary
                                else -> palette.elevatedSurface
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isCompleted) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = androidx.compose.ui.graphics.Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    } else {
                        Text(
                            text = step.index.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp
                            ),
                            color = if (isCurrent) palette.navyOnPrimary else palette.textMuted
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = shortLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = when {
                        isCurrent -> palette.textPrimary
                        isCompleted -> palette.emerald
                        else -> palette.textMuted
                    },
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
