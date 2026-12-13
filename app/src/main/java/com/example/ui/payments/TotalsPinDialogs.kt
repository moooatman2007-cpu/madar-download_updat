package com.example.ui.payments

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.example.data.security.FinancialPrivacyPinManager
import com.example.data.security.ReauthAvailability
import com.example.data.security.ReauthResult
import com.example.data.security.TeacherReauthenticator
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class PinScreenMode {
    CREATE,
    UNLOCK,
    CHANGE
}

private enum class PinFlowStage {
    VERIFY_CURRENT,
    ENTER_NEW,
    CONFIRM_NEW,
    UNLOCK_VERIFY
}

@Composable
internal fun FinancialPrivacyPinScreen(
    mode: PinScreenMode,
    pinError: String?,
    lockoutRemainingSeconds: Long,
    onRefreshLockout: () -> Unit,
    onClearError: () -> Unit,
    onDismiss: () -> Unit,
    onCreatePin: (pin: String, confirmPin: String) -> Boolean,
    onUnlock: (pin: String) -> Boolean,
    onVerifyCurrentPin: (currentPin: String) -> Boolean,
    onChangePin: (currentPin: String, newPin: String, confirmNewPin: String) -> Boolean,
    contextLabel: String? = null,
    reauthenticator: TeacherReauthenticator? = null,
    onResetPinWithVerifiedReauth: (() -> Unit)? = null
) {
    val initialStage = when (mode) {
        PinScreenMode.CREATE -> PinFlowStage.ENTER_NEW
        PinScreenMode.UNLOCK -> PinFlowStage.UNLOCK_VERIFY
        PinScreenMode.CHANGE -> PinFlowStage.VERIFY_CURRENT
    }

    var stage by remember(mode) { mutableStateOf(initialStage) }
    var currentDigits by remember(mode) { mutableStateOf("") }
    var firstNewPin by remember(mode) { mutableStateOf("") }
    var verifiedOldPin by remember(mode) { mutableStateOf("") }
    var localError by remember(mode) { mutableStateOf<String?>(null) }
    var showForgotDialog by remember(mode) { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    DisposableEffect(mode) {
        onDispose {
            currentDigits = ""
            firstNewPin = ""
            verifiedOldPin = ""
            localError = null
        }
    }

    LaunchedEffect(lockoutRemainingSeconds) {
        if (lockoutRemainingSeconds > 0L) {
            delay(1_000L)
            onRefreshLockout()
        }
    }

    BackHandler {
        currentDigits = ""
        firstNewPin = ""
        verifiedOldPin = ""
        onDismiss()
    }

    val titleText = when (stage) {
        PinFlowStage.VERIFY_CURRENT -> "تغيير رمز الخصوصية"
        PinFlowStage.ENTER_NEW -> if (mode == PinScreenMode.CHANGE) "تغيير رمز الخصوصية" else "إنشاء رمز الخصوصية"
        PinFlowStage.CONFIRM_NEW -> "تأكيد رمز الخصوصية"
        PinFlowStage.UNLOCK_VERIFY -> "إدخال رمز الخصوصية"
    }

    val subtitleText = when (stage) {
        PinFlowStage.VERIFY_CURRENT -> "أدخل رمز الخصوصية الحالي للتحقق أولًا."
        PinFlowStage.ENTER_NEW -> if (mode == PinScreenMode.CHANGE) {
            "أدخل رمز الخصوصية الجديد المكون من 6 أرقام."
        } else {
            "أنشئ رمز خصوصية موحدًا من 6 أرقام لحماية قائمة التحصيلات والمجموع الكلي للتحصيلات."
        }
        PinFlowStage.CONFIRM_NEW -> "أكد رمز الخصوصية بإدخال الأرقام الستة مرة ثانية."
        PinFlowStage.UNLOCK_VERIFY -> if (!contextLabel.isNullOrBlank()) {
            "أدخل رمز الخصوصية المكون من 6 أرقام لفتح $contextLabel."
        } else {
            "أدخل رمز الخصوصية المكون من 6 أرقام لعرض الإجماليات."
        }
    }

    val isLockedOut = lockoutRemainingSeconds > 0L &&
        (stage == PinFlowStage.UNLOCK_VERIFY || stage == PinFlowStage.VERIFY_CURRENT)
    val effectiveError = localError ?: pinError ?: if (isLockedOut) {
        "تم قفل المحاولات مؤقتًا. أعد المحاولة بعد $lockoutRemainingSeconds ثانية."
    } else {
        null
    }

    fun handleDigitTap(digit: Int) {
        if (isLockedOut) return
        if (currentDigits.length >= FinancialPrivacyPinManager.PIN_LENGTH) return

        localError = null
        if (pinError != null) onClearError()

        val next = currentDigits + digit.toString()
        currentDigits = next
        if (next.length < FinancialPrivacyPinManager.PIN_LENGTH) return

        when (stage) {
            PinFlowStage.UNLOCK_VERIFY -> {
                val ok = onUnlock(next)
                if (ok) {
                    currentDigits = ""
                    onDismiss()
                } else {
                    currentDigits = ""
                }
            }

            PinFlowStage.VERIFY_CURRENT -> {
                val ok = onVerifyCurrentPin(next)
                if (ok) {
                    verifiedOldPin = next
                    currentDigits = ""
                    localError = null
                    stage = PinFlowStage.ENTER_NEW
                } else {
                    currentDigits = ""
                }
            }

            PinFlowStage.ENTER_NEW -> {
                if (mode == PinScreenMode.CHANGE && next == verifiedOldPin) {
                    currentDigits = ""
                    localError = "يجب أن يختلف الرمز الجديد عن الرمز الحالي."
                } else if (FinancialPrivacyPinManager.isWeakPin(next)) {
                    currentDigits = ""
                    localError = "هذا الرمز ضعيف ويسهل تخمينه. اختر 6 أرقام غير متكررة أو متسلسلة."
                } else {
                    firstNewPin = next
                    currentDigits = ""
                    localError = null
                    stage = PinFlowStage.CONFIRM_NEW
                }
            }

            PinFlowStage.CONFIRM_NEW -> {
                if (next != firstNewPin) {
                    currentDigits = ""
                    localError = "الرمزان غير متطابقين. أعد المحاولة."
                    return
                }
                val succeeded = if (mode == PinScreenMode.CHANGE) {
                    onChangePin(verifiedOldPin, firstNewPin, next)
                } else {
                    onCreatePin(firstNewPin, next)
                }
                currentDigits = ""
                if (succeeded) {
                    firstNewPin = ""
                    verifiedOldPin = ""
                    onDismiss()
                } else {
                    firstNewPin = ""
                    stage = PinFlowStage.ENTER_NEW
                }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Top + WindowInsetsSides.Bottom
        )
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("financial_pin_screen")
        ) {
            val isShortScreen = maxHeight < 620.dp
            val isNarrowScreen = maxWidth < 340.dp
            val keySize = when {
                maxHeight < 540.dp || isNarrowScreen -> 56.dp
                isShortScreen -> 62.dp
                else -> 72.dp
            }
            val rowGap = if (isShortScreen) 10.dp else 14.dp
            val colGap = if (isNarrowScreen) 14.dp else 20.dp
            val digitFontSize = if (isShortScreen || isNarrowScreen) 22.sp else 26.sp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 480.dp)
                    .align(Alignment.Center)
                    .padding(horizontal = 20.dp, vertical = if (isShortScreen) 8.dp else 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top navigation row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start
                ) {
                    IconButton(
                        onClick = {
                            currentDigits = ""
                            firstNewPin = ""
                            verifiedOldPin = ""
                            onDismiss()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("pin_screen_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "إغلاق",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(0.5f, fill = true))

                // Shield / Lock badge
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(if (isShortScreen) 48.dp else 58.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (mode == PinScreenMode.UNLOCK) Icons.Default.Lock else Icons.Default.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(if (isShortScreen) 24.dp else 28.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(if (isShortScreen) 10.dp else 16.dp))

                Text(
                    text = titleText,
                    style = if (isShortScreen) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("pin_screen_title")
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )

                Spacer(modifier = Modifier.height(if (isShortScreen) 18.dp else 26.dp))

                // Six PIN indicator dots (digits are NEVER shown)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(if (isNarrowScreen) 12.dp else 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.testTag("pin_dots_row")
                    ) {
                        for (index in 0 until FinancialPrivacyPinManager.PIN_LENGTH) {
                            val filled = index < currentDigits.length
                            PinIndicatorDot(
                                filled = filled,
                                hasError = effectiveError != null && currentDigits.isEmpty(),
                                modifier = Modifier.testTag("pin_dot_$index")
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Error / status feedback area
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 38.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (effectiveError != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f)
                        ) {
                            Text(
                                text = effectiveError,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                                    .testTag("totals_pin_error")
                            )
                        }
                    } else if (stage == PinFlowStage.CONFIRM_NEW) {
                        TextButton(
                            onClick = {
                                firstNewPin = ""
                                currentDigits = ""
                                localError = null
                                stage = PinFlowStage.ENTER_NEW
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("pin_restart_step_btn")
                        ) {
                            Text("إدخال رمز جديد")
                        }
                    }
                }

                Spacer(modifier = Modifier.weight(0.8f, fill = true))

                // Custom phone-lock style numeric keypad (LTR digit placement: 1 2 3 / 4 5 6 / 7 8 9 / Clear 0 Backspace)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(rowGap),
                        modifier = Modifier.testTag("pin_keypad")
                    ) {
                        listOf(
                            listOf(1, 2, 3),
                            listOf(4, 5, 6),
                            listOf(7, 8, 9)
                        ).forEach { rowDigits ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(colGap),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                rowDigits.forEach { digit ->
                                    PinDigitButton(
                                        digit = digit,
                                        enabled = !isLockedOut,
                                        keySize = keySize,
                                        fontSize = digitFontSize,
                                        onClick = { handleDigitTap(digit) }
                                    )
                                }
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(colGap),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Clear all button
                            PinUtilityButton(
                                keySize = keySize,
                                enabled = currentDigits.isNotEmpty() && !isLockedOut,
                                contentDescriptionText = "مسح الرمز بالكامل",
                                testTagName = "pin_key_clear",
                                onClick = {
                                    currentDigits = ""
                                    localError = null
                                    if (pinError != null) onClearError()
                                }
                            ) {
                                Text(
                                    text = "مسح",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (currentDigits.isNotEmpty() && !isLockedOut) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                    }
                                )
                            }

                            PinDigitButton(
                                digit = 0,
                                enabled = !isLockedOut,
                                keySize = keySize,
                                fontSize = digitFontSize,
                                onClick = { handleDigitTap(0) }
                            )

                            // Backspace (delete last digit)
                            PinUtilityButton(
                                keySize = keySize,
                                enabled = currentDigits.isNotEmpty() && !isLockedOut,
                                contentDescriptionText = "حذف الرقم الأخير",
                                testTagName = "pin_key_backspace",
                                onClick = {
                                    if (currentDigits.isNotEmpty()) {
                                        currentDigits = currentDigits.dropLast(1)
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Backspace,
                                    contentDescription = "حذف الرقم الأخير",
                                    tint = if (currentDigits.isNotEmpty() && !isLockedOut) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                    },
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }

                if (reauthenticator != null && onResetPinWithVerifiedReauth != null &&
                    (stage == PinFlowStage.UNLOCK_VERIFY || stage == PinFlowStage.VERIFY_CURRENT)
                ) {
                    TextButton(
                        onClick = { showForgotDialog = true },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("pin_forgot_btn")
                    ) {
                        Text("نسيت رمز الخصوصية؟")
                    }
                }

                Spacer(modifier = Modifier.weight(0.5f, fill = true))
            }
        }
    }

    if (showForgotDialog && reauthenticator != null && onResetPinWithVerifiedReauth != null) {
        val availability = remember(showForgotDialog) { reauthenticator.checkAvailability() }
        var password by remember(showForgotDialog) { mutableStateOf("") }
        var isVerifying by remember(showForgotDialog) { mutableStateOf(false) }
        var dialogError by remember(showForgotDialog) { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!isVerifying) showForgotDialog = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .widthIn(max = 420.dp)
                .testTag("pin_forgot_dialog"),
            title = { Text("إعادة تعيين رمز الخصوصية", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (availability) {
                        is ReauthAvailability.Unavailable -> {
                            Text(
                                text = availability.reasonAr,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        is ReauthAvailability.Available -> {
                            Text(
                                text = "لإعادة تعيين رمز الخصوصية، أكّد هويتك بإدخال كلمة مرور الحساب (${availability.email}):",
                                style = MaterialTheme.typography.bodySmall
                            )
                            OutlinedTextField(
                                value = password,
                                onValueChange = {
                                    password = it
                                    dialogError = null
                                },
                                label = { Text("كلمة مرور الحساب") },
                                singleLine = true,
                                enabled = !isVerifying,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pin_reauth_password_input")
                            )
                            dialogError?.let { err ->
                                Text(
                                    text = err,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.testTag("pin_reauth_error")
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (availability is ReauthAvailability.Available) {
                    Button(
                        enabled = !isVerifying && password.isNotBlank(),
                        modifier = Modifier.testTag("pin_reauth_confirm_btn"),
                        onClick = {
                            isVerifying = true
                            dialogError = null
                            coroutineScope.launch {
                                when (val res = reauthenticator.verifyTeacherPassword(password)) {
                                    ReauthResult.Verified -> {
                                        password = ""
                                        isVerifying = false
                                        showForgotDialog = false
                                        currentDigits = ""
                                        firstNewPin = ""
                                        verifiedOldPin = ""
                                        onResetPinWithVerifiedReauth()
                                    }
                                    is ReauthResult.Failed -> {
                                        isVerifying = false
                                        dialogError = res.messageAr
                                    }
                                }
                            }
                        }
                    ) {
                        if (isVerifying) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Text("تحقق وإعادة التعيين")
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isVerifying,
                    onClick = {
                        password = ""
                        showForgotDialog = false
                    }
                ) {
                    Text("إغلاق")
                }
            }
        )
    }
}

@Composable
private fun PinIndicatorDot(
    filled: Boolean,
    hasError: Boolean,
    modifier: Modifier = Modifier
) {
    val dotScale by animateFloatAsState(
        targetValue = if (filled) 1.15f else 1f,
        label = "pin_dot_scale"
    )
    val fillColor = when {
        filled -> MaterialTheme.colorScheme.primary
        hasError -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    }
    val borderColor = when {
        filled -> MaterialTheme.colorScheme.primary
        hasError -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outline
    }
    Surface(
        shape = CircleShape,
        color = fillColor,
        border = BorderStroke(1.5.dp, borderColor),
        modifier = modifier
            .size(16.dp)
            .scale(dotScale)
            .semantics {
                stateDescription = if (filled) "مملوء" else "فارغ"
            }
    ) {}
}

@Composable
private fun PinDigitButton(
    digit: Int,
    enabled: Boolean,
    keySize: Dp,
    fontSize: TextUnit,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.92f else 1f,
        label = "pin_key_press_$digit"
    )

    Surface(
        shape = CircleShape,
        color = if (!enabled) {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        } else if (isPressed) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isPressed && enabled) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        tonalElevation = if (isPressed) 0.dp else 1.dp,
        modifier = Modifier
            .size(keySize)
            .scale(scale)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .semantics { contentDescription = digit.toString() }
            .testTag("pin_key_$digit")
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = digit.toString(),
                fontSize = fontSize,
                fontWeight = FontWeight.Bold,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                }
            )
        }
    }
}

@Composable
private fun PinUtilityButton(
    keySize: Dp,
    enabled: Boolean,
    contentDescriptionText: String,
    testTagName: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.92f else 1f,
        label = "pin_util_press_$testTagName"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(keySize)
            .scale(scale)
            .clip(CircleShape)
            .background(
                if (isPressed && enabled) {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                } else {
                    MaterialTheme.colorScheme.background
                }
            )
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .semantics { contentDescription = contentDescriptionText }
            .testTag(testTagName)
    ) {
        content()
    }
}
