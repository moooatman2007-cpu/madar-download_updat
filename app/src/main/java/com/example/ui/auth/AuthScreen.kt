package com.example.ui.auth

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.net.toUri
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.config.PaymentSupportConfig
import com.example.ui.theme.MidarBlue

@Composable
fun AuthScreen(
    viewModel: AuthViewModel = viewModel(),
    initialAuthMode: AuthMode = AuthMode.LOGIN,
    onLoginSuccess: () -> Unit,
    onAccountRestricted: (String) -> Unit
) {
    var authMode by rememberSaveable { mutableStateOf(initialAuthMode) }

    // Login inputs (password held strictly in regular remember, not persisted in SavedState)
    var emailOrIdentifier by rememberSaveable { mutableStateOf("") }
    var loginPassword by remember { mutableStateOf("") }

    // Reset password dialog state
    var showResetDialog by remember { mutableStateOf(false) }
    var resetEmailInput by remember { mutableStateOf("") }
    var resetEmailError by remember { mutableStateOf<String?>(null) }

    val isLoading by viewModel.isLoading.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val successMessage by viewModel.successMessage.collectAsState()
    val authState by viewModel.authState.collectAsState()
    val registrationState by viewModel.registrationState.collectAsState()
    val pendingVerificationEmail by viewModel.pendingVerificationEmail.collectAsState()
    val pendingVerificationPhone by viewModel.pendingVerificationPhone.collectAsState()
    val verificationCode by viewModel.verificationCode.collectAsState()
    val emailVerificationVerified by viewModel.emailVerificationVerified.collectAsState()
    val otpActivationPending by viewModel.otpActivationPending.collectAsState()
    val otpFeedbackKind by viewModel.otpFeedbackKind.collectAsState()
    val otpErrorGeneration by viewModel.otpErrorGeneration.collectAsState()
    val resendAvailableAtMs by viewModel.resendAvailableAtMs.collectAsState()
    val pendingPasswordRecoveryEmail by viewModel.pendingPasswordRecoveryEmail.collectAsState()
    val passwordRecoveryCode by viewModel.passwordRecoveryCode.collectAsState()
    val passwordRecoveryVerified by viewModel.passwordRecoveryVerified.collectAsState()
    val recoveryOtpFeedbackKind by viewModel.recoveryOtpFeedbackKind.collectAsState()
    val recoveryOtpErrorGeneration by viewModel.passwordRecoveryOtpErrorGeneration.collectAsState()
    val recoveryResendAvailableAtMs by viewModel.passwordRecoveryResendAvailableAtMs.collectAsState()

    val focusManager = LocalFocusManager.current
    val context = LocalContext.current

    LaunchedEffect(authState) {
        when (val currentAuthState = authState) {
            is AuthState.LoggedIn -> onLoginSuccess()
            is AuthState.AccountRestricted -> onAccountRestricted(currentAuthState.status)
            else -> {}
        }
    }

    LaunchedEffect(successMessage, authMode) {
        if (
            !successMessage.isNullOrBlank() &&
            authMode != AuthMode.VERIFY_EMAIL &&
            authMode != AuthMode.VERIFY_PASSWORD_RECOVERY
        ) {
            authMode = AuthMode.LOGIN
        }
    }

    val isLoginValid = remember(emailOrIdentifier, loginPassword) {
        emailOrIdentifier.isNotBlank() && loginPassword.isNotBlank()
    }

    BackHandler(
        enabled = showResetDialog ||
            authMode == AuthMode.SIGNUP ||
            authMode == AuthMode.VERIFY_EMAIL ||
            (authMode == AuthMode.VERIFY_PASSWORD_RECOVERY && !passwordRecoveryVerified)
    ) {
        if (showResetDialog) {
            if (!isLoading) {
                showResetDialog = false
                resetEmailError = null
                viewModel.clearPasswordRecoveryState()
            }
        } else if (authMode == AuthMode.VERIFY_PASSWORD_RECOVERY && !isLoading && !passwordRecoveryVerified) {
            resetEmailInput = pendingPasswordRecoveryEmail.orEmpty()
            resetEmailError = null
            viewModel.clearPasswordRecoveryState()
            viewModel.clearMessages()
            authMode = AuthMode.LOGIN
            showResetDialog = true
        } else if (authMode == AuthMode.VERIFY_EMAIL && !isLoading && !emailVerificationVerified) {
            authMode = AuthMode.LOGIN
            emailOrIdentifier = pendingVerificationEmail.orEmpty()
            viewModel.clearMessages()
        } else if (authMode == AuthMode.SIGNUP && !isLoading) {
            if (!viewModel.previousRegistrationStep()) {
                viewModel.clearSensitivePasswords()
                authMode = AuthMode.LOGIN
                viewModel.clearMessages()
            }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (authState is AuthState.Loading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = MidarBlue,
                        modifier = Modifier.testTag("auth_loading_indicator")
                    )
                }
            } else if (authMode == AuthMode.LOGIN) {
                LoginScreen(
                    identifier = emailOrIdentifier,
                    onIdentifierChange = {
                        emailOrIdentifier = it
                        if (errorMessage != null) viewModel.clearMessages()
                    },
                    password = loginPassword,
                    onPasswordChange = {
                        loginPassword = it
                        if (errorMessage != null) viewModel.clearMessages()
                    },
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    successMessage = successMessage,
                    isLoginValid = isLoginValid,
                    onLogin = {
                        focusManager.clearFocus()
                        viewModel.signIn(emailOrIdentifier, loginPassword)
                    },
                    onSwitchToSignup = {
                        if (!isLoading) {
                            authMode = AuthMode.SIGNUP
                            viewModel.clearMessages()
                        }
                    },
                    onForgotPassword = {
                        if (!isLoading) {
                            viewModel.clearMessages()
                            resetEmailInput = if (emailOrIdentifier.contains("@")) emailOrIdentifier.trim() else ""
                            resetEmailError = null
                            showResetDialog = true
                        }
                    },
                    onWhatsAppClick = {
                        val waTarget = PaymentSupportConfig.WHATSAPP_TARGET_E164_NO_PLUS
                        val message = Uri.encode("السلام عليكم، أريد تفعيل حساب المدرس في تطبيق مدار.")
                        val intent = Intent(Intent.ACTION_VIEW, "https://wa.me/$waTarget?text=$message".toUri())
                        val launched = runCatching { context.startActivity(intent) }.isSuccess
                        if (!launched) {
                            Toast.makeText(
                                context,
                                "تعذر فتح واتساب. يمكنك التواصل عبر الرقم: ${PaymentSupportConfig.TRANSFER_NUMBER}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    },
                    pendingVerificationEmail = pendingVerificationEmail,
                    onOpenEmailVerification = {
                        if (!isLoading && pendingVerificationEmail != null) {
                            authMode = AuthMode.VERIFY_EMAIL
                            viewModel.clearMessages()
                        }
                    }
                )
            } else if (authMode == AuthMode.VERIFY_EMAIL) {
                val otpEmail = pendingVerificationEmail.orEmpty()
                EmailOtpVerificationScreen(
                    email = otpEmail,
                    phone = pendingVerificationPhone,
                    code = verificationCode,
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    noticeMessage = successMessage,
                    verified = emailVerificationVerified,
                    activationPending = otpActivationPending,
                    feedbackKind = otpFeedbackKind,
                    errorGeneration = otpErrorGeneration,
                    resendAvailableAtMs = resendAvailableAtMs,
                    onCodeChange = viewModel::onVerificationCodeChange,
                    onVerify = { viewModel.verifySignupEmail {} },
                    onResend = viewModel::resendSignupVerificationCode,
                    onChangeEmail = {
                        if (!otpActivationPending) {
                            viewModel.clearMessages()
                            authMode = AuthMode.SIGNUP
                        }
                    },
                    onClearErrorCode = viewModel::clearVerificationCodeAfterError,
                    onAnimationFinished = {
                        // The ViewModel transitions to LoggedIn after the verification seal.
                        // AuthScreen's existing auth-state observer then opens the app directly.
                        viewModel.finishSignupEmailVerification()
                    }
                )
            } else if (authMode == AuthMode.VERIFY_PASSWORD_RECOVERY) {
                EmailOtpVerificationScreen(
                    email = pendingPasswordRecoveryEmail.orEmpty(),
                    code = passwordRecoveryCode,
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    noticeMessage = successMessage,
                    verified = passwordRecoveryVerified,
                    feedbackKind = recoveryOtpFeedbackKind,
                    errorGeneration = recoveryOtpErrorGeneration,
                    resendAvailableAtMs = recoveryResendAvailableAtMs,
                    onCodeChange = viewModel::onPasswordRecoveryCodeChange,
                    onVerify = viewModel::verifyPasswordRecoveryOtp,
                    onResend = viewModel::resendPasswordRecoveryCode,
                    onChangeEmail = {
                        if (!isLoading && !passwordRecoveryVerified) {
                            resetEmailInput = pendingPasswordRecoveryEmail.orEmpty()
                            viewModel.clearPasswordRecoveryState()
                            viewModel.clearMessages()
                            authMode = AuthMode.LOGIN
                            showResetDialog = true
                        }
                    },
                    onClearErrorCode = viewModel::clearPasswordRecoveryCodeAfterError,
                    onAnimationFinished = { /* Recovery navigation is emitted as soon as Supabase accepts the OTP. */ },
                    isPasswordRecovery = true
                )
            } else {
                SignUpWizardScreen(
                    state = registrationState,
                    isLoading = isLoading,
                    errorMessage = errorMessage,
                    onFullNameChange = viewModel::onRegFullNameChange,
                    onPhoneChange = viewModel::onRegPhoneChange,
                    onStageSelected = viewModel::onRegStageSelected,
                    onSubjectSelected = viewModel::onRegSubjectSelected,
                    onSelectAllPrimarySubjects = viewModel::onRegSelectAllPrimarySubjects,
                    onClearAllPrimarySubjects = viewModel::onRegClearAllPrimarySubjects,
                    onCustomSubjectChange = viewModel::onRegCustomSubjectChange,
                    onEmailChange = viewModel::onRegEmailChange,
                    onPasswordChange = viewModel::onRegPasswordChange,
                    onConfirmPasswordChange = viewModel::onRegConfirmPasswordChange,
                    onNextStep = { viewModel.nextRegistrationStep() },
                    onPreviousStep = { viewModel.previousRegistrationStep() },
                    onGoToStep = viewModel::goToRegistrationStep,
                    onBackToLogin = {
                        if (!isLoading) {
                            viewModel.clearSensitivePasswords()
                            authMode = AuthMode.LOGIN
                            viewModel.clearMessages()
                        }
                    },
                    onSubmitSignUp = {
                        focusManager.clearFocus()
                        viewModel.submitRegistration { registeredEmail ->
                            authMode = AuthMode.VERIFY_EMAIL
                            emailOrIdentifier = registeredEmail
                            loginPassword = ""
                        }
                    }
                )
            }

            if (showResetDialog) {
                ResetPasswordDialog(
                    emailInput = resetEmailInput,
                    onEmailChange = {
                        resetEmailInput = it
                        resetEmailError = null
                        if (errorMessage != null) viewModel.clearMessages()
                    },
                    emailError = resetEmailError,
                    serverErrorMessage = errorMessage,
                    isLoading = isLoading,
                    onDismiss = {
                        if (!isLoading) {
                            showResetDialog = false
                            resetEmailError = null
                            viewModel.clearPasswordRecoveryState()
                            viewModel.clearMessages()
                        }
                    },
                    onSubmit = {
                        focusManager.clearFocus()
                        val trimmed = resetEmailInput.trim()
                        val emailError = RegistrationValidators.validateEmail(trimmed)
                        if (emailError != null) {
                            resetEmailError = emailError
                        } else {
                            viewModel.resetPassword(trimmed) {
                                showResetDialog = false
                                resetEmailError = null
                                authMode = AuthMode.VERIFY_PASSWORD_RECOVERY
                            }
                        }
                    }
                )
            }
        }
    }
}
