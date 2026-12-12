package com.example.ui.auth

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.components.MidarFullLogo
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

    val focusManager = LocalFocusManager.current
    val context = LocalContext.current

    LaunchedEffect(authState) {
        val currentAuthState = authState
        when (currentAuthState) {
            is AuthState.LoggedIn -> onLoginSuccess()
            is AuthState.AccountRestricted -> onAccountRestricted(currentAuthState.status)
            else -> {}
        }
    }

    LaunchedEffect(successMessage) {
        if (!successMessage.isNullOrBlank()) {
            authMode = AuthMode.LOGIN
        }
    }

    val isLoginValid = remember(emailOrIdentifier, loginPassword) {
        emailOrIdentifier.isNotBlank() && loginPassword.isNotBlank()
    }

    BackHandler(enabled = showResetDialog || authMode == AuthMode.SIGNUP) {
        if (showResetDialog) {
            showResetDialog = false
            resetEmailError = null
        } else if (authMode == AuthMode.SIGNUP) {
            if (!viewModel.previousRegistrationStep()) {
                viewModel.clearSensitivePasswords()
                authMode = AuthMode.LOGIN
                viewModel.clearMessages()
            }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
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
            ExactLoginScreen(
                identifier = emailOrIdentifier,
                onIdentifierChange = { emailOrIdentifier = it },
                password = loginPassword,
                onPasswordChange = { loginPassword = it },
                isLoading = isLoading,
                errorMessage = errorMessage,
                successMessage = successMessage,
                isLoginValid = isLoginValid,
                onLogin = {
                    focusManager.clearFocus()
                    viewModel.signIn(emailOrIdentifier, loginPassword)
                },
                onSwitchToSignup = {
                    authMode = AuthMode.SIGNUP
                    viewModel.clearMessages()
                },
                onForgotPassword = {
                    resetEmailInput = emailOrIdentifier
                    showResetDialog = true
                },
                onWhatsAppClick = {
                    val waTarget = com.example.core.config.PaymentSupportConfig.WHATSAPP_TARGET_E164_NO_PLUS
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        data = Uri.parse("https://wa.me/$waTarget?text=" + Uri.encode("السلام عليكم، أريد تفعيل حساب المدرس في تطبيق مدار."))
                    }
                    context.startActivity(intent)
                }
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
                onCustomSubjectChange = viewModel::onRegCustomSubjectChange,
                onEmailChange = viewModel::onRegEmailChange,
                onPasswordChange = viewModel::onRegPasswordChange,
                onConfirmPasswordChange = viewModel::onRegConfirmPasswordChange,
                onNextStep = { viewModel.nextRegistrationStep() },
                onPreviousStep = { viewModel.previousRegistrationStep() },
                onGoToStep = viewModel::goToRegistrationStep,
                onBackToLogin = {
                    viewModel.clearSensitivePasswords()
                    authMode = AuthMode.LOGIN
                    viewModel.clearMessages()
                },
                onSubmitSignUp = {
                    focusManager.clearFocus()
                    viewModel.submitRegistration { registeredEmail ->
                        authMode = AuthMode.LOGIN
                        emailOrIdentifier = registeredEmail
                        loginPassword = ""
                    }
                }
            )
        }

        // Reset Password Dialog
        if (showResetDialog) {
            AlertDialog(
                onDismissRequest = {
                    showResetDialog = false
                    resetEmailError = null
                },
                title = { Text("استعادة كلمة المرور", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "أدخل بريدك الإلكتروني المسجل لإرسال رابط إعادة ضبط كلمة المرور:",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        OutlinedTextField(
                            value = resetEmailInput,
                            onValueChange = {
                                resetEmailInput = it
                                resetEmailError = null
                            },
                            label = { Text("البريد الإلكتروني") },
                            placeholder = { Text("teacher@example.com") },
                            leadingIcon = { Icon(Icons.Outlined.Email, contentDescription = null, tint = MidarBlue) },
                            singleLine = true,
                            isError = resetEmailError != null,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reset_password_email_input")
                        )
                        if (resetEmailError != null) {
                            Text(
                                text = resetEmailError ?: "",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val trimmed = resetEmailInput.trim()
                            val emailError = RegistrationValidators.validateEmail(trimmed)
                            if (emailError != null) {
                                resetEmailError = emailError
                            } else {
                                viewModel.resetPassword(trimmed)
                                showResetDialog = false
                                resetEmailError = null
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MidarBlue),
                        shape = RoundedCornerShape(12.dp),
                        enabled = resetEmailInput.isNotBlank() && !isLoading,
                        modifier = Modifier.testTag("reset_password_submit_btn")
                    ) {
                        Text("إرسال الرابط", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            showResetDialog = false
                            resetEmailError = null
                        },
                        modifier = Modifier.testTag("reset_password_cancel_btn")
                    ) {
                        Text("إلغاء", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                modifier = Modifier.testTag("reset_password_dialog")
            )
        }
    }
}

/**
 * MIDAR Login Screen
 */
@Composable
private fun ExactLoginScreen(
    identifier: String,
    onIdentifierChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    isLoading: Boolean,
    errorMessage: String?,
    successMessage: String?,
    isLoginValid: Boolean,
    onLogin: () -> Unit,
    onSwitchToSignup: () -> Unit,
    onForgotPassword: () -> Unit,
    onWhatsAppClick: () -> Unit
) {
    var isPasswordVisible by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF07142E),
                        Color(0xFF091C3E),
                        Color(0xFF0C244F),
                        Color(0xFF07132B)
                    )
                )
            )
    ) {
        DecorativeDeskArt(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp)
                .align(Alignment.TopCenter)
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(28.dp))

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                MidarFullLogo(
                    isDarkTheme = true,
                    iconSize = 88.dp,
                    showTagline = true,
                    taglineText = "كل طلابك في مكان واحد"
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Surface(
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .fillMaxWidth()
                    .wrapContentHeight(),
                shape = RoundedCornerShape(32.dp),
                color = Color(0xFF0A1831).copy(alpha = 0.9f),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF1B2E4E))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF13233F),
                        border = androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xFF3B82F6).copy(alpha = 0.6f)),
                        modifier = Modifier.size(54.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.ManageAccounts,
                                contentDescription = null,
                                tint = Color(0xFF60A5FA),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = "مرحباً بك مجدداً",
                        style = TextStyle(
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "سجّل دخولك للبدء في إدارة طلابك بسهولة",
                        style = TextStyle(
                            fontSize = 13.sp,
                            color = Color(0xFF94A3B8),
                            textAlign = TextAlign.Center
                        )
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    if (!errorMessage.isNullOrEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFFEE2E2).copy(alpha = 0.15f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 16.dp)
                        ) {
                            Text(
                                text = errorMessage,
                                color = Color(0xFFFCA5A5),
                                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                modifier = Modifier.padding(12.dp),
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    if (!successMessage.isNullOrEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFE6F9F3).copy(alpha = 0.15f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 16.dp)
                                .testTag("auth_success_banner")
                        ) {
                            Text(
                                text = successMessage,
                                color = Color(0xFFA7F3D0),
                                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                modifier = Modifier.padding(12.dp),
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    MidarReferenceInputField(
                        value = identifier,
                        onValueChange = onIdentifierChange,
                        placeholder = "البريد الإلكتروني أو رقم الهاتف",
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.MailOutline,
                                contentDescription = null,
                                tint = Color(0xFF94A3B8),
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next
                        ),
                        isDark = true,
                        modifier = Modifier.testTag("login_identifier_input")
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    MidarReferenceInputField(
                        value = password,
                        onValueChange = onPasswordChange,
                        placeholder = "كلمة المرور",
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = Color(0xFF94A3B8),
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        trailingIcon = {
                            IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                                Icon(
                                    imageVector = if (isPasswordVisible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                    contentDescription = if (isPasswordVisible) "إخفاء كلمة المرور" else "إظهار كلمة المرور",
                                    tint = Color(0xFF94A3B8),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        },
                        visualTransformation = if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (isLoginValid && !isLoading) onLogin()
                            }
                        ),
                        isDark = true,
                        modifier = Modifier.testTag("login_password_input")
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = null,
                            tint = Color(0xFF3B82F6),
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "نسيت كلمة المرور؟",
                            style = TextStyle(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF3B82F6)
                            ),
                            modifier = Modifier
                                .clickable { onForgotPassword() }
                                .padding(vertical = 4.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Button(
                        onClick = onLogin,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .shadow(8.dp, RoundedCornerShape(16.dp), spotColor = Color(0xFF1E60FF).copy(alpha = 0.3f))
                            .testTag("login_submit_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF1E60FF),
                            contentColor = Color.White
                        ),
                        enabled = !isLoading && isLoginValid
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = Color.White,
                                strokeWidth = 2.5.dp
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "تسجيل الدخول",
                                    style = TextStyle(
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedButton(
                        onClick = onWhatsAppClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF25D366).copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF25D366))
                    ) {
                        Text("تواصل معنا لتفعيل الحساب", style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold))
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HorizontalDivider(
                            modifier = Modifier.weight(1f),
                            color = Color(0xFF1E2E4A)
                        )
                        Text(
                            text = "أو",
                            style = TextStyle(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF94A3B8)
                            ),
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                        HorizontalDivider(
                            modifier = Modifier.weight(1f),
                            color = Color(0xFF1E2E4A)
                        )
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    OutlinedButton(
                        onClick = onSwitchToSignup,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("switch_to_signup_button"),
                        shape = RoundedCornerShape(16.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = Color.White
                        )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "إنشاء حساب جديد",
                                style = TextStyle(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Outlined.PersonAdd,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(26.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .width(20.dp)
                                .height(1.dp)
                                .background(Color(0xFF1E2E4A))
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = null,
                            tint = Color(0xFF00C48C),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "بياناتك في أمان معنا",
                            style = TextStyle(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF94A3B8)
                            )
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .width(20.dp)
                                .height(1.dp)
                                .background(Color(0xFF1E2E4A))
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 32.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(1.dp)
                        .background(Color.White.copy(alpha = 0.3f))
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "إدارة طلابك. أبسط. أسرع. أذكى.",
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.8f),
                        textAlign = TextAlign.Center
                    )
                )
                Spacer(modifier = Modifier.width(12.dp))
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(1.dp)
                        .background(Color.White.copy(alpha = 0.3f))
                )
            }
        }
    }
}

@Composable
private fun MidarReferenceInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    isDark: Boolean = false
) {
    val focusRequester = remember { FocusRequester() }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = RoundedCornerShape(16.dp),
        color = if (isDark) Color(0xFF0F1E3A).copy(alpha = 0.5f) else Color.White,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (isDark) Color(0xFF233B6E) else Color(0xFFE2E8F0))
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null
                ) { focusRequester.requestFocus() }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                leadingIcon()
                Spacer(modifier = Modifier.width(10.dp))
            }

            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontSize = 14.sp,
                    color = if (isDark) Color.White else Color(0xFF0B1B3D),
                    fontWeight = FontWeight.Medium
                ),
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                cursorBrush = SolidColor(if (isDark) Color(0xFF3B82F6) else Color(0xFF1E60FF)),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusRequester(focusRequester),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                style = TextStyle(
                                    fontSize = 13.sp,
                                    color = Color(0xFF94A3B8)
                                )
                            )
                        }
                        innerTextField()
                    }
                }
            )

            if (trailingIcon != null) {
                trailingIcon()
            }
        }
    }
}

@Composable
private fun DecorativeDeskArt(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF1E60FF).copy(alpha = 0.25f), Color.Transparent),
                center = Offset(w * 0.5f, h * 0.5f),
                radius = w * 0.4f
            ),
            radius = w * 0.4f,
            center = Offset(w * 0.5f, h * 0.5f)
        )

        val bookRightX = w * 0.82f
        val bookBaseY = h * 0.85f

        drawRoundRect(
            color = Color(0xFF123473).copy(alpha = 0.35f),
            topLeft = Offset(bookRightX - 45.dp.toPx(), bookBaseY),
            size = Size(90.dp.toPx(), 14.dp.toPx()),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        )
        drawRoundRect(
            color = Color(0xFF2CB9F8).copy(alpha = 0.3f),
            topLeft = Offset(bookRightX - 40.dp.toPx(), bookBaseY - 14.dp.toPx()),
            size = Size(80.dp.toPx(), 12.dp.toPx()),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        )
        drawRoundRect(
            color = Color(0xFF1E60FF).copy(alpha = 0.35f),
            topLeft = Offset(bookRightX - 35.dp.toPx(), bookBaseY - 26.dp.toPx()),
            size = Size(70.dp.toPx(), 10.dp.toPx()),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        )

        drawRoundRect(
            color = Color(0xFF0F2B61).copy(alpha = 0.4f),
            topLeft = Offset(bookRightX + 20.dp.toPx(), bookBaseY - 28.dp.toPx()),
            size = Size(20.dp.toPx(), 36.dp.toPx()),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
        )
        drawLine(
            color = Color(0xFF2CB9F8).copy(alpha = 0.5f),
            start = Offset(bookRightX + 24.dp.toPx(), bookBaseY - 28.dp.toPx()),
            end = Offset(bookRightX + 22.dp.toPx(), bookBaseY - 45.dp.toPx()),
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = Color(0xFF00E59D).copy(alpha = 0.5f),
            start = Offset(bookRightX + 32.dp.toPx(), bookBaseY - 28.dp.toPx()),
            end = Offset(bookRightX + 34.dp.toPx(), bookBaseY - 48.dp.toPx()),
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round
        )
    }
}
