package com.example.ui.auth

import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.tooling.preview.Preview
import android.content.res.Configuration
import com.example.ui.theme.StudentManagerTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun EmailOtpVerificationScreen(
    email: String,
    phone: String? = null,
    code: String,
    isLoading: Boolean,
    errorMessage: String?,
    noticeMessage: String?,
    verified: Boolean,
    activationPending: Boolean = false,
    feedbackKind: OtpFeedbackKind = OtpFeedbackKind.NONE,
    errorGeneration: Int = 0,
    resendAvailableAtMs: Long = 0L,
    onCodeChange: (String) -> Unit,
    onVerify: () -> Unit,
    onResend: () -> Unit,
    onChangeEmail: () -> Unit = {},
    onClearErrorCode: () -> Unit = {},
    onAnimationFinished: () -> Unit,
    isPasswordRecovery: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val palette = rememberRegistrationPalette()
    val context = LocalContext.current
    val reduceMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f || Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.TRANSITION_ANIMATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }

    // Track remaining resend cooldown from an absolute epoch timestamp; cap at RESEND_COOLDOWN_MS
    // so rolling the device clock backwards cannot lock the resend button indefinitely.
    var remainingSeconds by remember(resendAvailableAtMs) {
        mutableIntStateOf(
            (((resendAvailableAtMs - System.currentTimeMillis()).coerceIn(0L, OtpInputState.RESEND_COOLDOWN_MS)) / 1000L).toInt()
        )
    }
    LaunchedEffect(resendAvailableAtMs) {
        while (true) {
            val leftMs = (resendAvailableAtMs - System.currentTimeMillis()).coerceIn(0L, OtpInputState.RESEND_COOLDOWN_MS)
            remainingSeconds = ((leftMs + 999L) / 1000L).toInt()
            if (leftMs <= 0L) break
            delay(500L)
        }
    }

    // Auto-verify once when code hits 8 digits; rememberSaveable prevents duplicate submission on rotation.
    var lastAutoSubmittedCode by rememberSaveable { mutableStateOf<String?>(null) }
    var focusTrigger by remember { mutableIntStateOf(0) }
    var successFinished by remember(verified) { mutableStateOf(false) }

    LaunchedEffect(code, isLoading, verified, feedbackKind) {
        if (code.length < OtpInputState.DEFAULT_LENGTH) {
            lastAutoSubmittedCode = null
        } else if (
            !verified &&
            !isLoading &&
            feedbackKind == OtpFeedbackKind.NONE &&
            OtpInputState.isComplete(code, OtpInputState.DEFAULT_LENGTH) &&
            lastAutoSubmittedCode != code
        ) {
            lastAutoSubmittedCode = code
            onVerify()
        }
    }

    LaunchedEffect(successFinished, verified) {
        if (verified && successFinished) {
            delay(420)
            onAnimationFinished()
        }
    }

    val maskedDestination = remember(email, phone) {
        phone?.takeIf { it.isNotBlank() }?.let(OtpInputState::maskPhone)
            ?: OtpInputState.maskEmail(email)
    }
    val isOffline = feedbackKind == OtpFeedbackKind.OFFLINE
    val isRateLimited = feedbackKind == OtpFeedbackKind.RATE_LIMITED

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.outlineVariant),
                shadowElevation = if (colors.background.luminance() < 0.5f) 0.dp else 5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = colors.primary.copy(alpha = 0.10f),
                        modifier = Modifier.size(56.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Chat,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = if (isPasswordRecovery) "استعادة كلمة المرور" else "تأكيد الحساب",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = colors.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (isPasswordRecovery) {
                            "أرسلنا رمز استعادة مكوّنًا من ${OtpInputState.DEFAULT_LENGTH} أرقام إلى"
                        } else {
                            "أرسلنا رمز تحقق مكوّنًا من ${OtpInputState.DEFAULT_LENGTH} أرقام إلى واتساب"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = maskedDestination,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = colors.primary,
                        textAlign = TextAlign.Center
                    )
                    TextButton(
                        onClick = onChangeEmail,
                        enabled = !isLoading && !verified && !activationPending
                    ) {
                        Text(
                            text = if (isPasswordRecovery) "العودة لتغيير البريد الإلكتروني" else "تعديل بيانات التسجيل",
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Spacer(Modifier.height(8.dp))

                    VerificationSealOtpInput(
                        value = code,
                        onValueChange = onCodeChange,
                        enabled = !isLoading && !verified && !activationPending,
                        isVerifying = isLoading,
                        isSuccess = verified,
                        errorGeneration = errorGeneration,
                        reduceMotion = reduceMotion,
                        successColor = palette.emerald,
                        onErrorDrainComplete = {
                            onClearErrorCode()
                            focusTrigger += 1
                        },
                        onSuccessAnimationFinished = {
                            successFinished = true
                        },
                        length = OtpInputState.DEFAULT_LENGTH,
                        focusTrigger = focusTrigger
                    )

                    Spacer(Modifier.height(16.dp))

                    if (verified) {
                        Text(
                            text = "تم التحقق",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            color = palette.emerald,
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            }
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (isPasswordRecovery) {
                                "جارٍ فتح شاشة تعيين كلمة المرور الجديدة…"
                            } else {
                                "جارٍ فتح حسابك في مدار…"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    } else {
                        when {
                            !errorMessage.isNullOrBlank() -> {
                                Text(
                                    text = errorMessage,
                                    color = if (isOffline) colors.secondary else colors.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics { liveRegion = LiveRegionMode.Polite }
                                )
                            }
                            !noticeMessage.isNullOrBlank() -> {
                                Text(
                                    text = noticeMessage,
                                    color = colors.secondary,
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics { liveRegion = LiveRegionMode.Polite }
                                )
                            }
                            activationPending -> {
                                Text(
                                    text = "تم قبول رمز التحقق بالفعل. لا تحتاج لإدخاله مرة أخرى؛ أكمل تفعيل الحساب من الزر بالأسفل.",
                                    color = colors.secondary,
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics { liveRegion = LiveRegionMode.Polite }
                                )
                            }
                            else -> {
                                Text(
                                    text = "اكتب الرمز كما وصلك في رسالة واتساب",
                                    color = colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        Button(
                            onClick = {
                                if (!isLoading && (activationPending || OtpInputState.isComplete(code, OtpInputState.DEFAULT_LENGTH))) {
                                    lastAutoSubmittedCode = code
                                    onVerify()
                                }
                            },
                            enabled = !isLoading &&
                                (!isRateLimited || activationPending) &&
                                (activationPending || OtpInputState.isComplete(code, OtpInputState.DEFAULT_LENGTH)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(15.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary,
                                disabledContainerColor = colors.surfaceVariant
                            )
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = colors.onPrimary,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text(
                                    text = when {
                                        activationPending -> "إكمال تفعيل الحساب"
                                        isOffline -> "إعادة المحاولة"
                                        isPasswordRecovery -> "تأكيد الرمز"
                                        else -> "تأكيد الرمز"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        val canResend = !isLoading && !activationPending && remainingSeconds <= 0
                        TextButton(
                            onClick = onResend,
                            enabled = canResend
                        ) {
                            Text(
                                text = when {
                                    activationPending -> "تم تأكيد الحساب — لا تحتاج رمزًا جديدًا"
                                    remainingSeconds > 0 -> "إعادة إرسال الرمز بعد $remainingSeconds ثانية"
                                    else -> "إعادة إرسال الرمز"
                                },
                                color = if (canResend) colors.primary else colors.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = if (isPasswordRecovery) {
                    "لم تجد رمز الاستعادة؟ راجع مجلد الرسائل غير المرغوب فيها."
                } else {
                    "لم تصلك الرسالة؟ تأكد من اتصال واتساب ثم أعد الإرسال بعد انتهاء العداد."
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Preview(name = "OTP Typing - Light 320dp", widthDp = 320, showBackground = true)
@Preview(name = "OTP Typing - Dark 320dp", widthDp = 320, showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun EmailOtpTypingPreview() {
    StudentManagerTheme {
        EmailOtpVerificationScreen(
            email = "teacher@madar.app",
            code = "1234",
            isLoading = false,
            errorMessage = null,
            noticeMessage = null,
            verified = false,
            resendAvailableAtMs = System.currentTimeMillis() + 45_000L,
            onCodeChange = {},
            onVerify = {},
            onResend = {},
            onAnimationFinished = {}
        )
    }
}

@Preview(name = "OTP Verifying - Light 320dp", widthDp = 320, showBackground = true)
@Preview(name = "OTP Verifying - Dark 320dp", widthDp = 320, showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun EmailOtpVerifyingPreview() {
    StudentManagerTheme {
        EmailOtpVerificationScreen(
            email = "teacher@madar.app",
            code = "12345678",
            isLoading = true,
            errorMessage = null,
            noticeMessage = null,
            verified = false,
            onCodeChange = {},
            onVerify = {},
            onResend = {},
            onAnimationFinished = {}
        )
    }
}

@Preview(name = "OTP Error - Light 320dp", widthDp = 320, showBackground = true)
@Preview(name = "OTP Error - Dark 320dp", widthDp = 320, showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun EmailOtpErrorPreview() {
    StudentManagerTheme {
        EmailOtpVerificationScreen(
            email = "teacher@madar.app",
            code = "12345678",
            isLoading = false,
            errorMessage = "الكود غير صحيح أو انتهت صلاحيته. تحقق من الرمز أو أعد إرسال رمز جديد.",
            noticeMessage = null,
            verified = false,
            feedbackKind = OtpFeedbackKind.INVALID_OR_EXPIRED,
            errorGeneration = 1,
            onCodeChange = {},
            onVerify = {},
            onResend = {},
            onAnimationFinished = {}
        )
    }
}

@Preview(name = "OTP Offline - Light 320dp", widthDp = 320, showBackground = true)
@Preview(name = "OTP Offline - Dark 320dp", widthDp = 320, showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun EmailOtpOfflinePreview() {
    StudentManagerTheme {
        EmailOtpVerificationScreen(
            email = "teacher@madar.app",
            code = "12345678",
            isLoading = false,
            errorMessage = "انقطع الاتصال بالإنترنت. تحقق من الشبكة واضغط «إعادة المحاولة».",
            noticeMessage = null,
            verified = false,
            feedbackKind = OtpFeedbackKind.OFFLINE,
            onCodeChange = {},
            onVerify = {},
            onResend = {},
            onAnimationFinished = {}
        )
    }
}

@Preview(name = "OTP Success - Light 320dp", widthDp = 320, showBackground = true)
@Preview(name = "OTP Success - Dark 320dp", widthDp = 320, showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun EmailOtpSuccessPreview() {
    StudentManagerTheme {
        EmailOtpVerificationScreen(
            email = "teacher@madar.app",
            code = "12345678",
            isLoading = false,
            errorMessage = null,
            noticeMessage = null,
            verified = true,
            onCodeChange = {},
            onVerify = {},
            onResend = {},
            onAnimationFinished = {}
        )
    }
}
