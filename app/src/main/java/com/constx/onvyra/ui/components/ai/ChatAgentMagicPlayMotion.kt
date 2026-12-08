package com.constx.onvyra.ui.components.ai

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal fun magicPlayAgentPose(frame: AgentPlayFrame): AgentCharacterPose? = with(frame) {
    val calm = eyes.copy(angry = false)
    when (action) {
        AgentCharacterAction.MAGIC_STAR_SHOWER -> {
            val cast = playHop(progress, .13f, .55f)
            val falling = playRamp(progress, .44f, .78f)
            val sweep = playRamp(progress, .31f, .55f)
            val body = delta * .24f * approach - Offset(0f, size * .13f * cast)
            val stardust = delta * (.24f + .74f * sweep) +
                Offset(size * .09f * playWave(falling, 2f), size * (-.28f + .52f * falling))
            if (actor) calm.copy(
                translationX = body.x,
                translationY = body.y,
                rotationZ = direction * (22f * cast - 8f * falling * approach),
                scaleY = 1f + .13f * cast,
                effect = AgentCharacterEffect.SPARKLES.takeIf { progress in 0.31f..0.78f },
                effectOffset = stardust - body,
            ) else calm.copy(
                lookDirection = direction * (1f - falling) * approach,
                eyesClosed = progress in 0.66f..0.73f,
                effect = AgentCharacterEffect.STARS.takeIf { progress in 0.70f..0.84f },
            )
        }

        AgentCharacterAction.PORTAL_POP -> {
            val fade = maxOf(playHop(progress, .27f, .47f), playHop(progress, .62f, .82f))
            val remote = progress in 0.37f..0.72f
            val arrive = playHop(progress, .41f, .59f)
            if (actor) calm.copy(
                translationX = if (remote) delta.x * .79f else -direction * size * .08f * fade,
                translationY = (if (remote) delta.y * .79f else 0f) - size * (.16f * arrive + .12f * fade),
                rotationZ = direction * (26f * fade - 19f * arrive),
                scaleX = 1f - .92f * fade + .08f * arrive,
                scaleY = 1f - .92f * fade + .13f * arrive,
                eyesClosed = fade > .6f,
                effect = AgentCharacterEffect.PUFF.takeIf { fade > .57f },
            ) else calm.copy(
                lookDirection = direction * (if (remote) 1f else -.4f) * approach,
                eyesClosed = progress in 0.37f..0.43f,
                effect = AgentCharacterEffect.SPARKLES.takeIf { progress in 0.43f..0.57f },
            )
        }

        AgentCharacterAction.MAGIC_PUPPET_LIFT -> {
            val suspended = playRamp(progress, .23f, .42f) * (1f - playRamp(progress, .65f, .83f))
            val bob = playWave(beat, 2f) * suspended
            val release = playHop(progress, .79f, .94f)
            if (actor) calm.copy(
                translationX = delta.x * .25f * approach + direction * size * .09f * bob,
                translationY = delta.y * .25f * approach + size * .10f * suspended,
                rotationZ = direction * (18f * suspended + 14f * bob),
                scaleY = 1f - .14f * suspended,
                effect = AgentCharacterEffect.LIGHTNING.takeIf { suspended > .65f },
                effectOffset = delta * .17f + Offset(0f, -size * .08f),
            ) else calm.copy(
                translationX = delta.x * .17f * suspended,
                translationY = -size * (.37f * suspended + .07f * bob) + size * .09f * release,
                rotationZ = direction * (22f * suspended - 26f * bob),
                scaleY = 1f + .16f * suspended - .17f * release,
                eyesClosed = release > .72f,
                effect = AgentCharacterEffect.PUFF.takeIf { release > .75f },
                effectOffset = Offset(0f, size * .25f),
            )
        }

        AgentCharacterAction.SCALE_EXCHANGE -> {
            val first = playHop(progress, .22f, .52f)
            val second = playHop(progress, .52f, .82f)
            val sizeChange = if (actor) first - second else second - first
            val exchange = playHop(progress, .42f, .63f)
            calm.copy(
                translationX = delta.x * .28f * approach,
                translationY = delta.y * .28f * approach - size * .10f * sizeChange,
                rotationZ = direction * (-11f * first + 11f * second),
                scaleX = 1f + .38f * sizeChange,
                scaleY = 1f + .29f * sizeChange,
                eyesClosed = abs(sizeChange) > .87f,
                effect = AgentCharacterEffect.SPARKLES.takeIf { actor && exchange > .67f },
                effectOffset = delta * .23f - Offset(0f, size * .08f),
            )
        }

        AgentCharacterAction.COMET_CATCH -> {
            val fall = playRamp(progress, .20f, .56f)
            val sendBack = playRamp(progress, .66f, .89f)
            val catch = playHop(progress, .48f, .70f)
            val windUp = playHop(progress, .12f, .36f)
            val comet = delta * (.15f + .80f * (fall - sendBack)) +
                Offset(0f, size * (-.33f + .43f * fall - .31f * sendBack))
            val body = delta * (if (actor) .22f else .09f) * approach +
                Offset(0f, size * (if (actor) -.15f * windUp else .16f * catch))
            calm.copy(
                translationX = body.x,
                translationY = body.y,
                rotationZ = direction * (if (actor) 21f * windUp else -30f * catch),
                scaleY = if (actor) 1f + .12f * windUp else 1f - .24f * catch,
                eyesClosed = !actor && catch > .78f,
                effect = if (actor) AgentCharacterEffect.BALL.takeIf { progress in 0.23f..0.89f }
                else AgentCharacterEffect.IMPACT.takeIf { catch > .81f },
                effectOffset = if (actor) comet - body else Offset(0f, size * .13f),
            )
        }

        AgentCharacterAction.BALANCE_THE_BALL -> {
            val balancing = playRamp(progress, .18f, .34f) * (1f - playRamp(progress, .69f, .87f))
            val wobble = playWave(beat, 2.5f) * balancing
            if (actor) calm.copy(
                translationX = delta.x * .19f * approach + direction * size * .13f * wobble,
                translationY = delta.y * .19f * approach + size * .09f * balancing,
                rotationZ = direction * 23f * wobble,
                scaleY = 1f - .12f * balancing,
                lookDirection = -direction * wobble,
                effect = AgentCharacterEffect.BALL.takeIf { balancing > .32f },
                effectOffset = Offset(-direction * size * .16f * wobble, -size * .42f),
            ) else calm.copy(
                lookDirection = direction * (.75f * balancing + .19f * wobble),
                effect = AgentCharacterEffect.STARS.takeIf { progress in 0.74f..0.87f },
            )
        }

        AgentCharacterAction.FIGURE_EIGHT -> {
            // The crossing uses different elevations, so both characters remain readable.
            val turn = (beat * 2f + if (actor) 0f else .09f) * PI.toFloat()
            val side = if (actor) 1f else -1f
            val radius = minOf(abs(delta.x) * .41f, size * .64f)
            calm.copy(
                translationX = (delta.x * .5f - direction * radius * cos(turn)) * approach,
                translationY = delta.y * .5f * approach - size * (.21f + side * .15f * sin(turn * 2f)) * contact,
                rotationZ = direction * 23f * sin(turn) * contact,
                scaleX = 1f + .10f * abs(sin(turn)) * contact,
                effect = AgentCharacterEffect.SPARKLES.takeIf { actor && abs(cos(turn)) < .23f && contact > .7f },
            )
        }

        AgentCharacterAction.CHECKERBOARD_SHUFFLE -> {
            val phase = if (actor) 0f else .07f
            val forward = playHop(progress, .11f + phase, .32f + phase)
            val side = playHop(progress, .30f + phase, .52f + phase)
            val backward = playHop(progress, .49f + phase, .69f + phase)
            val settle = playHop(progress, .68f + phase, .89f + phase)
            calm.copy(
                translationX = direction * size * (.25f * forward - .21f * backward + .09f * settle),
                translationY = size * (.10f * side - .18f * forward - .11f * settle),
                rotationZ = direction * (9f * forward - 20f * side + 15f * backward),
                scaleX = 1f + .17f * side - .06f * backward,
                scaleY = 1f - .17f * side + .10f * settle,
                effect = AgentCharacterEffect.PUFF.takeIf { side + settle > .92f },
                effectOffset = Offset(0f, size * .31f),
            )
        }

        AgentCharacterAction.RIBBON_WEAVE -> {
            val draw = playRamp(progress, .24f, .78f)
            val flourish = playWave(draw, 2f)
            val trail = delta * (.16f + .72f * draw) - Offset(0f, size * (.13f + .18f * flourish))
            val anchor = delta * .18f * approach
            if (actor) calm.copy(
                translationX = anchor.x,
                translationY = anchor.y - size * .09f * flourish * contact,
                rotationZ = direction * (17f * flourish + 7f) * contact,
                scaleX = 1f + .09f * flourish * contact,
                effect = AgentCharacterEffect.SPARKLES.takeIf { progress in 0.25f..0.79f },
                effectOffset = trail - anchor,
            ) else calm.copy(
                lookDirection = direction * (.75f - .42f * draw) * approach,
                eyesClosed = progress in 0.73f..0.78f,
                effect = AgentCharacterEffect.SPARKLES.takeIf { progress in 0.77f..0.89f },
            )
        }

        AgentCharacterAction.DODGE_THE_BALL -> {
            val roll = playRamp(progress, .21f, .83f)
            val push = playHop(progress, .13f, .38f)
            val dodge = playHop(progress, .52f, .80f)
            if (actor) {
                val shoulder = delta * .31f * approach
                val body = shoulder + Offset(0f, size * .13f * push)
                val rollingBall = delta * (.19f + .95f * roll) +
                    Offset(0f, size * (.19f - .06f * abs(playWave(roll, 3f))))
                calm.copy(
                    translationX = body.x,
                    translationY = body.y,
                    rotationZ = direction * 27f * push,
                    scaleY = 1f - .16f * push,
                    effect = AgentCharacterEffect.BALL.takeIf { progress in 0.23f..0.84f },
                    effectOffset = rollingBall - body,
                )
            } else calm.copy(
                translationX = -direction * size * .24f * dodge,
                translationY = -size * .49f * dodge,
                rotationZ = -direction * 33f * dodge,
                scaleY = 1f + .12f * dodge,
                effect = AgentCharacterEffect.PUFF.takeIf { progress in 0.75f..0.85f },
                effectOffset = Offset(0f, size * .25f),
            )
        }

        AgentCharacterAction.FIREWORK_FINALE -> {
            val delay = if (actor) 0f else .14f
            val launch = playRamp(progress, .27f + delay, .57f + delay)
            val crouch = playHop(progress, .13f + delay, .33f + delay)
            val recoil = playHop(progress, .55f + delay, .77f + delay)
            val origin = delta * .22f * approach
            val flying = progress in (.32f + delay)..(.55f + delay)
            val burst = progress in (.55f + delay)..(.69f + delay)
            calm.copy(
                translationX = origin.x - direction * size * .09f * recoil,
                translationY = origin.y + size * (.13f * crouch - .18f * recoil),
                rotationZ = direction * (20f * crouch - 26f * recoil),
                scaleY = 1f - .27f * crouch + .14f * recoil,
                effect = when {
                    flying -> AgentCharacterEffect.BALL
                    burst -> AgentCharacterEffect.STARS
                    else -> null
                },
                effectOffset = Offset(direction * size * .16f * launch, -size * .32f * launch),
            )
        }

        AgentCharacterAction.SKATE_TOGETHER -> {
            val heading = if (actor) direction else -direction
            val glide = playHop(progress, .14f, .84f)
            val skate = playWave(beat + if (actor) 0f else .14f, 2f) * contact
            val brake = playHop(progress, .65f, .85f)
            calm.copy(
                translationX = heading * size * (.55f * glide + .10f * skate),
                translationY = -size * .12f * abs(skate) + size * .06f * brake,
                rotationZ = heading * (13f * glide + 17f * skate - 31f * brake),
                scaleX = 1f + .13f * brake,
                scaleY = 1f - .11f * brake + .07f * abs(skate),
                lookDirection = heading * glide,
                effect = AgentCharacterEffect.PUFF.takeIf { brake > .65f },
                effectOffset = Offset(-heading * size * .36f, size * .28f),
            )
        }

        else -> null
    }
}
