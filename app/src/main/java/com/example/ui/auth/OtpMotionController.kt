package com.example.ui.auth

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Event-driven finite motion controller for the 8-arc "Verification Seal" OTP design.
 * All coroutines run inside composition-scoped LaunchedEffects so they cancel cleanly
 * when the screen leaves composition.
 */
internal class OtpMotionController(val length: Int = OtpInputState.DEFAULT_LENGTH) {
    val arcFills: List<Animatable<Float, AnimationVector1D>> =
        List(length) { Animatable(0f) }

    val nextArcPulse = Animatable(0f)
    val centerDigitScale = Animatable(1f)
    val centerDigitAlpha = Animatable(0f)
    val centerDigitOffsetYDp = Animatable(0f)

    // Verification state
    val verifyBreath = Animatable(1f)
    val verifyOrbitAngle = Animatable(0f)

    // Success sequence (~1.2s total)
    val successWave = Animatable(0f)
    val gapCloseProgress = Animatable(0f)
    val digitsCollapseProgress = Animatable(0f)
    val checkTrimProgress = Animatable(0f)
    val rippleProgress = Animatable(0f)
    val successBurstAlpha = Animatable(0f)

    // Error sequence (~0.9s total)
    val errorTintProgress = Animatable(0f)
    val errorShakeDp = Animatable(0f)
    val errorBurstDp = Animatable(0f)
    val errorXAlpha = Animatable(0f)

    private var previousCount = 0

    suspend fun updateTyping(
        count: Int,
        reduceMotion: Boolean,
        isVerifying: Boolean,
        isSuccess: Boolean
    ) {
        if (isVerifying || isSuccess) return
        val bounded = count.coerceIn(0, length)
        val oldCount = previousCount
        previousCount = bounded

        if (reduceMotion) {
            arcFills.forEachIndexed { idx, anim ->
                anim.snapTo(if (idx < bounded) 1f else 0f)
            }
            nextArcPulse.snapTo(0f)
            centerDigitScale.snapTo(1f)
            centerDigitAlpha.snapTo(if (bounded > 0) 1f else 0f)
            centerDigitOffsetYDp.snapTo(0f)
            errorTintProgress.snapTo(0f)
            errorShakeDp.snapTo(0f)
            errorBurstDp.snapTo(0f)
            errorXAlpha.snapTo(0f)
            return
        }

        val increasing = bounded > oldCount
        coroutineScope {
            // Update filled/emptied arcs with spring motion.
            for (i in 0 until length) {
                val target = if (i < bounded) 1f else 0f
                val anim = arcFills[i]
                if (anim.targetValue != target) {
                    launch {
                        if (increasing && bounded - oldCount > 1 && i in oldCount until bounded) {
                            delay((i - oldCount) * 32L)
                        }
                        anim.animateTo(
                            target,
                            spring(
                                dampingRatio = if (increasing) 0.62f else 0.85f,
                                stiffness = if (increasing) 520f else 680f
                            )
                        )
                    }
                }
            }

            // Center digit pop (scale + fade) and slight settle down.
            if (bounded > 0) {
                launch {
                    centerDigitScale.snapTo(if (increasing) 0.58f else 0.88f)
                    centerDigitAlpha.snapTo(if (increasing) 0f else 0.7f)
                    centerDigitOffsetYDp.snapTo(if (increasing) -6f else 6f)
                    coroutineScope {
                        launch {
                            centerDigitAlpha.animateTo(1f, tween(if (increasing) 130 else 100))
                        }
                        launch {
                            centerDigitScale.animateTo(
                                1.12f,
                                spring(dampingRatio = 0.52f, stiffness = 620f)
                            )
                            centerDigitScale.animateTo(
                                1f,
                                spring(dampingRatio = 0.75f, stiffness = 500f)
                            )
                        }
                        launch {
                            centerDigitOffsetYDp.animateTo(
                                0f,
                                tween(180, easing = FastOutSlowInEasing)
                            )
                        }
                    }
                }
            } else {
                launch { centerDigitAlpha.animateTo(0f, tween(110)) }
                launch { centerDigitScale.animateTo(0.7f, tween(110)) }
            }

            // Brief finite pulse on the next unfilled arc (never infinite).
            if (bounded < length) {
                launch {
                    nextArcPulse.snapTo(0f)
                    nextArcPulse.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
                    nextArcPulse.animateTo(0f, tween(220, easing = FastOutSlowInEasing))
                }
            } else {
                launch { nextArcPulse.animateTo(0f, tween(100)) }
            }
        }
    }

    suspend fun runVerifyingLoop(reduceMotion: Boolean) {
        if (reduceMotion) {
            verifyBreath.snapTo(1f)
            verifyOrbitAngle.snapTo(0f)
            return
        }
        coroutineScope {
            launch {
                while (true) {
                    verifyBreath.animateTo(1.035f, tween(520, easing = FastOutSlowInEasing))
                    verifyBreath.animateTo(0.985f, tween(520, easing = FastOutSlowInEasing))
                }
            }
            launch {
                while (true) {
                    verifyOrbitAngle.snapTo(0f)
                    verifyOrbitAngle.animateTo(360f, tween(980, easing = LinearEasing))
                }
            }
        }
    }

    suspend fun resetVerifying() {
        verifyBreath.animateTo(1f, tween(140))
        verifyOrbitAngle.snapTo(0f)
    }

    /**
     * Full ~1.2s success sequence triggered strictly after server confirmation.
     */
    suspend fun playSuccessSequence(reduceMotion: Boolean) {
        if (reduceMotion) {
            arcFills.forEach { it.snapTo(1f) }
            successWave.snapTo(1f)
            gapCloseProgress.snapTo(1f)
            digitsCollapseProgress.snapTo(1f)
            checkTrimProgress.snapTo(1f)
            rippleProgress.snapTo(1f)
            successBurstAlpha.snapTo(0f)
            return
        }

        // Fill all arcs before wave.
        arcFills.forEach { it.snapTo(1f) }
        coroutineScope {
            // 1. Light wave across arcs (0..320ms)
            launch {
                successWave.snapTo(0f)
                successWave.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
            }
            // 2. Gaps close into a complete circle (180..480ms)
            launch {
                delay(180)
                gapCloseProgress.snapTo(0f)
                gapCloseProgress.animateTo(1f, tween(300, easing = FastOutSlowInEasing))
            }
            // 3. Digits pull toward center and fade out (220..520ms)
            launch {
                delay(220)
                digitsCollapseProgress.snapTo(0f)
                digitsCollapseProgress.animateTo(1f, tween(300, easing = FastOutSlowInEasing))
            }
            // 4. Checkmark drawn with PathMeasure.getPosTan() comet head (460..920ms)
            launch {
                delay(460)
                checkTrimProgress.snapTo(0f)
                checkTrimProgress.animateTo(1f, tween(460, easing = FastOutSlowInEasing))
            }
            // 5. Calm particle burst + outward ripple (760..1200ms)
            launch {
                delay(760)
                rippleProgress.snapTo(0f)
                successBurstAlpha.snapTo(1f)
                coroutineScope {
                    launch {
                        rippleProgress.animateTo(1f, tween(440, easing = FastOutSlowInEasing))
                    }
                    launch {
                        successBurstAlpha.animateTo(0f, tween(440, easing = FastOutSlowInEasing))
                    }
                }
            }
        }
    }

    /**
     * ~0.9s error sequence. Always repeatable on every failed attempt.
     */
    suspend fun playErrorSequence(reduceMotion: Boolean, onDrainComplete: () -> Unit) {
        if (reduceMotion) {
            errorTintProgress.snapTo(1f)
            errorXAlpha.snapTo(1f)
            delay(260)
            errorXAlpha.snapTo(0f)
            errorTintProgress.snapTo(0f)
            arcFills.forEach { it.snapTo(0f) }
            centerDigitAlpha.snapTo(0f)
            previousCount = 0
            onDrainComplete()
            return
        }

        coroutineScope {
            // 1. Tint arcs to error color
            launch {
                errorTintProgress.snapTo(0f)
                errorTintProgress.animateTo(1f, tween(120))
            }
            // 2. Damped horizontal shake
            launch {
                for (offset in listOf(-10f, 9f, -6f, 4f, -2f, 0f)) {
                    errorShakeDp.animateTo(offset, tween(65))
                }
            }
            // 3. Arcs fracture outward slightly then return
            launch {
                errorBurstDp.animateTo(7f, tween(130, easing = FastOutSlowInEasing))
                errorBurstDp.animateTo(0f, spring(dampingRatio = 0.58f, stiffness = 420f))
            }
            // 4. Momentary X in center
            launch {
                delay(80)
                errorXAlpha.animateTo(1f, tween(120))
                delay(240)
                errorXAlpha.animateTo(0f, tween(160))
            }
            // 5. Reverse-drain arcs
            launch {
                delay(420)
                for (i in (length - 1) downTo 0) {
                    launch {
                        delay(((length - 1) - i) * 38L)
                        arcFills[i].animateTo(0f, tween(140))
                    }
                }
                centerDigitAlpha.animateTo(0f, tween(140))
            }
        }
        delay(200)
        errorTintProgress.animateTo(0f, tween(180))
        previousCount = 0
        onDrainComplete()
    }
}

@Composable
internal fun rememberOtpMotionController(
    count: Int,
    length: Int,
    reduceMotion: Boolean,
    isVerifying: Boolean,
    isSuccess: Boolean
): OtpMotionController {
    val controller = remember(length) { OtpMotionController(length) }
    LaunchedEffect(count, reduceMotion, isVerifying, isSuccess) {
        controller.updateTyping(
            count = count,
            reduceMotion = reduceMotion,
            isVerifying = isVerifying,
            isSuccess = isSuccess
        )
    }
    LaunchedEffect(isVerifying, reduceMotion) {
        if (isVerifying) {
            controller.runVerifyingLoop(reduceMotion)
        } else {
            controller.resetVerifying()
        }
    }
    return controller
}
