package com.example.ui.auth

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
    val scrollState = rememberScrollState()
    val currentStep = state.currentStep
    val progressTarget = currentStep.index.toFloat() / RegistrationStep.TOTAL_STEPS.toFloat()
    val animatedProgress by animateFloatAsState(
        targetValue = progressTarget,
        animationSpec = tween(250),
        label = "wizardProgress"
    )

    androidx.compose.runtime.LaunchedEffect(currentStep) {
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
                .imePadding()
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top Bar with Back Arrow + Compact MADAR Identity + Step Counter
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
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
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        MidarLogoIcon(size = 28.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "حساب مدرس جديد",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            ),
                            color = palette.textPrimary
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
                                fontSize = 12.sp
                            ),
                            color = palette.goldAccent,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("wizard_step_indicator")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Progress Indicator + Step Stepper Dots
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .testTag("wizard_progress_bar"),
                    color = palette.goldAccent,
                    trackColor = palette.cardBorder,
                    strokeCap = StrokeCap.Round
                )

                Spacer(modifier = Modifier.height(12.dp))

                WizardStepsStepperRow(
                    currentStep = currentStep,
                    palette = palette
                )

                Spacer(modifier = Modifier.height(18.dp))

                // Main Elevated Card Containing the Active Step
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(26.dp),
                    color = palette.cardSurface,
                    border = BorderStroke(1.dp, palette.cardBorder),
                    shadowElevation = if (palette.isDark) 0.dp else 4.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 22.dp)
                    ) {
                        if (!errorMessage.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = palette.errorBg,
                                border = BorderStroke(1.dp, palette.errorBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 16.dp)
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
                                if (movingForward) {
                                    (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { -it / 5 })
                                        .togetherWith(fadeOut(tween(160)) + slideOutHorizontally(tween(160)) { it / 5 })
                                } else {
                                    (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { it / 5 })
                                        .togetherWith(fadeOut(tween(160)) + slideOutHorizontally(tween(160)) { -it / 5 })
                                }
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

                        Spacer(modifier = Modifier.height(24.dp))

                        // Action Buttons Row (Previous / Next or Final Create CTA)
                        if (currentStep == RegistrationStep.REVIEW_AND_SUBMIT) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(54.dp)
                                        .testTag("signup_submit_button")
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(22.dp),
                                            color = palette.navyOnPrimary,
                                            strokeWidth = 2.5.dp
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = "جاري إنشاء الحساب...",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Outlined.PersonAdd,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "إنشاء حساب مدار",
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                        )
                                    }
                                }

                                OutlinedButton(
                                    onClick = {
                                        focusManager.clearFocus()
                                        onPreviousStep()
                                    },
                                    enabled = !isLoading,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, palette.cardBorder),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.textSecondary),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("wizard_back_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "السابق",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                    )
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
                                        shape = RoundedCornerShape(16.dp),
                                        border = BorderStroke(1.dp, palette.cardBorder),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = palette.textSecondary),
                                        modifier = Modifier
                                            .weight(0.38f)
                                            .height(52.dp)
                                            .testTag("wizard_back_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "السابق",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                    }
                                }

                                Button(
                                    onClick = {
                                        focusManager.clearFocus()
                                        onNextStep()
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.navyPrimary,
                                        contentColor = palette.navyOnPrimary
                                    ),
                                    modifier = Modifier
                                        .weight(if (currentStep == RegistrationStep.PERSONAL_INFO) 1f else 0.62f)
                                        .height(52.dp)
                                        .testTag("wizard_next_button")
                                ) {
                                    Text(
                                        text = "التالي",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp
                                        )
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
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                TextButton(
                    onClick = onBackToLogin,
                    enabled = !isLoading,
                    modifier = Modifier.testTag("wizard_switch_to_login_button")
                ) {
                    Text(
                        text = "لديك حساب بالفعل؟ تسجيل الدخول",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accentBlue,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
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

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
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
                            modifier = Modifier.size(15.dp)
                        )
                    } else {
                        Text(
                            text = step.index.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            ),
                            color = if (isCurrent) palette.navyOnPrimary else palette.textMuted
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = step.title,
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
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
