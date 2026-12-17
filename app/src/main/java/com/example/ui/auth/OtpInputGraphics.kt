package com.example.ui.auth

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Unconventional "Verification Seal" OTP input:
 * - Circular ring of 8 arcs with a wider gap between the first 4 and last 4.
 * - No rectangular boxes or underlines.
 * - Last entered digit rendered large in the center.
 * - Full code displayed beneath in two groups (4 + 4) with subtle dots for remaining digits.
 * - Single hidden BasicTextField supporting paste, Arabic/Persian numerals, and LTR order.
 */
@Composable
internal fun VerificationSealOtpInput(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    isVerifying: Boolean,
    isSuccess: Boolean,
    errorGeneration: Int,
    reduceMotion: Boolean,
    successColor: Color,
    onErrorDrainComplete: () -> Unit,
    onSuccessAnimationFinished: () -> Unit,
    modifier: Modifier = Modifier,
    length: Int = OtpInputState.DEFAULT_LENGTH,
    focusTrigger: Int = 0
) {
    val colors = MaterialTheme.colorScheme
    val focusRequester = remember { FocusRequester() }
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val motion = rememberOtpMotionController(
        count = value.length,
        length = length,
        reduceMotion = reduceMotion,
        isVerifying = isVerifying,
        isSuccess = isSuccess
    )
    var fieldValue by remember {
        mutableStateOf(TextFieldValue(value, selection = TextRange(value.length)))
    }
    var lastErrorGen by remember { mutableStateOf(errorGeneration) }

    LaunchedEffect(value) {
        if (fieldValue.text != value) {
            fieldValue = TextFieldValue(value, selection = TextRange(value.length))
        }
    }

    LaunchedEffect(focusTrigger, enabled) {
        if (enabled && focusTrigger > 0) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    LaunchedEffect(errorGeneration, reduceMotion) {
        if (errorGeneration > lastErrorGen) {
            lastErrorGen = errorGeneration
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            motion.playErrorSequence(reduceMotion) {
                onErrorDrainComplete()
                runCatching { focusRequester.requestFocus() }
            }
        }
    }

    LaunchedEffect(isSuccess, reduceMotion) {
        if (isSuccess) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            motion.playSuccessSequence(reduceMotion)
            onSuccessAnimationFinished()
        }
    }

    val lastDigit = value.lastOrNull()?.toString().orEmpty()

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(188.dp)
                .offset {
                    IntOffset(with(density) { motion.errorShakeDp.value.dp.roundToPx() }, 0)
                }
                .clickable(
                    enabled = enabled && !isVerifying && !isSuccess,
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() }
                ) {
                    runCatching { focusRequester.requestFocus() }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokePx = 6.dp.toPx()
                val burstPx = motion.errorBurstDp.value.dp.toPx()
                val breathScale = motion.verifyBreath.value
                val baseRadius = (size.minDimension / 2f - strokePx - 14.dp.toPx()) * breathScale
                val cx = size.width / 2f
                val cy = size.height / 2f

                val smallGap = 6.5f * (1f - motion.gapCloseProgress.value)
                val groupGap = 18f * (1f - motion.gapCloseProgress.value)
                val totalGap = smallGap * 6f + groupGap * 2f
                val sweepPerArc = (360f - totalGap) / length.toFloat()

                val trackColor = colors.outlineVariant.copy(alpha = 0.55f)
                val activeBaseColor = lerp(
                    colors.primary,
                    colors.error,
                    motion.errorTintProgress.value
                )
                val arcAccent = lerp(
                    activeBaseColor,
                    successColor,
                    motion.successWave.value
                )

                var startAngle = -90f + groupGap / 2f
                for (i in 0 until length) {
                    val midAngleRad = ((startAngle + sweepPerArc / 2f) * PI / 180.0)
                    val dx = (cos(midAngleRad) * burstPx).toFloat()
                    val dy = (sin(midAngleRad) * burstPx).toFloat()
                    val arcTopLeft = Offset(cx - baseRadius + dx, cy - baseRadius + dy)
                    val arcSize = Size(baseRadius * 2f, baseRadius * 2f)

                    val isNextUnfilled = !isSuccess && !isVerifying && i == value.length
                    val pulseAlpha = if (isNextUnfilled) motion.nextArcPulse.value * 0.45f else 0f

                    // Track arc
                    drawArc(
                        color = if (isNextUnfilled) {
                            lerp(trackColor, colors.primary, 0.25f + pulseAlpha)
                        } else {
                            trackColor
                        },
                        startAngle = startAngle,
                        sweepAngle = sweepPerArc,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )

                    // Filled progress arc
                    val fillFraction = motion.arcFills[i].value.coerceIn(0f, 1f)
                    if (fillFraction > 0.01f) {
                        val waveBoost = if (isSuccess) {
                            val centerWave = i.toFloat() / (length - 1).coerceAtLeast(1)
                            (1f - kotlin.math.abs(motion.successWave.value - centerWave) * 2.2f)
                                .coerceIn(0f, 1f)
                        } else 0f
                        drawArc(
                            color = arcAccent,
                            startAngle = startAngle,
                            sweepAngle = sweepPerArc * fillFraction,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = Stroke(
                                width = strokePx + waveBoost * 2.5.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        )
                    }

                    startAngle += sweepPerArc + if (i == 3 || i == 7) groupGap else smallGap
                }

                // Verifying rotating light beam
                if (isVerifying) {
                    val beamTopLeft = Offset(cx - baseRadius, cy - baseRadius)
                    val beamSize = Size(baseRadius * 2f, baseRadius * 2f)
                    drawArc(
                        color = colors.primary.copy(alpha = 0.85f),
                        startAngle = motion.verifyOrbitAngle.value,
                        sweepAngle = 56f,
                        useCenter = false,
                        topLeft = beamTopLeft,
                        size = beamSize,
                        style = Stroke(width = strokePx + 2.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Error momentary X
                val xAlpha = motion.errorXAlpha.value
                if (xAlpha > 0.01f) {
                    val xHalf = 22.dp.toPx()
                    val xStroke = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(
                        color = colors.error.copy(alpha = xAlpha),
                        start = Offset(cx - xHalf, cy - xHalf),
                        end = Offset(cx + xHalf, cy + xHalf),
                        strokeWidth = xStroke.width,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = colors.error.copy(alpha = xAlpha),
                        start = Offset(cx + xHalf, cy - xHalf),
                        end = Offset(cx - xHalf, cy + xHalf),
                        strokeWidth = xStroke.width,
                        cap = StrokeCap.Round
                    )
                }

                // Success checkmark using exact PathMeasure.getPosTan() glowing head
                val checkTrim = motion.checkTrimProgress.value.coerceIn(0f, 1f)
                if (checkTrim > 0.01f) {
                    val checkPath = Path().apply {
                        moveTo(cx - 24.dp.toPx(), cy + 2.dp.toPx())
                        lineTo(cx - 6.dp.toPx(), cy + 20.dp.toPx())
                        lineTo(cx + 28.dp.toPx(), cy - 18.dp.toPx())
                    }
                    val measure = PathMeasure()
                    measure.setPath(checkPath, false)
                    val partial = Path()
                    val stopDist = measure.length * checkTrim
                    measure.getSegment(0f, stopDist, partial, true)
                    drawPath(
                        path = partial,
                        color = successColor,
                        style = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                    if (checkTrim < 0.99f) {
                        val pos = measure.getPosition(stopDist)
                        drawCircle(
                            color = successColor.copy(alpha = 0.35f),
                            radius = 11.dp.toPx(),
                            center = pos
                        )
                        drawCircle(
                            color = successColor,
                            radius = 4.5.dp.toPx(),
                            center = pos
                        )
                    }
                }

                // Outward ripple & calm particles on success
                val ripple = motion.rippleProgress.value
                val burstAlpha = motion.successBurstAlpha.value
                if (ripple > 0.01f && burstAlpha > 0.01f) {
                    drawCircle(
                        color = successColor.copy(alpha = 0.45f * burstAlpha),
                        radius = baseRadius + 24.dp.toPx() * ripple,
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.dp.toPx())
                    )
                    val particleCount = 12
                    for (p in 0 until particleCount) {
                        val angle = (p * (360.0 / particleCount)) * PI / 180.0
                        val dist = baseRadius + (8.dp.toPx() + 26.dp.toPx() * ripple)
                        val px = cx + (cos(angle) * dist).toFloat()
                        val py = cy + (sin(angle) * dist).toFloat()
                        drawCircle(
                            color = successColor.copy(alpha = 0.65f * burstAlpha),
                            radius = (3.2.dp.toPx() * (1f - ripple * 0.45f)).coerceAtLeast(1f),
                            center = Offset(px, py)
                        )
                    }
                }
            }

            // Last typed digit displayed large in center
            if (!isSuccess && motion.errorXAlpha.value < 0.1f && lastDigit.isNotEmpty()) {
                Text(
                    text = lastDigit,
                    color = if (motion.errorTintProgress.value > 0.4f) colors.error else colors.onSurface,
                    fontSize = 48.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.graphicsLayer {
                        scaleX = motion.centerDigitScale.value
                        scaleY = motion.centerDigitScale.value
                        alpha = motion.centerDigitAlpha.value * (1f - motion.digitsCollapseProgress.value)
                        translationY = with(density) { motion.centerDigitOffsetYDp.value.dp.toPx() }
                    }
                )
            } else if (!isSuccess && motion.errorXAlpha.value < 0.1f && lastDigit.isEmpty()) {
                Text(
                    text = "0/$length",
                    color = colors.onSurfaceVariant.copy(alpha = 0.55f),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            // Single hidden BasicTextField for native keyboard input, paste & TalkBack semantics
            BasicTextField(
                value = fieldValue,
                onValueChange = { next ->
                    val normalized = OtpInputState.normalize(next.text, length)
                    fieldValue = TextFieldValue(
                        text = normalized,
                        selection = TextRange(normalized.length)
                    )
                    if (normalized != value) {
                        if (normalized.length > value.length) {
                            haptics.performHapticFeedback(
                                if (normalized.length == length) HapticFeedbackType.LongPress
                                else HapticFeedbackType.TextHandleMove
                            )
                        }
                        onValueChange(normalized)
                    }
                },
                enabled = enabled && !isVerifying && !isSuccess,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
                cursorBrush = SolidColor(Color.Transparent),
                modifier = Modifier
                    .size(1.dp)
                    .alpha(0f)
                    .focusRequester(focusRequester)
                    .semantics {
                        contentDescription = "رمز التحقق، ${value.length} من $length أرقام"
                    }
                    .testTag("signup_otp_input")
            )
        }

        Spacer(Modifier.height(14.dp))

        // Full code beneath in two groups (4 + 4), soft dots for remaining digits, forced LTR
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val collapse = motion.digitsCollapseProgress.value
                        alpha = 1f - collapse
                        scaleX = 1f - collapse * 0.35f
                        scaleY = 1f - collapse * 0.35f
                        translationY = with(density) { (-collapse * 46f).dp.toPx() }
                    }
            ) {
                DigitGroupReadout(
                    value = value,
                    startIndex = 0,
                    count = 4,
                    filledColor = if (motion.errorTintProgress.value > 0.4f) colors.error else colors.onSurface,
                    dotColor = colors.outlineVariant
                )
                Spacer(Modifier.width(18.dp))
                DigitGroupReadout(
                    value = value,
                    startIndex = 4,
                    count = (length - 4).coerceAtLeast(0),
                    filledColor = if (motion.errorTintProgress.value > 0.4f) colors.error else colors.onSurface,
                    dotColor = colors.outlineVariant
                )
            }
        }
    }
}

@Composable
private fun DigitGroupReadout(
    value: String,
    startIndex: Int,
    count: Int,
    filledColor: Color,
    dotColor: Color
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(count) { offset ->
            val index = startIndex + offset
            val ch = value.getOrNull(index)
            Box(
                modifier = Modifier.width(16.dp),
                contentAlignment = Alignment.Center
            ) {
                if (ch != null) {
                    Text(
                        text = ch.toString(),
                        color = filledColor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Canvas(Modifier.size(6.dp)) {
                        drawCircle(color = dotColor)
                    }
                }
            }
        }
    }
}

/**
 * Compatibility wrapper kept so existing call sites/tests using StrandOtpInput seamlessly
 * render the new 8-arc Verification Seal input.
 */
@Composable
internal fun StrandOtpInput(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    isError: Boolean,
    reduceMotion: Boolean,
    shakeKey: String?,
    modifier: Modifier = Modifier,
    length: Int = OtpInputState.DEFAULT_LENGTH
) {
    val errGen = remember(shakeKey) { if (!shakeKey.isNullOrBlank()) 1 else 0 }
    VerificationSealOtpInput(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        isVerifying = false,
        isSuccess = false,
        errorGeneration = errGen,
        reduceMotion = reduceMotion,
        successColor = MaterialTheme.colorScheme.primary,
        onErrorDrainComplete = {},
        onSuccessAnimationFinished = {},
        modifier = modifier,
        length = length
    )
}
