package com.example.ui.auth

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

@Composable
internal fun StrandOtpInput(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    isError: Boolean,
    reduceMotion: Boolean,
    shakeKey: String?,
    modifier: Modifier = Modifier,
    length: Int = SIGNUP_EMAIL_OTP_LENGTH
) {
    val colors = MaterialTheme.colorScheme
    val focusRequester = remember { FocusRequester() }
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val motion = rememberOtpMotionController(value.length, length, reduceMotion)
    val shakeOffset = remember { Animatable(0f) }
    var fieldValue by remember { mutableStateOf(TextFieldValue(value, selection = TextRange(value.length))) }
    var displayedValue by remember { mutableStateOf(value) }
    var previousText by remember { mutableStateOf(value) }
    var pasteGeneration by remember { mutableIntStateOf(0) }

    LaunchedEffect(value) {
        if (value.length - previousText.length > 1) pasteGeneration++
        previousText = value
    }

    LaunchedEffect(value) {
        if (fieldValue.text != value) {
            fieldValue = TextFieldValue(value, selection = TextRange(value.length))
        }
        displayedValue = value
    }

    LaunchedEffect(shakeKey, reduceMotion) {
        if (!shakeKey.isNullOrBlank() && !reduceMotion) {
            // Small finite error shake; no repeating transition is kept alive.
            for (offset in listOf(-8f, 7f, -5f, 0f)) {
                shakeOffset.animateTo(offset, tween(80))
            }
        } else {
            shakeOffset.snapTo(0f)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
            .offset { IntOffset(with(density) { shakeOffset.value.dp.roundToPx() }, 0) }
    ) {
        val cellWidth = maxWidth / length.toFloat()

        BasicTextField(
            value = fieldValue,
            onValueChange = { next ->
                val normalized = OtpInputState.normalize(next.text, length)
                fieldValue = TextFieldValue(
                    text = normalized,
                    selection = TextRange(next.selection.start.coerceIn(0, normalized.length))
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
            enabled = enabled,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
            cursorBrush = SolidColor(Color.Transparent),
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .semantics {
                    contentDescription = "رمز التحقق، ${value.length} من ${length} أرقام"
                }
                .testTag("signup_otp_input"),
            decorationBox = { innerTextField ->
                Box(Modifier.fillMaxSize()) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Canvas(Modifier.fillMaxSize()) {
                        val firstCenter = Offset(cellWidth.toPx() / 2f, size.height / 2f)
                        val lastCenter = Offset(
                            cellWidth.toPx() * (length - 0.5f),
                            size.height / 2f
                        )
                        val trackColor = colors.outlineVariant.copy(alpha = 0.8f)
                        val accent = if (isError) colors.error else colors.primary
                        drawLine(
                            color = trackColor,
                            start = firstCenter,
                            end = lastCenter,
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )

                        val lineEndX = firstCenter.x + (lastCenter.x - firstCenter.x) * motion.lineProgress.value
                        if (value.isNotEmpty() || motion.lineProgress.value > 0f) {
                            drawLine(
                                color = accent,
                                start = firstCenter,
                                end = Offset(lineEndX, firstCenter.y),
                                strokeWidth = 3.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                            val headProgress = motion.cometProgress.value
                            val headX = firstCenter.x + (lastCenter.x - firstCenter.x) * headProgress
                            val headCenter = Offset(
                                (headX + motion.headOvershootDp.value.dp.toPx()).coerceIn(6.dp.toPx(), size.width - 6.dp.toPx()),
                                firstCenter.y
                            )
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(accent.copy(alpha = 0.38f), accent.copy(alpha = 0f)),
                                    center = headCenter,
                                    radius = 15.dp.toPx()
                                ),
                                radius = 15.dp.toPx(),
                                center = headCenter
                            )
                            drawCircle(accent, radius = 6.dp.toPx(), center = headCenter)

                            val pulsePosition = motion.pulseProgress.value
                            val pulseX = firstCenter.x + (lineEndX - firstCenter.x) * pulsePosition
                            val pulseAlpha = sin((pulsePosition * PI).toFloat()).coerceIn(0f, 1f)
                            if (!reduceMotion && pulseAlpha > 0f && value.length > 1) {
                                drawCircle(
                                    color = accent.copy(alpha = pulseAlpha * 0.65f),
                                    radius = 3.dp.toPx(),
                                    center = Offset(pulseX, firstCenter.y)
                                )
                            }
                        }
                    }

                    Row(Modifier.fillMaxSize()) {
                        repeat(length) { index ->
                            val digit = displayedValue.getOrNull(index)?.toString().orEmpty()
                            OtpDigitSlot(
                                digit = digit,
                                index = index,
                                isActive = enabled && index == fieldValue.selection.start.coerceAtMost(length - 1),
                                primaryColor = colors.primary,
                                errorColor = colors.error,
                                surfaceColor = colors.surface,
                                textColor = colors.onSurface,
                                reduceMotion = reduceMotion,
                                isError = isError,
                                pasteGeneration = pasteGeneration,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(60.dp)
                                    .clickable(enabled = enabled) {
                                        fieldValue = TextFieldValue(
                                            text = value,
                                            selection = TextRange(index.coerceAtMost(value.length))
                                        )
                                        focusRequester.requestFocus()
                                    }
                            )
                        }
                    }

                    // Keep the actual text field attached for keyboard input and native paste.
                    Box(Modifier.size(1.dp).alpha(0f)) { innerTextField() }
                    }
                }
            }
        )
    }
}

@Composable
private fun OtpDigitSlot(
    digit: String,
    index: Int,
    isActive: Boolean,
    primaryColor: Color,
    errorColor: Color,
    surfaceColor: Color,
    textColor: Color,
    reduceMotion: Boolean,
    isError: Boolean,
    pasteGeneration: Int,
    modifier: Modifier = Modifier
) {
    val scale = remember { Animatable(1f) }
    val digitAlpha = remember { Animatable(if (digit.isEmpty()) 0f else 1f) }
    var visibleDigit by remember { mutableStateOf(digit) }
    var appliedPasteGeneration by remember { mutableIntStateOf(0) }

    LaunchedEffect(digit, reduceMotion, pasteGeneration, isActive) {
        if (reduceMotion) {
            visibleDigit = digit
            scale.snapTo(1f)
            digitAlpha.snapTo(if (digit.isEmpty()) 0f else 1f)
        } else if (digit.isNotEmpty()) {
            val staggerForPaste = pasteGeneration != appliedPasteGeneration
            if (staggerForPaste) {
                delay(index * 40L)
                appliedPasteGeneration = pasteGeneration
            }
            visibleDigit = digit
            scale.snapTo(0.6f)
            digitAlpha.snapTo(0f)
            coroutineScope {
                launch { digitAlpha.animateTo(1f, tween(120)) }
                launch {
                    scale.animateTo(1.08f, spring(dampingRatio = 0.55f, stiffness = 650f))
                    scale.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 550f))
                }
            }
        } else {
            digitAlpha.animateTo(0f, tween(100))
            visibleDigit = ""
            if (isActive) {
                scale.animateTo(1.05f, spring(dampingRatio = 0.55f, stiffness = 700f))
                scale.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 600f))
            } else {
                scale.snapTo(1f)
            }
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
                .clip(RoundedCornerShape(11.dp))
                .background(if (isActive) primaryColor.copy(alpha = 0.12f) else surfaceColor)
                .border(
                    width = if (isError) 1.5.dp else 1.dp,
                    color = when {
                        isError -> errorColor
                        digit.isNotEmpty() || isActive -> primaryColor
                        else -> MaterialTheme.colorScheme.outlineVariant
                    },
                    shape = RoundedCornerShape(11.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = visibleDigit,
                color = textColor,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.graphicsLayer { alpha = digitAlpha.value }
            )
        }
    }
}
