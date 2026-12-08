package com.constx.onvyra.ui.components.ai

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal fun friendlyAgentPose(frame: AgentPlayFrame): AgentCharacterPose? = with(frame) {
    val relaxed = eyes.copy(angry = false)
    val towardPartner = delta * approach
    val settledBeat = cycle(beat, 2)
    val lift = hop(beat)
    when (action) {
        AgentCharacterAction.CUDDLE_SWAY -> relaxed.copy(
            translationX = towardPartner.x * .41f + size * .06f * settledBeat * contact,
            translationY = towardPartner.y * .46f,
            rotationZ = (direction * -9f + settledBeat * 8f) * contact,
            scaleX = 1f + .07f * contact,
            scaleY = 1f - .07f * contact,
            eyesClosed = contact > .72f,
        )
        AgentCharacterAction.HEAD_STROKE -> if (actor) {
            val brush = cycle(beat, 3) * contact
            relaxed.copy(
                translationX = towardPartner.x - direction * size * .16f * approach + size * .10f * brush,
                translationY = towardPartner.y - size * (.47f * approach + .07f * abs(brush)),
                rotationZ = direction * -13f * contact + brush * 9f,
            )
        } else {
            relaxed.copy(
                eyesClosed = contact > .42f,
                scaleY = if (targetMoves) 1f - abs(settledBeat) * contact * .04f else 1f,
            )
        }
        AgentCharacterAction.HEART_EXCHANGE -> {
            val picture = if (actor) progressBetween(progress, .24f, .50f) else progressBetween(progress, .53f, .79f)
            relaxed.copy(
                rotationZ = if (targetMoves || actor) direction * -7f * contact else 0f,
                eyesClosed = contact > .76f && picture == null,
                effect = AgentCharacterEffect.HEART.takeIf { picture != null },
                effectOffset = picture?.let { propFlight(delta, size, it, .26f) } ?: Offset.Zero,
            )
        }
        AgentCharacterAction.CATCH_HUG -> {
            val leap = hop(easeProgress(progress, .06f, .43f))
            val recoil = hop(easeProgress(progress, .38f, .63f))
            relaxed.copy(
                translationX = towardPartner.x * (if (actor) .73f else .22f) - direction * size * .17f * recoil,
                translationY = towardPartner.y * (if (actor) .71f else .29f) -
                    size * (if (actor) .56f * leap else .16f * recoil),
                rotationZ = if (actor) direction * (17f * leap - 7f * contact) else direction * -13f * recoil,
                scaleY = 1f - .18f * recoil,
                eyesClosed = contact > .75f,
            )
        }
        AgentCharacterAction.HUG_SPIN, AgentCharacterAction.ORBIT, AgentCharacterAction.CHASE ->
            circularFriendlyPose(frame, relaxed)
        AgentCharacterAction.SYNCHRONIZED_JUMPS, AgentCharacterAction.ALTERNATING_JUMPS -> {
            val phase = if (action == AgentCharacterAction.ALTERNATING_JUMPS && !actor) .125f else 0f
            val jump = abs(cycle(beat + phase, 2)) * approach
            val squash = contact * (1f - jump)
            relaxed.copy(
                translationX = towardPartner.x * .12f,
                translationY = towardPartner.y * .12f - size * .37f * jump,
                scaleX = 1f + squash * .10f,
                scaleY = 1f + jump * .12f - squash * .12f,
            )
        }
        AgentCharacterAction.DANCE -> {
            val step = cycle(beat, 3) * contact
            if (!actor && !targetMoves) {
                relaxed.copy(lookDirection = direction * contact, eyesClosed = abs(step) > .91f)
            } else {
                relaxed.copy(
                    translationX = towardPartner.x * .18f + size * .13f * step,
                    translationY = towardPartner.y * .20f - size * .13f * abs(step),
                    rotationZ = 19f * step + direction * -4f * contact,
                    scaleY = 1f + .08f * abs(step),
                    effect = AgentCharacterEffect.SPARKLES.takeIf { abs(step) > .88f && actor },
                )
            }
        }
        AgentCharacterAction.RACE -> {
            val heading = if (actor) direction else -direction
            val sprint = hop(beat) * (if (actor) beat else beat * beat)
            val stride = abs(cycle(beat, 5)) * contact
            relaxed.copy(
                translationX = towardPartner.x * .37f + heading * size * .61f * sprint,
                translationY = towardPartner.y * .37f - size * .12f * stride,
                rotationZ = heading * (8f * contact + 11f * sprint),
                scaleX = 1f + .10f * sprint,
                effect = AgentCharacterEffect.PUFF.takeIf { stride > .83f },
                effectOffset = Offset(-heading * size * .35f, size * .31f),
            )
        }
        AgentCharacterAction.HEAD_BUMP -> {
            val contactPulse = hop(easeProgress(progress, .36f, .63f))
            relaxed.copy(
                translationX = towardPartner.x * .46f - direction * size * .13f * contactPulse,
                translationY = towardPartner.y * .48f - size * .33f * lift,
                rotationZ = direction * (15f * lift - 24f * contactPulse),
                scaleY = 1f - .09f * contactPulse,
                effect = AgentCharacterEffect.STARS.takeIf { contactPulse > .67f },
            )
        }
        AgentCharacterAction.HIGH_FIVE -> {
            val clap = hop(easeProgress(progress, .30f, .65f))
            val horizontal = towardPartner.x * .32f + direction * size * .12f * clap
            val vertical = towardPartner.y * .32f - size * .38f * clap
            relaxed.copy(
                translationX = horizontal,
                translationY = vertical,
                rotationZ = direction * -19f * clap,
                scaleY = 1f + .14f * clap,
                effect = AgentCharacterEffect.SPARKLES.takeIf { actor && clap > .82f },
                effectOffset = delta * .5f - Offset(horizontal, vertical + size * .28f),
            )
        }
        AgentCharacterAction.SOMERSAULTS -> {
            val heading = if (actor) direction else -direction
            relaxed.copy(
                translationX = towardPartner.x * .18f + heading * size * .46f * lift,
                translationY = towardPartner.y * .16f - size * .40f * lift,
                rotationZ = heading * 360f * easeProgress(beat, .04f, .96f),
                scaleY = 1f - .13f * lift,
            )
        }
        AgentCharacterAction.SEESAW -> {
            val seat = settledBeat * (if (actor) 1f else -1f) * contact
            relaxed.copy(
                translationX = towardPartner.x * .26f,
                translationY = towardPartner.y * .44f - size * .31f * seat,
                rotationZ = direction * 15f * seat,
                scaleX = 1f + .04f * abs(seat),
            )
        }
        AgentCharacterAction.BALL_PASS -> {
            val toss = if (actor) progressBetween(progress, .20f, .49f) else progressBetween(progress, .50f, .79f)
            val catch = if (actor) hop(easeProgress(progress, .66f, .95f)) else hop(easeProgress(progress, .37f, .62f))
            val vertical = -size * .13f * catch
            relaxed.copy(
                translationY = vertical,
                rotationZ = direction * -8f * catch,
                scaleY = 1f + .10f * catch,
                effect = AgentCharacterEffect.BALL.takeIf { toss != null },
                effectOffset = toss?.let { propFlight(delta, size, it, .43f) - Offset(0f, vertical) } ?: Offset.Zero,
            )
        }
        AgentCharacterAction.LONG_JUMP -> {
            val leap = if (actor) easeProgress(progress, .20f, .62f) else easeProgress(progress, .34f, .71f)
            val flight = hop(leap)
            val landing = hop(easeProgress(progress, if (actor) .62f else .71f, if (actor) .83f else .94f))
            val lunge = (if (actor) .42f else .30f) * approach * easeProgress(leap, .10f, 1f)
            relaxed.copy(
                translationX = delta.x * lunge,
                translationY = delta.y * lunge - size * (if (actor) .49f else .36f) * flight,
                rotationZ = direction * (12f * flight - 7f * landing),
                scaleX = 1f + .12f * landing,
                scaleY = 1f + .12f * flight - .17f * landing,
                effect = AgentCharacterEffect.PUFF.takeIf { landing > .83f },
                effectOffset = Offset(-direction * size * .20f, size * .33f),
            )
        }
        else -> null
    }
}

private fun circularFriendlyPose(frame: AgentPlayFrame, relaxed: AgentCharacterPose): AgentCharacterPose = with(frame) {
    val distance = delta.getDistance()
    if (distance < .01f) return relaxed
    val axis = delta / distance
    val tangent = Offset(-axis.y, axis.x)
    val radius = minOf(size * when (action) {
        AgentCharacterAction.HUG_SPIN -> .27f
        AgentCharacterAction.CHASE -> .80f
        else -> .63f
    }, distance * .51f)
    val laps = if (action == AgentCharacterAction.CHASE) 2f else 1f
    val turn = beat * laps * (2f * PI.toFloat())
    val side = if (action == AgentCharacterAction.CHASE && !actor) -.38f else 0f
    val drift = axis * (-radius * cos(turn + side)) + tangent * (radius * sin(turn + side))
    val running = if (action == AgentCharacterAction.CHASE) abs(cycle(beat, 6)) * contact else 0f
    val position = (delta * .5f + drift) * approach
    relaxed.copy(
        translationX = position.x,
        translationY = position.y - size * .10f * running,
        rotationZ = if (action == AgentCharacterAction.HUG_SPIN) 360f * beat else 16f * sin(turn) * contact,
        scaleY = 1f + .08f * running,
        eyesClosed = action == AgentCharacterAction.HUG_SPIN && contact > .73f,
        effect = AgentCharacterEffect.PUFF.takeIf { running > .80f },
    )
}

private fun propFlight(delta: Offset, size: Float, flight: Float, height: Float): Offset =
    delta * flight - Offset(0f, size * height * hop(flight))

private fun progressBetween(value: Float, start: Float, end: Float): Float? =
    ((value - start) / (end - start)).takeIf { it in 0f..1f }

private fun easeProgress(value: Float, start: Float, end: Float): Float {
    val t = ((value - start) / (end - start)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun cycle(value: Float, periods: Int): Float = sin(value * periods * (2f * PI.toFloat()))

private fun hop(progress: Float): Float = sin(progress.coerceIn(0f, 1f) * PI.toFloat()).coerceAtLeast(0f)
