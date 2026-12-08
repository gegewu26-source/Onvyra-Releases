package com.constx.onvyra.ui.components.ai

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal fun dailyAgentPose(frame: AgentPlayFrame): AgentCharacterPose? = with(frame) {
    val calm = eyes.copy(angry = false)
    val approachOffset = delta * approach
    val sameHeading = if (actor) direction else -direction
    when (action) {
        AgentCharacterAction.FRIENDLY_HANDCLASP -> {
            val clasp = dailyHold(progress, .25f, .40f, .64f, .83f)
            val shake = dailyWave(beat, 3) * clasp
            val position = approachOffset * .30f + Offset(size * .045f * sameHeading * shake, size * .085f * abs(shake))
            calm.copy(
                translationX = position.x,
                translationY = position.y,
                rotationZ = direction * 8f * clasp + sameHeading * 10f * shake,
                scaleY = 1f - .09f * abs(shake),
                effect = AgentCharacterEffect.SPARKLES.takeIf { actor && clasp > .80f },
                effectOffset = delta * .5f - position + Offset(0f, size * .29f),
            )
        }
        AgentCharacterAction.FRIENDLY_REASSURE -> {
            val nod = dailyHop(progress, .30f, .49f) + dailyHop(progress, .53f, .71f) * .65f
            val relief = dailyHold(progress, .54f, .64f, .73f, .88f)
            val position = approachOffset * if (actor) .46f else .12f
            calm.copy(
                translationX = position.x,
                translationY = position.y + size * if (actor) .105f * nod else .04f * relief,
                rotationZ = direction * if (actor) 11f * nod else 6f * relief,
                scaleY = 1f - if (actor) .09f * nod else .045f * relief,
                eyesClosed = if (actor) nod > .81f else relief > .56f,
                effect = AgentCharacterEffect.HEART.takeIf { !actor && relief > .60f },
            )
        }
        AgentCharacterAction.FRIENDLY_BOW -> {
            val bow = if (actor) dailyHop(progress, .19f, .52f) else dailyHop(progress, .52f, .80f)
            val dip = bow * bow
            val position = approachOffset * if (actor) .17f else .09f
            calm.copy(
                translationX = position.x + direction * size * .055f * dip,
                translationY = position.y + size * .14f * dip,
                rotationZ = direction * 34f * dip,
                scaleX = 1f + .085f * dip,
                scaleY = 1f - .23f * dip,
                eyesClosed = dip > .67f,
            )
        }
        AgentCharacterAction.FRIENDLY_BACK_HUG -> {
            val shelter = dailyHold(progress, .23f, .42f, .69f, .88f)
            val surprise = dailyHop(progress, .31f, .50f)
            val squeeze = dailyHop(progress, .48f, .77f)
            val position = delta * (if (actor) .64f * approach else -.10f * shelter)
            calm.copy(
                translationX = position.x + sameHeading * size * .07f * squeeze,
                translationY = position.y - size * (if (actor) .095f * shelter else .17f * surprise),
                rotationZ = if (actor) direction * -17f * squeeze else sameHeading * (18f * surprise - 7f * shelter),
                scaleX = 1f + .13f * squeeze,
                scaleY = 1f - .15f * squeeze + if (actor) 0f else .10f * surprise,
                eyesClosed = squeeze > .68f,
                effect = AgentCharacterEffect.HEART.takeIf { actor && squeeze > .75f },
                effectOffset = Offset(direction * size * .23f, -size * .09f),
            )
        }
        AgentCharacterAction.FRIENDLY_HEAD_LEAN -> {
            val rest = dailyHold(progress, .32f, .45f, .68f, .87f)
            val breathing = dailyWave(beat, 2) * rest
            val position = approachOffset * if (actor) .31f else .25f
            calm.copy(
                translationX = position.x + direction * size * .085f * rest,
                translationY = position.y + size * (if (actor) .12f * rest else -.045f * rest),
                rotationZ = direction * (if (actor) 27f else 11f) * rest + breathing * 3f,
                scaleY = 1f - .035f * rest + .025f * breathing,
                eyesClosed = actor && rest > .72f,
            )
        }
        AgentCharacterAction.FRIENDLY_PEEK_RECONCILE -> {
            val backTurn = dailyHop(progress, .08f, .39f)
            val peek = dailyHop(progress, if (actor) .29f else .39f, if (actor) .54f else .64f)
            val returnNear = dailyHold(progress, .43f, .60f, .72f, .91f)
            val position = delta * (.27f * returnNear)
            calm.copy(
                translationX = position.x - direction * size * .18f * backTurn,
                translationY = position.y + size * .035f * backTurn - size * .11f * peek,
                rotationZ = direction * (21f * returnNear - 24f * backTurn),
                lookDirection = direction * (returnNear + .35f * peek - .80f * backTurn),
                eyesClosed = backTurn > .86f || returnNear > .90f && actor,
                effect = AgentCharacterEffect.SPARKLES.takeIf { !actor && returnNear > .85f },
                effectOffset = Offset(direction * size * .21f, -size * .06f),
            )
        }
        AgentCharacterAction.DAILY_WAKEUP -> {
            val rouse = dailyHop(progress, .31f, .49f) + dailyHop(progress, .51f, .68f)
            val wake = dailyHop(progress, .61f, .83f)
            val position = approachOffset * if (actor) .33f else .08f
            calm.copy(
                translationX = position.x + direction * size * (if (actor) .075f * rouse else -.04f * wake),
                translationY = position.y - size * if (actor) .20f * rouse else .12f * wake,
                rotationZ = direction * if (actor) 14f * rouse else -13f * wake,
                scaleY = 1f + if (actor) .08f * rouse else .10f * wake,
                eyesClosed = !actor && (progress in 0.13f..0.55f || wake > .86f),
                effect = when {
                    !actor && progress in 0.16f..0.45f -> AgentCharacterEffect.SNOOZE
                    !actor && wake > .64f -> AgentCharacterEffect.SPARKLES
                    else -> null
                },
            )
        }
        AgentCharacterAction.DAILY_SHARE_SNACK -> {
            val offer = dailyHold(progress, .23f, .36f, .59f, .75f)
            val taste = dailyHop(progress, if (actor) .40f else .56f, if (actor) .58f else .77f)
            val position = approachOffset * if (actor) .34f else .19f
            calm.copy(
                translationX = position.x + direction * size * .055f * offer,
                translationY = position.y + size * .095f * taste,
                rotationZ = direction * (13f * taste + 3f * offer),
                scaleX = 1f + .095f * taste,
                scaleY = 1f - .12f * taste,
                eyesClosed = taste > .54f,
                effect = AgentCharacterEffect.SPARKLES.takeIf { taste > .75f },
                effectOffset = Offset(direction * size * .16f, size * .25f),
            )
        }
        AgentCharacterAction.DAILY_SIDE_BY_SIDE -> {
            val settle = dailyHold(progress, .23f, .38f, .72f, .88f)
            val attention = dailyWave(beat, 2) * settle
            val position = approachOffset * .27f
            calm.copy(
                translationX = position.x + sameHeading * size * .075f * attention,
                translationY = position.y + size * .125f * settle,
                rotationZ = sameHeading * (9f * settle + 6f * attention),
                scaleX = 1f + .08f * settle,
                scaleY = 1f - .12f * settle,
                lookDirection = sameHeading * (.68f * settle + .24f * attention),
                eyesClosed = settle > .86f && abs(attention) < .16f,
            )
        }
        AgentCharacterAction.DAILY_PIGGYBACK -> {
            val carry = dailyHold(progress, .29f, .43f, .66f, .83f)
            val climb = dailyHop(progress, .15f, .44f)
            val walk = dailyWave(beat, 3) * carry
            val position = approachOffset * if (actor) .79f else .12f
            calm.copy(
                translationX = position.x + sameHeading * size * (.095f * carry + .047f * walk),
                translationY = position.y - size * (if (actor) .38f * carry + .17f * climb else .08f * abs(walk)),
                rotationZ = sameHeading * ((if (actor) -8f else 10f) * carry + 8f * walk),
                scaleY = 1f - if (actor) .035f * carry else .10f * abs(walk),
                lookDirection = sameHeading * carry,
                effect = AgentCharacterEffect.PUFF.takeIf { !actor && walk > .81f },
                effectOffset = Offset(-sameHeading * size * .21f, size * .34f),
            )
        }
        else -> null
    }
}

private fun dailyRamp(progress: Float, from: Float, to: Float): Float {
    val t = ((progress - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun dailyHold(progress: Float, from: Float, inEnd: Float, outStart: Float, to: Float): Float =
    dailyRamp(progress, from, inEnd) * (1f - dailyRamp(progress, outStart, to))

private fun dailyHop(progress: Float, from: Float, to: Float): Float =
    sin(dailyRamp(progress, from, to) * PI.toFloat()).coerceAtLeast(0f)

private fun dailyWave(progress: Float, periods: Int): Float = sin(progress * periods * 2f * PI.toFloat())
