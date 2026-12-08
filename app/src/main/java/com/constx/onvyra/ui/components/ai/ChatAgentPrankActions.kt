package com.constx.onvyra.ui.components.ai

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal fun prankAgentPose(frame: AgentPlayFrame): AgentCharacterPose? = with(frame) {
    val gaze = eyes.copy(angry = false)
    when (action) {
        AgentCharacterAction.FAKE_LUNGE -> {
            val feint = prankHop(progress, 0.14f, 0.57f)
            val retreat = prankHop(progress, 0.47f, 0.90f)
            if (actor) gaze.copy(
                translationX = delta.x * 0.61f * feint - direction * size * 0.14f * retreat,
                translationY = delta.y * 0.55f * feint - size * (0.17f * feint + 0.28f * retreat),
                rotationZ = direction * (23f * feint - 18f * retreat),
                scaleY = 1f - 0.18f * feint + 0.08f * retreat,
            ) else gaze.copy(
                translationX = -direction * size * 0.17f * feint,
                rotationZ = -direction * 16f * feint,
                eyesClosed = progress in 0.34f..0.43f,
                effect = AgentCharacterEffect.STARS.takeIf { feint > 0.84f },
            )
        }
        AgentCharacterAction.SNEAK_BEHIND -> {
            val sneak = prankRise(progress, 0.09f, 0.47f) * (1f - prankRise(progress, 0.73f, 0.98f))
            val peek = prankHop(progress, 0.49f, 0.77f)
            if (actor) gaze.copy(
                translationX = delta.x * sneak,
                translationY = delta.y * sneak - size * (0.38f * sneak + 0.12f * peek),
                scaleX = 1f - 0.27f * sneak + 0.18f * peek,
                scaleY = 1f - 0.30f * sneak + 0.12f * peek,
                rotationZ = -direction * 14f * peek,
                lookDirection = -direction * peek,
                effect = AgentCharacterEffect.PUFF.takeIf { peek > 0.78f },
            ) else gaze.copy(
                lookDirection = direction * approach * (1f - 2f * peek),
                eyesClosed = peek > 0.93f,
                effect = AgentCharacterEffect.STARS.takeIf { peek > 0.82f },
            )
        }
        AgentCharacterAction.SILLY_FACE -> {
            val wobble = sin(beat * 7f * PI.toFloat()) * contact
            if (actor) gaze.copy(
                translationX = delta.x * 0.31f * approach,
                translationY = delta.y * 0.31f * approach - size * 0.12f * abs(wobble),
                rotationZ = direction * 24f * wobble,
                scaleX = 1f + 0.24f * wobble,
                scaleY = 1f - 0.19f * wobble,
                eyesClosed = wobble > 0.55f,
                lookDirection = direction * wobble,
            ) else gaze.copy(
                lookDirection = -direction * contact,
                eyesClosed = wobble < -0.55f,
            )
        }
        AgentCharacterAction.TICKLE_DODGE -> {
            val wiggle = sin(beat * 12f * PI.toFloat()) * contact
            val lift = abs(wiggle)
            gaze.copy(
                translationX = delta.x * (if (actor) 0.65f else -0.18f) * approach + direction * size * 0.10f * wiggle,
                translationY = delta.y * (if (actor) 0.56f else 0f) * approach - size * (if (actor) 0.13f else 0.29f) * lift,
                rotationZ = direction * (if (actor) 9f else 20f) * wiggle,
                scaleY = 1f + (if (actor) 0.07f else 0.16f) * wiggle,
                eyesClosed = !actor && lift > 0.64f,
                effect = AgentCharacterEffect.PUFF.takeIf { !actor && lift > 0.85f },
            )
        }
        AgentCharacterAction.DODGE_AND_TRIP -> {
            val rush = prankHop(progress, 0.15f, 0.71f)
            val trip = prankHop(progress, 0.43f, 0.83f)
            val dodge = prankHop(progress, 0.29f, 0.74f)
            if (actor) gaze.copy(
                translationX = delta.x * 0.70f * rush,
                translationY = delta.y * 0.65f * rush + size * (0.17f * trip - 0.13f * rush),
                rotationZ = direction * (14f * rush + 91f * trip),
                scaleX = 1f + 0.13f * trip,
                scaleY = 1f - 0.35f * trip,
                eyesClosed = trip > 0.72f,
                effect = AgentCharacterEffect.IMPACT.takeIf { trip > 0.78f },
            ) else gaze.copy(
                translationX = -direction * size * 0.32f * dodge,
                translationY = -size * 0.24f * dodge,
                rotationZ = -direction * 29f * dodge,
                effect = AgentCharacterEffect.STARS.takeIf { trip > 0.83f },
            )
        }
        AgentCharacterAction.HEAD_RUFFLE -> {
            val hover = prankHop(progress, 0.18f, 0.85f)
            val brushing = sin(beat * 8f * PI.toFloat()) * contact
            if (actor) gaze.copy(
                translationX = delta.x * 0.82f * hover + direction * size * 0.15f * brushing,
                translationY = delta.y * 0.83f * hover - size * 0.37f * hover + size * 0.06f * brushing,
                rotationZ = direction * (17f * hover + 15f * brushing),
                scaleY = 1f - 0.14f * hover,
                effect = AgentCharacterEffect.PUFF.takeIf { abs(brushing) > 0.62f },
            ) else gaze.copy(
                lookDirection = -direction * hover,
                eyesClosed = contact > 0.51f,
                effect = AgentCharacterEffect.STARS.takeIf { contact > 0.85f },
            )
        }
        else -> null
    }
}

internal fun prankHop(progress: Float, start: Float, end: Float): Float =
    sin((progress - start).div(end - start).coerceIn(0f, 1f) * PI.toFloat()).coerceAtLeast(0f)

internal fun prankRise(progress: Float, start: Float, end: Float): Float {
    val fraction = ((progress - start) / (end - start)).coerceIn(0f, 1f)
    return fraction * fraction * (3f - 2f * fraction)
}
