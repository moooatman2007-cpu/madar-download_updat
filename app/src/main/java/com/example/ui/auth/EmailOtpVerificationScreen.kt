package com.example.ui.auth

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.outlined.Email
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
internal fun EmailOtpVerificationScreen(
    email: String,
    code: String,
    isLoading: Boolean,
    errorMessage: String?,
    noticeMessage: String?,
    verified: Boolean,
    onCodeChange: (String) -> Unit,
    onVerify: () -> Unit,
    onResend: () -> Unit,
    onAnimationFinished: () -> Unit
) {
    val palette = rememberRegistrationPalette()
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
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
    val successProgress = remember { Animatable(0f) }

    LaunchedEffect(verified, reduceMotion) {
        if (verified) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            if (reduceMotion) {
                successProgress.snapTo(1f)
            } else {
                successProgress.animateTo(1f, tween(760))
            }
            delay(350)
            onAnimationFinished()
        } else {
            successProgress.snapTo(0f)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(palette.backgroundTop, palette.backgroundBottom)
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = palette.cardSurface,
                border = androidx.compose.foundation.BorderStroke(1.dp, palette.cardBorder),
                shadowElevation = if (palette.isDark) 0.dp else 5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = palette.accentBlueSoft,
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.Email,
                                contentDescription = null,
                                tint = palette.accentBlue,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = "تأكيد البريد الإلكتروني",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = palette.textPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "أرسلنا رمز تحقق مكوّنًا من 6 أرقام إلى",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = email,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = palette.accentBlue,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(26.dp))

                    AnimatedVisibility(
                        visible = !verified,
                        enter = fadeIn(tween(140)),
                        exit = fadeOut(tween(120))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            StrandOtpInput(
                                value = code,
                                onValueChange = onCodeChange,
                                enabled = !isLoading,
                                isError = !errorMessage.isNullOrBlank(),
                                reduceMotion = reduceMotion,
                                shakeKey = errorMessage,
                                modifier = Modifier.padding(horizontal = 0.dp)
                            )
                            Spacer(Modifier.height(14.dp))
                            if (!errorMessage.isNullOrBlank()) {
                                Text(
                                    text = errorMessage,
                                    color = palette.errorText,
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics { liveRegion = LiveRegionMode.Polite }
                                )
                            } else if (!noticeMessage.isNullOrBlank()) {
                                Text(
                                    text = noticeMessage,
                                    color = palette.emerald,
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics { liveRegion = LiveRegionMode.Polite }
                                )
                            } else {
                                Text(
                                    text = "اكتب الرمز كما وصلك في رسالة البريد",
                                    color = palette.textMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center
                                )
                            }
                            Spacer(Modifier.height(22.dp))
                            Button(
                                onClick = onVerify,
                                enabled = !isLoading && OtpInputState.isComplete(code),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp),
                                shape = RoundedCornerShape(15.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.navyPrimary,
                                    contentColor = palette.navyOnPrimary,
                                    disabledContainerColor = palette.inputBorder
                                )
                            ) {
                                if (isLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = palette.navyOnPrimary,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text(
                                        text = "تأكيد البريد",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            TextButton(
                                onClick = onResend,
                                enabled = !isLoading
                            ) {
                                Text(
                                    text = "إعادة إرسال الرمز",
                                    color = palette.accentBlue
                                )
                            }
                        }
                    }

                    if (verified) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            SuccessCheckmark(
                                progress = successProgress,
                                color = palette.emerald,
                                modifier = Modifier.size(112.dp)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "تم تأكيد البريد بنجاح",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = FontWeight.Bold
                                ),
                                color = palette.emerald,
                                modifier = Modifier.semantics {
                                    liveRegion = LiveRegionMode.Polite
                                }
                            )
                            Text(
                                text = "جارٍ نقلك إلى تسجيل الدخول…",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = "لم تجد الرسالة؟ راجع مجلد الرسائل غير المرغوب فيها.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textMuted,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun SuccessCheckmark(
    progress: Animatable<Float, AnimationVector1D>,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier) {
        val currentProgress = progress.value.coerceIn(0f, 1f)
        val basePath = Path().apply {
            moveTo(size.width * 0.20f, size.height * 0.52f)
            lineTo(size.width * 0.43f, size.height * 0.72f)
            lineTo(size.width * 0.82f, size.height * 0.30f)
        }
        val measure = PathMeasure()
        measure.setPath(basePath, false)
        val drawnPath = Path()
        measure.getSegment(
            startDistance = 0f,
            stopDistance = measure.length * currentProgress,
            destination = drawnPath,
            startWithMoveTo = true
        )
        drawPath(
            path = drawnPath,
            color = color,
            style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
        )
        if (currentProgress > 0f && currentProgress < 1f) {
            val point = androidx.compose.ui.geometry.Offset(
                size.width * (0.20f + 0.62f * currentProgress),
                size.height * (0.52f - 0.12f * currentProgress)
            )
            drawCircle(color = color.copy(alpha = 0.28f), radius = 9.dp.toPx(), center = point)
        }
        if (currentProgress > 0.72f) {
            val ripple = ((currentProgress - 0.72f) / 0.28f).coerceIn(0f, 1f)
            drawCircle(
                color = color.copy(alpha = 0.18f * (1f - ripple)),
                radius = size.minDimension * (0.30f + 0.35f * ripple),
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )
        }
    }
}
