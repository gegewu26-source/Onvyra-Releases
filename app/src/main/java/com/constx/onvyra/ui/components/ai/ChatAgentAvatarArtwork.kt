package com.constx.onvyra.ui.components.ai

import android.animation.ValueAnimator
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.constx.onvyra.R
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

private const val AvatarClockPeriodMillis = 6200
private const val AvatarClockPeriodNanos = AvatarClockPeriodMillis * 1_000_000L
private const val AvatarEyeFramesPerCycle = AvatarClockPeriodMillis * 30 / 1000

internal enum class AgentAvatar(
    @DrawableRes val artwork: Int,
    private val leftEyeX: Float,
    private val rightEyeX: Float,
    private val eyeY: Float,
    private val eyeRadiusX: Float,
    private val eyeRadiusY: Float,
    val leftLid: Color,
    val rightLid: Color = leftLid,
) {
    PARENT(R.drawable.chat_agent_parent, .420f, .568f, .490f, .068f, .075f, Color(0xFF91C8AD), Color(0xFF7BBBE4)),
    WHITE(R.drawable.chat_agent_white, .420f, .562f, .492f, .065f, .076f, Color(0xFFE6DCCC)),
    RED(R.drawable.chat_agent_red, .426f, .566f, .497f, .066f, .075f, Color(0xFFF4909D)),
    ORANGE(R.drawable.chat_agent_orange, .423f, .560f, .496f, .063f, .073f, Color(0xFFF7AB70)),
    YELLOW(R.drawable.chat_agent_yellow, .425f, .568f, .497f, .066f, .077f, Color(0xFFF5DC75)),
    GREEN(R.drawable.chat_agent_green, .425f, .565f, .495f, .064f, .069f, Color(0xFFA1C895)),
    BLUE(R.drawable.chat_agent_blue, .427f, .568f, .497f, .066f, .075f, Color(0xFF93C7ED)),
    PURPLE(R.drawable.chat_agent_purple, .428f, .568f, .496f, .065f, .074f, Color(0xFFB69AD5));

    fun eyeBounds(size: Size, left: Boolean): Rect {
        val center = Offset((if (left) leftEyeX else rightEyeX) * size.width, eyeY * size.height)
        val radius = Offset(eyeRadiusX * size.width * .95f, eyeRadiusY * size.height * .95f)
        return Rect(center - radius, center + radius)
    }
}

@Composable
internal fun rememberAgentAvatarClock(animated: Boolean, trackRunning: Boolean = false): State<Float>? {
    if (!animated) return null
    val phase = remember(trackRunning) { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, phase) {
        try {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                var start = Long.MIN_VALUE
                var lastDraw = Long.MIN_VALUE
                while (isActive && ValueAnimator.areAnimatorsEnabled()) {
                    withInfiniteAnimationFrameNanos { now ->
                        if (start == Long.MIN_VALUE) start = now
                        if (lastDraw == Long.MIN_VALUE || now - lastDraw >= 16_000_000L) {
                            phase.floatValue = ((now - start) % AvatarClockPeriodNanos) / AvatarClockPeriodNanos.toFloat()
                            lastDraw = now
                        }
                    }
                }
            }
        } finally {
            phase.floatValue = 0f
        }
    }
    return phase
}

@Composable
internal fun rememberAgentEyeClock(clock: State<Float>?): State<Float>? {
    if (clock == null) return null
    return remember(clock) {
        derivedStateOf(structuralEqualityPolicy()) {
            (clock.value * AvatarEyeFramesPerCycle).toInt() / AvatarEyeFramesPerCycle.toFloat()
        }
    }
}

@Composable
internal fun AgentAvatarArtwork(
    avatar: AgentAvatar,
    modifier: Modifier = Modifier,
    clock: State<Float>? = null,
    phase: Float = 0f,
    reactingPose: (() -> AgentCharacterPose?)? = null,
) {
    Box(modifier) {
        Image(painter = painterResource(avatar.artwork), contentDescription = null, modifier = Modifier.fillMaxSize())
        if (clock == null) return@Box
        Spacer(Modifier.fillMaxSize().drawWithCache {
            val eyes = listOf(true, false).map { left ->
                val bounds = avatar.eyeBounds(size, left)
                bounds to Path().apply { addOval(bounds) }
            }
            val unit = min(size.width, size.height)
            onDrawBehind {
                val time = (clock.value + phase) % 1f
                val pose = reactingPose?.invoke()
                val blink = if (pose?.eyesClosed == true) 1f
                else (1f - abs(time - .82f) / .027f).coerceIn(0f, 1f)
                val angry = pose?.angry == true
                val actionGaze = pose?.lookDirection ?: 0f
                val idleLook = sin(time * (2f * PI.toFloat()))
                if (blink == 0f && !angry && abs(actionGaze) <= .01f && abs(idleLook) <= .78f) return@onDrawBehind
                val ambientGaze = idleLook * .012f
                val gaze = if (abs(actionGaze) > .01f) actionGaze * .034f else ambientGaze
                for ((index, eyeClip) in eyes.withIndex()) {
                    val (eye, clip) = eyeClip
                    val left = index == 0
                    val pupil = eye.center + Offset(unit * ((if (left) .023f else -.018f) + gaze), 0f)
                    val lid = if (left) avatar.leftLid else avatar.rightLid
                    clipPath(clip) {
                        drawRect(Color(0xFFFFFDF8), eye.topLeft, eye.size)
                        drawOval(
                            color = Color(0xFF242024),
                            topLeft = pupil - Offset(unit * .015f, unit * .019f),
                            size = Size(unit * .030f, unit * .038f),
                        )
                        drawCircle(Color.White, radius = unit * .0045f, center = pupil - Offset(unit * .004f, unit * .006f))
                        if (blink > 0f) {
                            val closedHeight = eye.height * .54f * blink
                            drawRect(lid, eye.topLeft, Size(eye.width, closedHeight))
                            drawRect(lid, Offset(eye.left, eye.bottom - closedHeight), Size(eye.width, closedHeight))
                            if (blink > .72f) {
                                drawLine(
                                    color = Color(0xFF51404E),
                                    start = eye.center - Offset(eye.width * .21f, 0f),
                                    end = eye.center + Offset(eye.width * .21f, 0f),
                                    strokeWidth = unit * .011f,
                                    cap = StrokeCap.Round,
                                )
                            }
                        } else if (angry) {
                            drawPath(
                                path = Path().apply {
                                    moveTo(eye.left, eye.top)
                                    lineTo(eye.right, eye.top)
                                    lineTo(eye.right, eye.top + eye.height * if (left) .46f else .20f)
                                    lineTo(eye.left, eye.top + eye.height * if (left) .20f else .46f)
                                    close()
                                },
                                color = lid,
                            )
                        }
                    }
                }
            }
        })
    }
}
