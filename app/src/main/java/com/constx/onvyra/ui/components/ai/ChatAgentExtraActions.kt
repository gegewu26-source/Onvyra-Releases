package com.constx.onvyra.ui.components.ai

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal fun extraAgentPose(frame: AgentPlayFrame): AgentCharacterPose? = with(frame) {
    val calm = eyes.copy(angry = false)
    val sway = extraWave(beat, 2) * contact
    val recoil = extraHop(progress, 0.43f, 0.76f)

    when (action) {
        AgentCharacterAction.PEEKABOO -> {
            val hiding = extraHold(progress, 0.16f, 0.25f, 0.38f, 0.48f)
            val reveal = extraHop(progress, 0.39f, 0.73f)
            if (actor) calm.copy(
                translationX = delta.x * 0.76f * approach,
                translationY = delta.y * 0.75f * approach + size * (0.24f * hiding - 0.35f * reveal),
                scaleX = 1f - 0.32f * hiding + 0.10f * reveal,
                scaleY = 1f - 0.46f * hiding + 0.12f * reveal,
                eyesClosed = hiding > 0.60f,
                effect = AgentCharacterEffect.PUFF.takeIf { reveal > 0.75f },
            ) else calm.copy(
                translationX = -direction * size * 0.18f * reveal,
                translationY = -size * 0.16f * reveal,
                rotationZ = -direction * 11f * reveal,
                effect = AgentCharacterEffect.STARS.takeIf { reveal > 0.67f },
            )
        }

        AgentCharacterAction.PLAY_DEAD -> {
            val lying = extraHold(progress, 0.13f, 0.23f, 0.49f, 0.59f)
            val spring = extraHop(progress, 0.51f, 0.89f)
            if (actor) calm.copy(
                translationX = delta.x * 0.16f * approach,
                translationY = delta.y * 0.16f * approach + size * (0.16f * lying - 0.47f * spring),
                rotationZ = direction * 82f * lying,
                scaleY = 1f - 0.15f * lying + 0.12f * spring,
                eyesClosed = lying > 0.56f,
                effect = AgentCharacterEffect.IMPACT.takeIf { spring > 0.60f },
            ) else calm.copy(
                translationX = delta.x * 0.25f * lying - direction * size * 0.14f * spring,
                translationY = delta.y * 0.25f * lying - size * 0.15f * spring,
                rotationZ = direction * 10f * lying - direction * 18f * spring,
                effect = AgentCharacterEffect.STARS.takeIf { spring > 0.76f },
            )
        }

        AgentCharacterAction.MIMIC -> {
            val lead = if (actor) 0.13f else 0f
            val bob = extraHop(progress, 0.14f + lead, 0.42f + lead)
            val imitation = extraHop(progress, 0.50f + lead, 0.78f + lead)
            calm.copy(
                translationX = delta.x * 0.18f * approach + direction * size * 0.14f * imitation,
                translationY = delta.y * 0.18f * approach - size * (0.37f * bob + 0.16f * imitation),
                rotationZ = direction * (11f * bob - 24f * imitation),
                scaleY = 1f + 0.12f * bob - 0.19f * imitation,
                eyesClosed = imitation > 0.90f,
            )
        }

        AgentCharacterAction.BLOW_FUR -> {
            val breath = extraRamp(progress, 0.37f, 0.66f)
            val pulse = extraHop(progress, 0.33f, 0.70f)
            if (actor) {
                val reach = delta * (0.26f * approach)
                val puffPosition = delta * (0.26f + 0.68f * breath)
                calm.copy(
                    translationX = reach.x,
                    translationY = reach.y,
                    rotationZ = -direction * 9f * pulse,
                    scaleX = 1f + 0.16f * pulse,
                    scaleY = 1f - 0.09f * pulse,
                    eyesClosed = pulse > 0.75f,
                    effect = AgentCharacterEffect.PUFF.takeIf { progress in 0.37f..0.66f },
                    effectOffset = puffPosition - reach,
                )
            } else calm.copy(
                translationX = -direction * size * 0.12f * recoil,
                rotationZ = -direction * 11f * sway,
                scaleX = 1f + 0.08f * sway,
                scaleY = 1f - 0.11f * sway,
                eyesClosed = progress in 0.59f..0.74f,
            )
        }

        AgentCharacterAction.COMFORT -> {
            val relief = extraHold(progress, 0.41f, 0.50f, 0.66f, 0.81f)
            val snuggle = if (actor) 0.49f else 0.32f
            calm.copy(
                translationX = delta.x * snuggle * approach,
                translationY = delta.y * snuggle * approach + size * 0.07f * relief,
                rotationZ = direction * (12f * relief + 5f * sway),
                scaleY = 1f - 0.12f * relief,
                eyesClosed = if (actor) relief > 0.55f else contact > 0.38f,
                effect = if (actor) AgentCharacterEffect.HEART.takeIf { relief > 0.65f }
                else AgentCharacterEffect.TEAR.takeIf { progress in 0.17f..0.48f },
            )
        }

        AgentCharacterAction.APOLOGY -> {
            val bow = extraHold(progress, 0.27f, 0.43f, 0.54f, 0.73f)
            if (actor) calm.copy(
                translationX = delta.x * 0.33f * approach,
                translationY = delta.y * 0.33f * approach + size * 0.17f * bow,
                rotationZ = direction * 22f * bow,
                scaleY = 1f - 0.21f * bow,
                eyesClosed = bow > 0.62f,
                effect = AgentCharacterEffect.HEART.takeIf { progress in 0.57f..0.72f },
            ) else calm.copy(
                translationY = size * 0.06f * recoil,
                rotationZ = direction * 8f * recoil,
                lookDirection = direction * 0.80f * approach,
                eyesClosed = recoil > 0.88f,
            )
        }

        AgentCharacterAction.PEEK_GLANCES -> {
            val glanceTime = if (actor) 0.29f else 0.44f
            val peek = extraHold(progress, glanceTime, glanceTime + 0.05f, glanceTime + 0.18f, glanceTime + 0.24f)
            val turnAway = extraHop(progress, 0.08f, 0.33f)
            calm.copy(
                translationX = -direction * size * 0.11f * turnAway,
                rotationZ = direction * (7f * peek - 17f * turnAway),
                lookDirection = direction * (peek - 0.60f * turnAway),
                eyesClosed = progress in 0.76f..0.79f,
            )
        }

        AgentCharacterAction.CHEER -> {
            val bounce = abs(extraWave(progress, 4)) * approach
            calm.copy(
                translationX = delta.x * (if (actor) 0.29f else 0.14f) * approach,
                translationY = delta.y * (if (actor) 0.29f else 0.14f) * approach -
                    size * (if (actor) 0.32f else 0.19f) * bounce,
                rotationZ = direction * 14f * sway,
                scaleY = 1f + 0.12f * bounce - 0.10f * (approach - bounce),
                effect = AgentCharacterEffect.STARS.takeIf { bounce > 0.64f },
            )
        }

        AgentCharacterAction.NAP -> {
            val doze = extraHold(progress, 0.28f, 0.41f, 0.69f, 0.85f)
            val breathe = extraWave(progress, 3) * doze
            calm.copy(
                translationX = delta.x * 0.43f * approach,
                translationY = delta.y * 0.43f * approach + size * 0.10f * doze,
                rotationZ = direction * 19f * doze,
                scaleX = 1f + 0.09f * doze + 0.025f * breathe,
                scaleY = 1f - 0.18f * doze + 0.030f * breathe,
                eyesClosed = doze > 0.42f,
                effect = AgentCharacterEffect.SNOOZE.takeIf { actor && doze > 0.62f },
                effectOffset = Offset(0f, -size * 0.13f * doze),
            )
        }

        AgentCharacterAction.GIFT -> {
            val transfer = extraRamp(progress, 0.39f, 0.69f)
            if (actor) {
                val position = delta * (0.24f * approach)
                val present = delta * (0.24f + 0.76f * transfer) -
                    Offset(0f, size * 0.26f * extraHop(progress, 0.39f, 0.69f))
                calm.copy(
                    translationX = position.x,
                    translationY = position.y,
                    rotationZ = direction * 9f * contact,
                    effect = AgentCharacterEffect.GIFT.takeIf { progress in 0.31f..0.69f },
                    effectOffset = present - position,
                )
            } else calm.copy(
                translationY = -size * 0.18f * extraHop(progress, 0.63f, 0.83f),
                rotationZ = direction * 11f * recoil,
                effect = AgentCharacterEffect.HEART.takeIf { progress in 0.68f..0.84f },
            )
        }

        AgentCharacterAction.JELLY_BUMP -> {
            val jiggle = extraWave(beat, 5) * extraHop(progress, 0.38f, 0.83f) * (1f - beat * 0.60f)
            calm.copy(
                translationX = delta.x * 0.46f * approach - direction * size * 0.20f * recoil,
                translationY = delta.y * 0.46f * approach + size * 0.07f * jiggle,
                rotationZ = direction * 16f * jiggle,
                scaleX = 1f + 0.22f * jiggle,
                scaleY = 1f - 0.25f * jiggle,
                effect = AgentCharacterEffect.IMPACT.takeIf { actor && progress in 0.34f..0.47f },
            )
        }

        AgentCharacterAction.SKID -> {
            val slide = extraHold(progress, 0.14f, 0.47f, 0.62f, 0.91f)
            val brake = extraHop(progress, 0.47f, 0.79f)
            val forward = if (actor) direction else -direction
            calm.copy(
                translationX = delta.x * 0.19f * approach + forward * size * (0.40f * slide - 0.11f * sway),
                translationY = delta.y * 0.19f * approach + size * 0.05f * brake,
                rotationZ = forward * (20f * slide - 43f * brake),
                scaleX = 1f + 0.13f * slide,
                scaleY = 1f - 0.13f * brake,
                effect = AgentCharacterEffect.PUFF.takeIf { brake > 0.61f },
                effectOffset = Offset(-forward * size * 0.33f, size * 0.26f),
            )
        }

        AgentCharacterAction.DOUBLE_STARS -> {
            val daze = extraHold(progress, 0.42f, 0.49f, 0.71f, 0.86f)
            calm.copy(
                translationX = delta.x * 0.46f * approach - direction * size * 0.30f * daze,
                translationY = delta.y * 0.46f * approach - size * 0.18f * extraHop(progress, 0.19f, 0.49f),
                rotationZ = direction * (13f * contact - 27f * daze + 9f * sway),
                eyesClosed = daze > 0.65f && sway > 0.08f,
                effect = AgentCharacterEffect.STARS.takeIf { daze > 0.58f },
            )
        }

        AgentCharacterAction.STATIC_SHOCK -> {
            val electricity = extraHold(progress, 0.31f, 0.43f, 0.66f, 0.81f)
            val vibration = extraWave(beat, 8) * electricity
            val position = delta * (0.24f * approach)
            calm.copy(
                translationX = position.x + direction * size * 0.07f * vibration,
                translationY = position.y - size * 0.14f * electricity,
                rotationZ = direction * 9f * vibration,
                scaleX = 1f + 0.12f * electricity,
                scaleY = 1f + 0.17f * electricity,
                eyesClosed = vibration > 0.42f,
                effect = AgentCharacterEffect.LIGHTNING.takeIf { actor && electricity > 0.51f },
                effectOffset = delta * 0.5f - position,
            )
        }

        AgentCharacterAction.SHRINK, AgentCharacterAction.GROW -> {
            val magic = extraHold(progress, 0.29f, 0.43f, 0.68f, 0.91f)
            if (actor) calm.copy(
                translationX = delta.x * 0.23f * approach,
                translationY = delta.y * 0.23f * approach - size * 0.13f * contact,
                rotationZ = direction * 18f * sway,
                effect = AgentCharacterEffect.SPARKLES.takeIf { progress in 0.26f..0.51f },
                effectOffset = Offset(direction * size * 0.32f, 0f),
            ) else {
                val scaleChange = if (action == AgentCharacterAction.SHRINK) -0.49f else 0.33f
                val scale = 1f + scaleChange * magic
                calm.copy(
                    translationY = -size * 0.40f * (scale - 1f),
                    rotationZ = -direction * 13f * sway,
                    scaleX = scale,
                    scaleY = scale + 0.06f * sway,
                    effect = AgentCharacterEffect.SPARKLES.takeIf { magic > 0.46f },
                )
            }
        }

        AgentCharacterAction.BALLOON_FLOAT -> {
            val inflate = extraHold(progress, 0.30f, 0.46f, 0.63f, 0.89f)
            if (actor) calm.copy(
                translationX = delta.x * 0.38f * approach,
                translationY = delta.y * 0.38f * approach - size * 0.12f * sway,
                scaleX = 1f + 0.15f * contact,
                scaleY = 1f - 0.12f * contact,
                eyesClosed = contact > 0.78f,
                effect = AgentCharacterEffect.PUFF.takeIf { progress in 0.31f..0.49f },
                effectOffset = Offset(direction * size * 0.36f, size * 0.10f),
            ) else calm.copy(
                translationX = -direction * size * 0.12f * sway,
                translationY = -size * (0.41f * inflate + 0.08f * sway),
                rotationZ = -direction * 12f * sway,
                scaleX = 1f + 0.28f * inflate,
                scaleY = 1f + 0.13f * inflate,
                effect = AgentCharacterEffect.SPARKLES.takeIf { inflate > 0.72f },
            )
        }

        AgentCharacterAction.POSITION_SWAP -> {
            val exchange = extraRamp(progress, 0.36f, 0.40f) * (1f - extraRamp(progress, 0.71f, 0.75f))
            val flash = maxOf(extraHop(progress, 0.29f, 0.47f), extraHop(progress, 0.65f, 0.82f))
            val scale = 1f - 0.92f * flash
            calm.copy(
                translationX = delta.x * exchange,
                translationY = delta.y * exchange,
                scaleX = scale,
                scaleY = scale,
                eyesClosed = flash > 0.52f,
                effect = AgentCharacterEffect.SPARKLES.takeIf { flash > 0.48f },
            )
        }

        AgentCharacterAction.FLYING_SPIRAL -> {
            val angle = (beat * 2.0 * PI)
            val circle = cos(angle).toFloat()
            val lift = extraHop(progress, 0.11f, 0.91f)
            val orbit = 0.37f * approach * (1f - circle)
            val pitch = if (actor) 1f else -1f
            calm.copy(
                translationX = delta.x * orbit + direction * size * 0.12f * sway,
                translationY = delta.y * orbit - size * lift * (0.34f + 0.12f * pitch * sin(angle).toFloat()),
                rotationZ = pitch * 26f * sway,
                scaleY = 1f + 0.09f * lift,
                effect = AgentCharacterEffect.SPARKLES.takeIf { lift > 0.77f },
                effectOffset = Offset(-direction * size * 0.20f, size * 0.20f),
            )
        }

        else -> null
    }
}

private fun extraRamp(progress: Float, start: Float, end: Float): Float {
    val fraction = ((progress - start) / (end - start)).coerceIn(0f, 1f)
    return fraction * fraction * (3f - 2f * fraction)
}

private fun extraHold(progress: Float, start: Float, rise: Float, fall: Float, end: Float): Float =
    extraRamp(progress, start, rise) * (1f - extraRamp(progress, fall, end))

private fun extraHop(progress: Float, start: Float, end: Float): Float {
    val fraction = ((progress - start) / (end - start)).coerceIn(0f, 1f)
    return sin(fraction * PI).toFloat()
}

private fun extraWave(progress: Float, cycles: Int): Float = sin(progress * cycles * 2.0 * PI).toFloat()
