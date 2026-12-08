package com.constx.onvyra.ui.components.ai

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal fun morePrankAgentPose(frame: AgentPlayFrame): AgentCharacterPose? = with(frame) {
    when (action) {
        AgentCharacterAction.FALSE_WHISTLE -> {
            val shrug = prankHop(progress, 0.18f, 0.44f)
            val whistle = prankHop(progress, 0.48f, 0.80f)
            if (actor) eyes.copy(
                translationX = -direction * size * 0.20f * shrug,
                translationY = -size * (0.17f * shrug + 0.10f * whistle),
                rotationZ = -direction * (19f * shrug + 12f * whistle),
                scaleX = 1f + 0.11f * whistle,
                lookDirection = -direction * (shrug + whistle),
                eyesClosed = whistle > 0.72f,
                effect = AgentCharacterEffect.SPARKLES.takeIf { whistle > 0.68f },
                effectOffset = Offset(-direction * size * 0.36f, -size * 0.10f),
            ) else eyes.copy(lookDirection = direction * (shrug + whistle), eyesClosed = shrug > 0.86f)
        }
        AgentCharacterAction.KNOCK_AND_HIDE -> {
            val knock = prankHop(progress, 0.14f, 0.44f)
            val hide = prankRise(progress, 0.37f, 0.57f) * (1f - prankRise(progress, 0.73f, 0.95f))
            if (actor) eyes.copy(
                translationX = delta.x * 0.68f * knock - direction * size * 0.23f * hide,
                translationY = delta.y * 0.59f * knock + size * 0.24f * hide,
                rotationZ = direction * (13f * knock - 11f * hide),
                scaleX = 1f - 0.18f * hide,
                scaleY = 1f - 0.40f * hide,
                eyesClosed = hide > 0.81f,
                effect = AgentCharacterEffect.IMPACT.takeIf { knock > 0.88f },
                effectOffset = Offset(direction * size * 0.29f, 0f),
            ) else eyes.copy(
                lookDirection = direction * knock - direction * 0.70f * hide,
                effect = AgentCharacterEffect.STARS.takeIf { knock > 0.89f },
            )
        }
        AgentCharacterAction.BOOP_AND_FREEZE -> {
            val boop = prankHop(progress, 0.27f, 0.56f)
            val freeze = prankRise(progress, 0.43f, 0.48f) * (1f - prankRise(progress, 0.77f, 0.94f))
            if (actor) eyes.copy(
                translationX = delta.x * 0.37f * approach + direction * size * 0.15f * boop,
                translationY = delta.y * 0.35f * approach - size * 0.10f * boop,
                rotationZ = direction * (25f * boop + 11f * freeze),
                scaleY = 1f + 0.19f * boop + 0.09f * freeze,
                eyesClosed = freeze > 0.53f,
            ) else eyes.copy(
                lookDirection = direction * freeze,
                angry = freeze > 0.70f,
                eyesClosed = progress in 0.35f..0.43f,
            )
        }
        AgentCharacterAction.WIND_UP_SLAP -> {
            val wind = prankHop(progress, 0.06f, 0.44f)
            val strike = prankHop(progress, 0.33f, 0.56f)
            val recoil = prankHop(progress, 0.42f, 0.81f)
            if (actor) eyes.copy(
                translationX = delta.x * 0.24f * approach + direction * size * (0.32f * strike - 0.18f * wind),
                translationY = delta.y * 0.29f * approach - size * 0.13f * strike,
                rotationZ = direction * (43f * strike - 27f * wind),
                scaleX = 1f + 0.14f * strike,
                effect = AgentCharacterEffect.IMPACT.takeIf { strike > 0.76f },
                effectOffset = Offset(direction * size * 0.32f, 0f),
            ) else eyes.copy(
                translationX = -direction * size * 0.36f * recoil,
                rotationZ = -direction * 48f * recoil,
                scaleY = 1f - 0.22f * recoil,
                eyesClosed = recoil > 0.80f,
                effect = AgentCharacterEffect.STARS.takeIf { recoil > 0.74f },
            )
        }
        AgentCharacterAction.LATE_DODGE -> {
            val dash = prankHop(progress, 0.19f, 0.83f)
            val duck = prankHop(progress, 0.42f, 0.67f)
            val pop = prankHop(progress, 0.64f, 0.93f)
            if (actor) eyes.copy(
                translationX = delta.x * 0.76f * dash,
                translationY = delta.y * 0.66f * dash - size * 0.33f * duck,
                rotationZ = direction * (17f * dash - 29f * pop),
                eyesClosed = duck > 0.78f,
            ) else eyes.copy(
                translationY = size * (0.25f * duck - 0.23f * pop),
                rotationZ = -direction * 24f * duck,
                scaleX = 1f + 0.28f * duck,
                scaleY = 1f - 0.48f * duck + 0.17f * pop,
                effect = AgentCharacterEffect.PUFF.takeIf { pop > 0.78f },
            )
        }
        AgentCharacterAction.FLAT_AND_POP -> {
            val stamp = prankHop(progress, 0.25f, 0.53f)
            val flatten = prankRise(progress, 0.37f, 0.46f) * (1f - prankRise(progress, 0.64f, 0.75f))
            val spring = prankHop(progress, 0.68f, 0.96f)
            if (actor) eyes.copy(
                translationX = delta.x * 0.80f * stamp - direction * size * 0.12f * spring,
                translationY = delta.y * 0.76f * stamp - size * (0.39f * stamp + 0.16f * spring),
                rotationZ = direction * (8f * stamp - 23f * spring),
                effect = AgentCharacterEffect.IMPACT.takeIf { stamp > 0.82f },
            ) else eyes.copy(
                translationY = size * (0.27f * flatten - 0.43f * spring),
                scaleX = 1f + 0.40f * flatten - 0.18f * spring,
                scaleY = 1f - 0.53f * flatten + 0.26f * spring,
                eyesClosed = flatten > 0.62f,
                effect = AgentCharacterEffect.PUFF.takeIf { spring > 0.58f },
            )
        }
        AgentCharacterAction.CRAB_CHASE -> {
            val step = sin((beat * 8f + if (actor) 0f else 0.65f) * PI.toFloat()) * contact
            eyes.copy(
                translationX = delta.x * (if (actor) 0.48f else -0.22f) * approach + direction * size * 0.17f * step,
                translationY = delta.y * (if (actor) 0.42f else 0f) * approach + size * 0.16f * contact,
                rotationZ = direction * 22f * step,
                scaleX = 1f + 0.14f * contact,
                scaleY = 1f - 0.19f * contact,
                effect = AgentCharacterEffect.PUFF.takeIf { step < -0.83f },
            )
        }
        AgentCharacterAction.MIRRORED_SNEEZE -> {
            val delay = if (actor) 0f else 0.23f
            val inhale = prankHop(progress, 0.10f + delay, 0.37f + delay)
            val sneeze = prankHop(progress, 0.31f + delay, 0.60f + delay)
            eyes.copy(
                translationX = delta.x * 0.20f * approach - direction * size * 0.28f * sneeze,
                translationY = delta.y * 0.15f * approach - size * 0.27f * sneeze,
                rotationZ = direction * (19f * inhale - 35f * sneeze),
                scaleX = 1f + 0.23f * inhale - 0.13f * sneeze,
                scaleY = 1f - 0.14f * inhale + 0.16f * sneeze,
                eyesClosed = sneeze > 0.66f,
                effect = AgentCharacterEffect.PUFF.takeIf { sneeze > 0.69f },
                effectOffset = Offset(direction * size * 0.32f, -size * 0.04f),
            )
        }
        AgentCharacterAction.SHADOW_BOX -> {
            val jab = sin((beat * 10f + if (actor) 0f else 0.80f) * PI.toFloat()) * contact
            val guard = prankHop(progress, 0.15f, 0.35f)
            eyes.copy(
                translationX = delta.x * 0.14f * approach + direction * size * 0.20f * jab,
                translationY = delta.y * 0.11f * approach - size * (0.06f * abs(jab) + 0.17f * guard),
                rotationZ = direction * (30f * jab - 13f * guard),
                scaleX = 1f + 0.12f * jab,
                effect = AgentCharacterEffect.IMPACT.takeIf { jab > 0.88f },
                effectOffset = Offset(direction * size * 0.35f, -size * 0.06f),
            )
        }
        AgentCharacterAction.DISTRACT_AND_DART -> {
            val distract = prankHop(progress, 0.09f, 0.42f)
            val dart = prankHop(progress, 0.38f, 0.85f)
            if (actor) eyes.copy(
                translationX = delta.x * 0.87f * dart - direction * size * 0.12f * distract,
                translationY = delta.y * 0.77f * dart - size * (0.27f * dart + 0.14f * distract),
                rotationZ = direction * (27f * dart - 16f * distract),
                lookDirection = direction * (dart - distract),
                effect = AgentCharacterEffect.PUFF.takeIf { dart > 0.65f },
                effectOffset = Offset(-direction * size * 0.32f, size * 0.12f),
            ) else eyes.copy(
                lookDirection = direction * (dart - distract),
                eyesClosed = progress in 0.32f..0.41f,
                effect = AgentCharacterEffect.STARS.takeIf { dart > 0.91f },
            )
        }
        AgentCharacterAction.SIT_AND_BOUNCE -> {
            val seat = prankRise(progress, 0.22f, 0.43f) * (1f - prankRise(progress, 0.60f, 0.86f))
            val launch = prankHop(progress, 0.41f, 0.85f)
            if (actor) eyes.copy(
                translationX = delta.x * 0.36f * approach,
                translationY = delta.y * 0.33f * approach + size * 0.28f * seat,
                rotationZ = direction * 8f * seat,
                scaleX = 1f + 0.22f * seat,
                scaleY = 1f - 0.31f * seat,
                effect = AgentCharacterEffect.PUFF.takeIf { progress in 0.39f..0.54f },
            ) else eyes.copy(
                translationX = -direction * size * 0.24f * launch,
                translationY = -size * 0.48f * launch,
                rotationZ = -direction * 28f * launch,
                scaleY = 1f + 0.12f * launch,
                effect = AgentCharacterEffect.STARS.takeIf { launch > 0.79f },
            )
        }
        AgentCharacterAction.RUBBER_REBOUND -> {
            val impact = prankHop(progress, 0.28f, 0.55f)
            val recoil = prankHop(progress, if (actor) 0.43f else 0.40f, if (actor) 0.82f else 0.79f)
            val snap = prankHop(progress, 0.71f, 0.97f)
            eyes.copy(
                translationX = delta.x * 0.43f * approach - direction * size * (0.27f * recoil - 0.12f * snap),
                translationY = delta.y * 0.36f * approach - size * (0.27f * recoil + 0.13f * snap),
                rotationZ = direction * (13f * impact - 35f * recoil + 18f * snap),
                scaleX = 1f + 0.24f * impact - 0.19f * recoil,
                scaleY = 1f - 0.29f * impact + 0.21f * recoil,
                eyesClosed = impact > 0.64f,
                effect = if (actor) AgentCharacterEffect.IMPACT.takeIf { impact > 0.82f }
                    else AgentCharacterEffect.STARS.takeIf { recoil > 0.82f },
            )
        }
        else -> null
    }
}
