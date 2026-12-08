package com.constx.onvyra.ui.components.ai

import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal fun moreFriendlyAgentPose(frame: AgentPlayFrame): AgentCharacterPose? = with(frame) {
    val calm = eyes.copy(angry = false)
    val toward = delta * approach
    val sharedDirection = if (actor) direction else -direction
    when (action) {
        AgentCharacterAction.FRIENDLY_HEART_OFFER -> {
            val lift = friendlyArc(progress, .20f, .44f)
            val float = friendlyEase(progress, .41f, .78f)
            val assent = friendlyArc(progress, .59f, .89f)
            val position = toward * if (actor) .31f else .10f
            calm.copy(
                translationX = position.x,
                translationY = position.y + size * (if (actor) .10f * lift else .06f * assent),
                rotationZ = direction * if (actor) 13f * lift else 9f * assent,
                scaleY = 1f - if (actor) .12f * lift else .05f * assent,
                eyesClosed = if (actor) lift > .72f else assent > .52f,
                effect = AgentCharacterEffect.HEART.takeIf { actor && progress in 0.40f..0.78f },
                effectOffset = Offset(direction * size * .32f, size * (.12f - .32f * float)),
            )
        }
        AgentCharacterAction.FRIENDLY_ENCOURAGE -> {
            val nods = if (actor) {
                friendlyArc(progress, .22f, .39f) + .63f * friendlyArc(progress, .41f, .57f)
            } else friendlyArc(progress, .56f, .84f)
            val steady = friendlyHold(progress, .15f, .33f, .70f, .88f)
            val position = toward * if (actor) .18f else .29f
            calm.copy(
                translationX = position.x + direction * size * .055f * steady,
                translationY = position.y + size * (if (actor) .13f else -.12f) * nods,
                rotationZ = direction * (if (actor) 14f else -11f) * nods,
                scaleY = 1f + (if (actor) -.12f else .14f) * nods,
                eyesClosed = actor && nods > .79f,
                effect = AgentCharacterEffect.STARS.takeIf { !actor && nods > .72f },
            )
        }
        AgentCharacterAction.FRIENDLY_HUG_REQUEST -> {
            val beckon = friendlyArc(progress, .12f, .30f) + friendlyArc(progress, .32f, .47f) * .72f
            val close = friendlyHold(progress, .41f, .58f, .72f, .91f)
            val squeeze = friendlyArc(progress, .57f, .78f)
            val position = delta * (close * if (actor) .34f else .44f)
            calm.copy(
                translationX = position.x,
                translationY = position.y - size * (if (actor) .17f * beckon else .12f * squeeze),
                rotationZ = direction * (if (actor) -14f * beckon + 10f * squeeze else 17f * close),
                scaleX = 1f + .14f * squeeze,
                scaleY = 1f - .13f * squeeze + if (actor) .08f * beckon else 0f,
                eyesClosed = squeeze > .66f,
                effect = AgentCharacterEffect.HEART.takeIf { !actor && squeeze > .84f },
            )
        }
        AgentCharacterAction.FRIENDLY_REUNION -> {
            val retreat = friendlyArc(progress, .07f, .38f)
            val rapprochement = friendlyHold(progress, .38f, .60f, .72f, .91f)
            val sharedHop = friendlyArc(progress, .57f, .81f)
            val position = delta * (.34f * rapprochement)
            calm.copy(
                translationX = position.x - direction * size * .23f * retreat,
                translationY = position.y - size * .17f * sharedHop,
                rotationZ = direction * (-25f * retreat + 14f * rapprochement),
                scaleY = 1f + .13f * sharedHop,
                lookDirection = direction * (rapprochement - .55f * retreat),
                eyesClosed = sharedHop > .72f,
                effect = AgentCharacterEffect.SPARKLES.takeIf { actor && sharedHop > .79f },
                effectOffset = delta * .5f - position + Offset(0f, size * .05f),
            )
        }
        AgentCharacterAction.FRIENDLY_COMFORT_PAT -> {
            val pat = friendlyArc(progress, .33f, .48f) + .74f * friendlyArc(progress, .51f, .68f)
            val settle = friendlyHold(progress, .50f, .66f, .75f, .91f)
            val position = toward * if (actor) .42f else .085f
            calm.copy(
                translationX = position.x + direction * size * (if (actor) .12f * pat else .035f * settle),
                translationY = position.y + size * (if (actor) -.075f * pat else .065f * settle),
                rotationZ = direction * (if (actor) 18f * pat else 9f * settle),
                scaleY = 1f - .065f * settle,
                eyesClosed = if (actor) pat > .81f else settle > .44f,
                effect = when {
                    !actor && progress in 0.14f..0.45f -> AgentCharacterEffect.TEAR
                    !actor && settle > .80f -> AgentCharacterEffect.HEART
                    else -> null
                },
                effectOffset = Offset(direction * size * .19f, 0f),
            )
        }
        AgentCharacterAction.FRIENDLY_LAUGH_ALONG -> {
            val burst = if (actor) friendlyHold(progress, .15f, .30f, .63f, .77f)
            else friendlyHold(progress, .27f, .43f, .73f, .90f)
            val chuckle = friendlyOscillate(progress + if (actor) 0f else .058f, 7) * burst
            val position = toward * .20f
            val squeeze = abs(chuckle)
            calm.copy(
                translationX = position.x + size * .037f * chuckle,
                translationY = position.y + size * .087f * squeeze,
                rotationZ = (direction * -7f + 13f * chuckle) * burst,
                scaleX = 1f + .115f * squeeze,
                scaleY = 1f - .145f * squeeze,
                eyesClosed = burst > .56f,
                effect = AgentCharacterEffect.SPARKLES.takeIf { !actor && chuckle > .90f },
                effectOffset = Offset(-direction * size * .21f, size * .14f),
            )
        }
        AgentCharacterAction.DAILY_WALK_TOGETHER -> {
            val walking = friendlyHold(progress, .16f, .31f, .73f, .90f)
            val stride = friendlyOscillate(beat + if (actor) 0f else .125f, 4) * walking
            val position = toward * .20f
            calm.copy(
                translationX = position.x + sharedDirection * size * (.31f * walking + .045f * stride),
                translationY = position.y - size * .11f * abs(stride),
                rotationZ = sharedDirection * (9f * walking + 12f * stride),
                scaleY = 1f + .06f * abs(stride),
                lookDirection = sharedDirection * walking,
            )
        }
        AgentCharacterAction.DAILY_MIRROR_GROOM -> {
            val tidy = friendlyHold(progress, .24f, .36f, .68f, .82f)
            val sweep = friendlyOscillate(beat, 3) * tidy
            val position = toward * if (actor) .49f else .07f
            calm.copy(
                translationX = position.x + direction * size * (if (actor) .08f * sweep else 0f),
                translationY = position.y + size * (if (actor) .17f * tidy - .065f * sweep else .04f * tidy),
                rotationZ = direction * if (actor) 12f * tidy + 9f * sweep else -10f * tidy,
                scaleY = 1f - (if (actor) .13f else .04f) * tidy,
                eyesClosed = !actor && tidy > .64f,
                effect = AgentCharacterEffect.SPARKLES.takeIf { actor && progress in 0.61f..0.76f },
                effectOffset = delta * .64f - position + Offset(0f, size * .29f),
            )
        }
        AgentCharacterAction.DAILY_SHARED_SCREEN -> {
            val watch = friendlyHold(progress, .20f, .35f, .75f, .91f)
            val reaction = if (actor) friendlyArc(progress, .50f, .66f) else friendlyArc(progress, .58f, .76f)
            val position = toward * .30f
            val vertical = position.y + size * (.075f * watch - .11f * reaction)
            calm.copy(
                translationX = position.x,
                translationY = vertical,
                rotationZ = direction * (12f * watch - 19f * reaction),
                scaleY = 1f - .06f * watch + .12f * reaction,
                eyesClosed = reaction > .79f,
                effect = AgentCharacterEffect.SPARKLES.takeIf { actor && watch > .65f },
                effectOffset = delta * .5f - Offset(position.x, vertical) + Offset(0f, size * .43f),
            )
        }
        AgentCharacterAction.DAILY_SET_DOWN_GIFT -> {
            val setDown = friendlyArc(progress, .24f, .50f)
            val stepBack = friendlyHold(progress, .49f, .62f, .78f, .93f)
            val notice = friendlyArc(progress, .59f, .83f)
            val position = toward * if (actor) .35f - .16f * stepBack else .11f * stepBack
            val vertical = position.y + if (actor) size * .18f * setDown else -size * .11f * notice
            calm.copy(
                translationX = position.x,
                translationY = vertical,
                rotationZ = direction * if (actor) 27f * setDown else -12f * notice,
                scaleY = 1f + if (actor) -.18f * setDown else .11f * notice,
                eyesClosed = if (actor) setDown > .84f else false,
                effect = when {
                    actor && progress in 0.39f..0.81f -> AgentCharacterEffect.GIFT
                    !actor && notice > .82f -> AgentCharacterEffect.HEART
                    else -> null
                },
                effectOffset = if (actor) delta * .53f - Offset(position.x, vertical) + Offset(0f, size * .30f)
                else Offset(-direction * size * .15f, 0f),
            )
        }
        AgentCharacterAction.DAILY_STARGAZE -> {
            val gaze = friendlyHold(progress, .19f, .37f, .72f, .89f)
            val flicker = friendlyEase(progress, .41f, .79f)
            val position = toward * .19f
            calm.copy(
                translationX = position.x + sharedDirection * size * .07f * gaze,
                translationY = position.y - size * .07f * gaze,
                rotationZ = -sharedDirection * (19f + 5f * flicker) * gaze,
                scaleY = 1f + .105f * gaze,
                lookDirection = sharedDirection * gaze,
                effect = AgentCharacterEffect.STARS.takeIf { !actor && gaze > .75f },
                effectOffset = Offset(sharedDirection * size * (.13f + .18f * flicker), -size * .095f),
            )
        }
        AgentCharacterAction.DAILY_QUIET_COUNTDOWN -> {
            val countIn = friendlyArc(progress, .19f, .33f) + friendlyArc(progress, .37f, .51f) +
                friendlyArc(progress, .55f, .69f)
            val reset = friendlyArc(progress, .70f, .87f)
            calm.copy(
                translationY = if (actor) size * (.105f * countIn - .16f * reset) else 0f,
                rotationZ = direction * if (actor) 9f * countIn else 0f,
                scaleY = 1f - if (actor) .080f * countIn else 0f,
                eyesClosed = countIn > .60f,
                effect = AgentCharacterEffect.SPARKLES.takeIf { actor && reset > .72f },
            )
        }
        else -> null
    }
}

private fun friendlyEase(progress: Float, start: Float, end: Float): Float {
    val linear = ((progress - start) / (end - start)).coerceIn(0f, 1f)
    return linear * linear * (3f - 2f * linear)
}

private fun friendlyHold(progress: Float, start: Float, settle: Float, leave: Float, end: Float): Float =
    friendlyEase(progress, start, settle) * (1f - friendlyEase(progress, leave, end))

private fun friendlyArc(progress: Float, start: Float, end: Float): Float =
    sin(friendlyEase(progress, start, end) * PI.toFloat()).coerceAtLeast(0f)

private fun friendlyOscillate(progress: Float, cycles: Int): Float =
    sin(progress * cycles * 2f * PI.toFloat())
