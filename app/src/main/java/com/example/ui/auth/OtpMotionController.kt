package com.example.ui.auth

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Event-driven motion for the Strand OTP path. Animations are finite and are cancelled
 * automatically with the composable's LaunchedEffect when the screen leaves composition.
 */
internal class OtpMotionController {
    val lineProgress = Animatable(0f)
    val cometProgress = Animatable(0f)
    val pulseProgress = Animatable(1f)
    val headOvershootDp = Animatable(0f)

    private var previousCount = 0

    suspend fun update(count: Int, length: Int, reduceMotion: Boolean) {
        val boundedCount = count.coerceIn(0, length)
        val target = if (boundedCount <= 1 || length <= 1) {
            0f
        } else {
            (boundedCount - 1).toFloat() / (length - 1).toFloat()
        }
        val oldCount = previousCount
        val increasing = boundedCount > oldCount

        fun positionFor(step: Int): Float = if (step <= 1 || length <= 1) {
            0f
        } else {
            (step - 1).toFloat() / (length - 1).toFloat()
        }

        if (reduceMotion) {
            lineProgress.snapTo(target)
            cometProgress.snapTo(target)
            pulseProgress.snapTo(1f)
            headOvershootDp.snapTo(0f)
        } else if (boundedCount != previousCount) {
            coroutineScope {
                launch {
                    if (increasing && boundedCount - oldCount > 1) {
                        lineProgress.snapTo(positionFor(oldCount))
                        for (step in (oldCount + 1)..boundedCount) {
                            lineProgress.animateTo(positionFor(step), tween(40))
                        }
                    } else {
                        lineProgress.animateTo(
                            target,
                            spring(dampingRatio = 0.86f, stiffness = 420f)
                        )
                    }
                }
                launch {
                    if (increasing && boundedCount - oldCount > 1) {
                        cometProgress.snapTo(positionFor(oldCount))
                        for (step in (oldCount + 1)..boundedCount) {
                            cometProgress.animateTo(
                                (positionFor(step) + 0.025f).coerceAtMost(1f),
                                spring(dampingRatio = 0.72f, stiffness = 620f)
                            )
                        }
                    } else {
                        val lead = if (increasing) (target + 0.025f).coerceAtMost(1f) else target
                        cometProgress.animateTo(
                            lead,
                            spring(dampingRatio = 0.72f, stiffness = 620f)
                        )
                    }
                }
                launch {
                    pulseProgress.snapTo(if (increasing) 0f else 1f)
                    pulseProgress.animateTo(
                        if (increasing) 1f else 0f,
                        tween(if (increasing) 220 else 160)
                    )
                }
                if (increasing) {
                    launch {
                        headOvershootDp.animateTo(3f, tween(70))
                        headOvershootDp.animateTo(
                            0f,
                            spring(dampingRatio = 0.52f, stiffness = 700f)
                        )
                    }
                } else {
                    launch { headOvershootDp.animateTo(0f, tween(80)) }
                }
            }
        }

        previousCount = boundedCount
    }
}

@Composable
internal fun rememberOtpMotionController(
    count: Int,
    length: Int,
    reduceMotion: Boolean
): OtpMotionController {
    val controller = remember { OtpMotionController() }
    LaunchedEffect(count, length, reduceMotion) {
        controller.update(count, length, reduceMotion)
    }
    return controller
}
