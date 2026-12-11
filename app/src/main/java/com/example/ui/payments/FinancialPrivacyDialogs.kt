package com.example.ui.payments

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.data.security.FinancialPrivacyPinManager

@Composable
internal fun FinancialPrivacyDialogs(
    privacyState: FinancialPrivacyUiState,
    onCreatePin: (String, String) -> Unit,
    onUnlockPin: (String) -> Unit,
    onChangePin: (String, String, String) -> Unit,
    onOpenForgotPin: () -> Unit,
    onReauthResetPin: (String) -> Unit,
    onDismiss: () -> Unit
) {
    if (privacyState.dialogMode == FinancialPrivacyDialogMode.NONE) return

    PinDialogShell(
        onDismiss = {
            if (!privacyState.isVerifyingReauth) {
                onDismiss()
            }
        }
    ) {
        when (privacyState.dialogMode) {
            FinancialPrivacyDialogMode.NONE -> Unit
            FinancialPrivacyDialogMode.CREATE_PIN -> {
                CreatePinDialogContent(
                    externalError = privacyState.dialogError,
                    onSubmit = onCreatePin,
                    onDismiss = onDismiss
                )
            }
            FinancialPrivacyDialogMode.UNLOCK_PIN -> {
                UnlockPinDialogContent(
                    externalError = privacyState.dialogError,
                    lockoutRemainingSeconds = privacyState.lockoutRemainingSeconds,
                    onSubmit = onUnlockPin,
                    onForgotPin = onOpenForgotPin,
                    onDismiss = onDismiss
                )
            }
            FinancialPrivacyDialogMode.CHANGE_PIN -> {
                ChangePinDialogContent(
                    externalError = privacyState.dialogError,
                    lockoutRemainingSeconds = privacyState.lockoutRemainingSeconds,
                    onSubmit = onChangePin,
                    onForgotPin = onOpenForgotPin,
                    onDismiss = onDismiss
                )
            }
            FinancialPrivacyDialogMode.FORGOT_PIN_REAUTH -> {
                ForgotPinReauthDialogContent(
                    email = privacyState.reauthEmail,
                    unavailableReason = privacyState.reauthUnavailableReason,
                    isVerifying = privacyState.isVerifyingReauth,
                    error = privacyState.dialogError,
                    onVerify = onReauthResetPin,
                    onDismiss = onDismiss
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.CreatePinDialogContent(
    externalError: String?,
    onSubmit: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var step by remember { mutableIntStateOf(1) }
    var firstPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    val activePin = if (step == 1) firstPin else confirmPin
    val displayError = localError ?: externalError

    IconBadge(icon = Icons.Default.Security)
    Text(
        text = "أنشئ رمز خصوصية للمبالغ",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center
    )
    Text(
        text = if (step == 1) {
            "أدخل رمزًا من 6 أرقام لإخفاء المبالغ المالية وحمايتها على هذا الجهاز"
        } else {
            "أعد إدخال الرمز المكون من 6 أرقام للتأكيد"
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )

    PinDotsRow(
        enteredCount = activePin.length,
        modifier = Modifier.testTag("pin_dots_display")
    )

    if (!displayError.isNullOrBlank()) {
        PinErrorBanner(displayError)
    }

    NumericPinPad(
        enabled = true,
        onDigit = { digit ->
            localError = null
            if (step == 1) {
                if (firstPin.length < FinancialPrivacyPinManager.PIN_LENGTH) {
                    firstPin += digit
                }
            } else {
                if (confirmPin.length < FinancialPrivacyPinManager.PIN_LENGTH) {
                    confirmPin += digit
                }
            }
        },
        onBackspace = {
            localError = null
            if (step == 1 && firstPin.isNotEmpty()) {
                firstPin = firstPin.dropLast(1)
            } else if (step == 2 && confirmPin.isNotEmpty()) {
                confirmPin = confirmPin.dropLast(1)
            }
        },
        onClear = {
            localError = null
            if (step == 1) firstPin = "" else confirmPin = ""
        }
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TextButton(
            onClick = {
                if (step == 2) {
                    step = 1
                    confirmPin = ""
                    localError = null
                } else {
                    firstPin = ""
                    confirmPin = ""
                    onDismiss()
                }
            },
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("pin_cancel_btn")
        ) {
            Text(if (step == 2) "السابق" else "إلغاء")
        }

        Button(
            onClick = {
                if (step == 1) {
                    if (firstPin.length != FinancialPrivacyPinManager.PIN_LENGTH) {
                        localError = "يجب إدخال 6 أرقام كاملة."
                    } else if (FinancialPrivacyPinManager.isWeakPin(firstPin)) {
                        localError = "هذا الرمز ضعيف ويسهل تخمينه. اختر 6 أرقام غير متكررة أو متسلسلة."
                    } else {
                        localError = null
                        step = 2
                    }
                } else {
                    if (confirmPin.length != FinancialPrivacyPinManager.PIN_LENGTH) {
                        localError = "يرجى تأكيد الرمز بإدخال 6 أرقام."
                    } else if (firstPin != confirmPin) {
                        localError = "الرمزان غير متطابقين. أعد التأكيد."
                        confirmPin = ""
                    } else {
                        localError = null
                        onSubmit(firstPin, confirmPin)
                    }
                }
            },
            enabled = activePin.length == FinancialPrivacyPinManager.PIN_LENGTH,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .weight(1.2f)
                .heightIn(min = 48.dp)
                .testTag("pin_submit_btn")
        ) {
            Text(if (step == 1) "التالي" else "حفظ وإظهار المبالغ")
        }
    }
}

@Composable
private fun ColumnScope.UnlockPinDialogContent(
    externalError: String?,
    lockoutRemainingSeconds: Long,
    onSubmit: (String) -> Unit,
    onForgotPin: () -> Unit,
    onDismiss: () -> Unit
) {
    var pin by remember { mutableStateOf("") }
    val isLockedOut = lockoutRemainingSeconds > 0L

    LaunchedEffect(externalError) {
        if (!externalError.isNullOrBlank()) {
            pin = ""
        }
    }

    IconBadge(icon = Icons.Default.Lock)
    Text(
        text = "إظهار المبالغ المحمية",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center
    )
    Text(
        text = "أدخل رمز الخصوصية المكون من 6 أرقام لفتح الأرصدة لمدة 60 ثانية",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )

    PinDotsRow(
        enteredCount = pin.length,
        modifier = Modifier.testTag("pin_dots_display")
    )

    if (isLockedOut) {
        PinErrorBanner("تم إيقاف المحاولات مؤقتًا لحماية الخصوصية. حاول بعد $lockoutRemainingSeconds ثانية.")
    } else if (!externalError.isNullOrBlank()) {
        PinErrorBanner(externalError)
    }

    NumericPinPad(
        enabled = !isLockedOut,
        onDigit = { digit ->
            if (!isLockedOut && pin.length < FinancialPrivacyPinManager.PIN_LENGTH) {
                val updated = pin + digit
                pin = updated
                if (updated.length == FinancialPrivacyPinManager.PIN_LENGTH) {
                    onSubmit(updated)
                }
            }
        },
        onBackspace = {
            if (pin.isNotEmpty()) pin = pin.dropLast(1)
        },
        onClear = { pin = "" }
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TextButton(
            onClick = {
                pin = ""
                onDismiss()
            },
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("pin_cancel_btn")
        ) {
            Text("إلغاء")
        }

        Button(
            onClick = { onSubmit(pin) },
            enabled = !isLockedOut && pin.length == FinancialPrivacyPinManager.PIN_LENGTH,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .weight(1.2f)
                .heightIn(min = 48.dp)
                .testTag("pin_submit_btn")
        ) {
            Text("فتح المبالغ")
        }
    }

    TextButton(
        onClick = {
            pin = ""
            onForgotPin()
        },
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("pin_forgot_btn")
    ) {
        Text("نسيت رمز الخصوصية؟")
    }
}

@Composable
private fun ColumnScope.ChangePinDialogContent(
    externalError: String?,
    lockoutRemainingSeconds: Long,
    onSubmit: (String, String, String) -> Unit,
    onForgotPin: () -> Unit,
    onDismiss: () -> Unit
) {
    var step by remember { mutableIntStateOf(1) }
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    val isLockedOut = lockoutRemainingSeconds > 0L

    LaunchedEffect(externalError) {
        if (!externalError.isNullOrBlank()) {
            step = 1
            currentPin = ""
            newPin = ""
            confirmPin = ""
        }
    }

    val activePin = when (step) {
        1 -> currentPin
        2 -> newPin
        else -> confirmPin
    }
    val displayError = when {
        isLockedOut -> "تم إيقاف المحاولات مؤقتًا لحماية الخصوصية. حاول بعد $lockoutRemainingSeconds ثانية."
        !localError.isNullOrBlank() -> localError
        else -> externalError
    }

    IconBadge(icon = Icons.Default.LockReset)
    Text(
        text = "تغيير رمز الخصوصية",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center
    )
    Text(
        text = when (step) {
            1 -> "أدخل رمز الخصوصية الحالي (6 أرقام)"
            2 -> "أدخل رمز الخصوصية الجديد (6 أرقام)"
            else -> "أكد رمز الخصوصية الجديد"
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )

    PinDotsRow(
        enteredCount = activePin.length,
        modifier = Modifier.testTag("pin_dots_display")
    )

    if (!displayError.isNullOrBlank()) {
        PinErrorBanner(displayError)
    }

    NumericPinPad(
        enabled = !isLockedOut,
        onDigit = { digit ->
            localError = null
            when (step) {
                1 -> if (currentPin.length < FinancialPrivacyPinManager.PIN_LENGTH) currentPin += digit
                2 -> if (newPin.length < FinancialPrivacyPinManager.PIN_LENGTH) newPin += digit
                else -> if (confirmPin.length < FinancialPrivacyPinManager.PIN_LENGTH) confirmPin += digit
            }
        },
        onBackspace = {
            localError = null
            when (step) {
                1 -> if (currentPin.isNotEmpty()) currentPin = currentPin.dropLast(1)
                2 -> if (newPin.isNotEmpty()) newPin = newPin.dropLast(1)
                else -> if (confirmPin.isNotEmpty()) confirmPin = confirmPin.dropLast(1)
            }
        },
        onClear = {
            localError = null
            when (step) {
                1 -> currentPin = ""
                2 -> newPin = ""
                else -> confirmPin = ""
            }
        }
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TextButton(
            onClick = {
                if (step > 1) {
                    step -= 1
                    localError = null
                } else {
                    currentPin = ""
                    newPin = ""
                    confirmPin = ""
                    onDismiss()
                }
            },
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("pin_cancel_btn")
        ) {
            Text(if (step > 1) "السابق" else "إلغاء")
        }

        Button(
            onClick = {
                when (step) {
                    1 -> {
                        if (currentPin.length == FinancialPrivacyPinManager.PIN_LENGTH) {
                            localError = null
                            step = 2
                        }
                    }
                    2 -> {
                        if (FinancialPrivacyPinManager.isWeakPin(newPin)) {
                            localError = "هذا الرمز ضعيف ويسهل تخمينه. اختر 6 أرقام غير متكررة أو متسلسلة."
                        } else if (newPin == currentPin) {
                            localError = "يجب أن يختلف الرمز الجديد عن الرمز الحالي."
                        } else {
                            localError = null
                            step = 3
                        }
                    }
                    else -> {
                        if (newPin != confirmPin) {
                            localError = "الرمزان الجديدان غير متطابقين."
                            confirmPin = ""
                        } else {
                            localError = null
                            onSubmit(currentPin, newPin, confirmPin)
                        }
                    }
                }
            },
            enabled = !isLockedOut && activePin.length == FinancialPrivacyPinManager.PIN_LENGTH,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .weight(1.2f)
                .heightIn(min = 48.dp)
                .testTag("pin_submit_btn")
        ) {
            Text(if (step < 3) "التالي" else "تحديث الرمز")
        }
    }

    TextButton(
        onClick = {
            currentPin = ""
            newPin = ""
            confirmPin = ""
            onForgotPin()
        },
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("pin_forgot_btn")
    ) {
        Text("نسيت الرمز الحالي؟")
    }
}

@Composable
private fun ColumnScope.ForgotPinReauthDialogContent(
    email: String?,
    unavailableReason: String?,
    isVerifying: Boolean,
    error: String?,
    onVerify: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    IconBadge(icon = Icons.Default.LockReset)
    Text(
        text = "إعادة التحقق من حساب المدرس",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center
    )

    if (unavailableReason != null) {
        Text(
            text = unavailableReason,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center
        )
    } else {
        Text(
            text = "لإعادة ضبط رمز الخصوصية، أدخل كلمة مرور حسابك المسجّل (${email.orEmpty()}) لتأكيد هويتك.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("كلمة المرور") },
            singleLine = true,
            enabled = !isVerifying,
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                        imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (showPassword) "إخفاء كلمة المرور" else "إظهار كلمة المرور"
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("reauth_password_input")
        )
    }

    if (!error.isNullOrBlank()) {
        PinErrorBanner(error)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TextButton(
            onClick = {
                password = ""
                onDismiss()
            },
            enabled = !isVerifying,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
        ) {
            Text("إغلاق")
        }

        if (unavailableReason == null) {
            Button(
                onClick = { onVerify(password) },
                enabled = !isVerifying && password.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1.4f)
                    .heightIn(min = 48.dp)
                    .testTag("reauth_verify_btn")
            ) {
                if (isVerifying) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text("تحقق وأعد ضبط الرمز")
            }
        }
    }
}

@Composable
private fun PinDialogShell(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 380.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = content
                )
            }
        }
    }
}

@Composable
private fun IconBadge(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun PinDotsRow(
    enteredCount: Int,
    modifier: Modifier = Modifier
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = modifier
                .padding(vertical = 4.dp)
                .semantics {
                    contentDescription = "تم إدخال $enteredCount من أصل 6 خانات"
                },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(FinancialPrivacyPinManager.PIN_LENGTH) { index ->
                val filled = index < enteredCount
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(
                            if (filled) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                        .border(
                            width = 1.5.dp,
                            color = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            shape = CircleShape
                        )
                )
            }
        }
    }
}

@Composable
private fun PinErrorBanner(message: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pin_error_banner")
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun NumericPinPad(
    enabled: Boolean,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit
) {
    val rows = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9')
    )
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            rows.forEach { rowDigits ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rowDigits.forEach { digit ->
                        KeypadDigitButton(
                            digit = digit,
                            enabled = enabled,
                            onClick = { onDigit(digit) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onClear,
                    enabled = enabled,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("pin_key_clear")
                ) {
                    Text("مسح", style = MaterialTheme.typography.labelLarge)
                }
                KeypadDigitButton(
                    digit = '0',
                    enabled = enabled,
                    onClick = { onDigit('0') },
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = onBackspace,
                    enabled = enabled,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("pin_key_backspace")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Backspace,
                        contentDescription = "حذف رقم",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun KeypadDigitButton(
    digit: Char,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .height(50.dp)
            .testTag("pin_key_$digit")
    ) {
        Text(
            text = digit.toString(),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
    }
}
