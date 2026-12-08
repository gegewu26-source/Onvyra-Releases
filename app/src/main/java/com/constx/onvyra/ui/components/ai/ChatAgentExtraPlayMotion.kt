package com.constx.onvyra.ui.components.ai

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal fun additionalPlayAgentPose(frame: AgentPlayFrame): AgentCharacterPose? = with(frame) {
    val calm = eyes.copy(angry = false)
    when (action) {
        AgentCharacterAction.MIRROR_DANCE -> {
            // Both lean toward and away from the center. Staggered knee dips keep the mirrored steps readable.
            val sway = playWave(beat, 2f) * contact
            val dip = (1f + (if (actor) sway else -sway)) * .5f * contact
            calm.copy(
                translationX = delta.x * .13f * approach + direction * size * .22f * sway,
                translationY = delta.y * .13f * approach + size * (.07f * dip - .14f * abs(sway)),
                rotationZ = direction * (25f * sway + 6f * dip),
                scaleX = 1f + .12f * dip,
                scaleY = 1f - .20f * dip,
                effect = AgentCharacterEffect.SPARKLES.takeIf { actor && sway > .91f },
            )
        }

        AgentCharacterAction.HOPSCOTCH -> {
            val lag = if (actor) 0f else .08f
            val left = playHop(progress, .10f + lag, .32f + lag)
            val right = playHop(progress, .29f + lag, .51f + lag)
            val forward = playHop(progress, .53f + lag, .79f + lag)
            val landing = playHop(progress, .78f + lag, .93f + lag)
            calm.copy(
                translationX = delta.x * (.13f * approach + .17f * forward) + direction * size * .22f * (right - left),
                translationY = delta.y * .13f * approach - size * (.22f * left + .22f * right + .38f * forward),
                rotationZ = direction * (18f * (right - left) + 8f * forward),
                scaleY = 1f + .10f * forward - .18f * landing,
                effect = AgentCharacterEffect.PUFF.takeIf { landing > .77f },
                effectOffset = Offset(0f, size * .30f),
            )
        }

        AgentCharacterAction.TUG_AND_REBOUND -> {
            val tension = playRamp(progress, .31f, .57f) * (1f - playRamp(progress, .61f, .67f))
            val rebound = playHop(progress, .59f, .84f)
            val tug = playWave(beat, 3f) * tension
            val reach = (abs(delta.x) * .5f - size * .36f).coerceAtLeast(0f)
            calm.copy(
                translationX = direction * (reach * approach + size * (.29f * rebound - .20f * tension + .045f * tug)),
                translationY = delta.y * .32f * approach - size * .21f * rebound,
                rotationZ = direction * (29f * rebound - 27f * tension + 5f * tug),
                scaleX = 1f + .17f * tension - .13f * rebound,
                scaleY = 1f - .08f * tension + .14f * rebound,
                eyesClosed = tension > .72f,
                effect = AgentCharacterEffect.IMPACT.takeIf { actor && rebound > .84f },
                effectOffset = Offset(direction * size * .31f, size * .16f),
            )
        }

        AgentCharacterAction.SPIN_CLAP -> {
            val turn = playRamp(progress, .12f, .44f)
            val spinLift = playHop(progress, .12f, .44f)
            val clap = playHop(progress, .44f, .69f)
            val horizontal = delta.x * .26f * approach + direction * size * .20f * clap
            val vertical = delta.y * .26f * approach - size * (.22f * spinLift + .30f * clap)
            calm.copy(
                translationX = horizontal,
                translationY = vertical,
                rotationZ = direction * (360f * turn - 16f * clap),
                scaleY = 1f - .10f * spinLift + .13f * clap,
                effect = AgentCharacterEffect.SPARKLES.takeIf { actor && clap > .76f },
                effectOffset = delta * .5f - Offset(horizontal, vertical + size * .12f),
            )
        }

        AgentCharacterAction.STACK_AND_HOP -> {
            val stack = playRamp(progress, .10f, .38f) * (1f - playRamp(progress, .70f, .93f))
            val hop = playHop(progress, .40f, .57f) + .65f * playHop(progress, .58f, .73f)
            val share = if (actor) .76f else .19f
            calm.copy(
                translationX = delta.x * share * stack,
                translationY = delta.y * share * stack - size * (if (actor) .36f * stack + .15f * hop else .14f * hop),
                rotationZ = direction * (if (actor) 10f * hop else -9f * hop),
                scaleX = if (actor) 1f - .16f * stack else 1f + .11f * stack,
                scaleY = if (actor) 1f - .13f * stack else 1f - .15f * (stack - hop),
                effect = AgentCharacterEffect.STARS.takeIf { actor && hop > .77f },
                effectOffset = Offset(0f, size * .12f),
            )
        }

        AgentCharacterAction.BLINK_CONTEST -> {
            val lean = playHop(progress, .18f, .85f)
            // The starter gives two quick feints. The other agent blinks late and can do it without leaving its slot.
            val blink = if (actor) progress in 0.33f..0.37f || progress in 0.45f..0.48f else progress in 0.59f..0.67f
            val win = playHop(progress, .65f, .87f)
            calm.copy(
                translationX = delta.x * (if (actor) .32f else .12f) * lean,
                translationY = if (actor) -size * .16f * win else 0f,
                rotationZ = direction * (11f * lean - if (actor) 14f * win else 0f),
                lookDirection = direction * (.55f * lean + .42f * contact),
                eyesClosed = blink,
                effect = AgentCharacterEffect.SPARKLES.takeIf { actor && win > .77f },
            )
        }

        AgentCharacterAction.LEAPFROG -> {
            val over = if (actor) playHop(progress, .22f, .52f) else playHop(progress, .50f, .80f)
            val crouch = if (actor) playHop(progress, .50f, .74f) else playHop(progress, .24f, .51f)
            val lateral = .15f * approach + .46f * over - .13f * crouch
            calm.copy(
                translationX = delta.x * lateral,
                translationY = delta.y * lateral + size * (.15f * crouch - .47f * over),
                rotationZ = direction * (29f * over - 11f * crouch),
                scaleX = 1f - .12f * over + .20f * crouch,
                scaleY = 1f + .12f * over - .31f * crouch,
                eyesClosed = crouch > .86f,
            )
        }

        AgentCharacterAction.SLALOM_RACE -> {
            val stride = abs(playWave(beat + if (actor) 0f else .12f, 4f)) * contact
            val steer = playWave(beat + if (actor) 0f else .28f, 1.5f) * contact
            val passing = playHop(progress, .18f, .84f)
            val reach = .22f * approach + .14f * passing
            calm.copy(
                translationX = delta.x * reach + direction * size * .34f * steer,
                translationY = delta.y * reach - size * (.14f * stride + .11f * (steer + passing)),
                rotationZ = direction * (30f * steer + 8f * passing),
                scaleX = 1f + .12f * passing,
                scaleY = 1f + .08f * stride,
                effect = AgentCharacterEffect.PUFF.takeIf { stride > .79f },
                effectOffset = Offset(-direction * size * .27f, size * .25f),
            )
        }

        AgentCharacterAction.SIDE_BY_SIDE_SWING -> {
            // A pendulum lifts at the ends of each arc. The agents alternate who reaches the high point first.
            val arc = playWave(beat + if (actor) 0f else .17f, 1.5f) * contact
            val lift = abs(arc)
            val reach = .24f * approach
            calm.copy(
                translationX = delta.x * reach + direction * size * .33f * arc,
                translationY = delta.y * reach - size * .31f * lift * lift,
                rotationZ = direction * 34f * arc,
                scaleY = 1f + .07f * lift,
                eyesClosed = lift > .87f,
                effect = AgentCharacterEffect.SPARKLES.takeIf { actor && arc > .87f },
            )
        }

        else -> null
    }
}

internal fun playWave(progress: Float, cycles: Float): Float = sin(progress * cycles * (2f * PI.toFloat()))

internal fun playHop(progress: Float, start: Float, end: Float): Float =
    sin(((progress - start) / (end - start)).coerceIn(0f, 1f) * PI.toFloat()).coerceAtLeast(0f)

internal fun playRamp(progress: Float, start: Float, end: Float): Float {
    val phase = ((progress - start) / (end - start)).coerceIn(0f, 1f)
    return phase * phase * (3f - 2f * phase)
}
