package com.constx.onvyra.ui.components.ai

import android.animation.ValueAnimator
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.constx.onvyra.data.ai.tools.AgentDelegationProgress
import com.constx.onvyra.data.ai.tools.AgentDelegationStatus
import com.constx.onvyra.ui.components.ai.AgentInteractionStyle.DAILY
import com.constx.onvyra.ui.components.ai.AgentInteractionStyle.FRIENDLY
import com.constx.onvyra.ui.components.ai.AgentInteractionStyle.MISCHIEVOUS
import com.constx.onvyra.ui.components.ai.AgentInteractionStyle.PLAYFUL
import com.constx.onvyra.ui.components.ai.AgentInteractionStyle.PRANK
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

internal enum class AgentCharacterEffect { STARS, PUFF, IMPACT, HEART, BALL, SPARKLES, SNOOZE, GIFT, LIGHTNING, TEAR }

private enum class PairTone { MISCHIEF, FRIENDSHIP }

internal enum class AgentInteractionStyle { MISCHIEVOUS, FRIENDLY, PLAYFUL, PRANK, DAILY }

private val AgentInteractionStyle.tone: PairTone?
    get() = when (this) {
        MISCHIEVOUS, PRANK -> PairTone.MISCHIEF
        FRIENDLY, DAILY -> PairTone.FRIENDSHIP
        PLAYFUL -> null
    }

internal data class AgentCharacterPose(
    val translationX: Float = 0f,
    val translationY: Float = 0f,
    val rotationZ: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val lookDirection: Float = 0f,
    val angry: Boolean = false,
    val effect: AgentCharacterEffect? = null,
    val effectOffset: Offset = Offset.Zero,
    val eyesClosed: Boolean = false,
)

internal data class AgentPlayFrame(
    val action: AgentCharacterAction,
    val actor: Boolean,
    val targetMoves: Boolean,
    val progress: Float,
    val approach: Float,
    val contact: Float,
    val beat: Float,
    val delta: Offset,
    val direction: Float,
    val size: Float,
    val eyes: AgentCharacterPose,
)

internal enum class AgentCharacterAction(
    val durationMillis: Int,
    val movesBoth: Boolean = true,
    val style: AgentInteractionStyle = MISCHIEVOUS,
    val render: ((AgentPlayFrame) -> AgentCharacterPose?)? = null,
    val reconciliation: Boolean = false,
) {
    PAT(1_620, false),
    FIST_FLURRY(1_900, false),
    HEAD_PERCH(1_880, false),
    KICK(1_660, false),
    FACE_OFF(1_660, false),
    WOBBLE(1_750),
    SPIN(1_820),
    BACKWARD_ROLL(1_920),
    SPRING_BACK(1_940),
    TOPPLE(1_790),
    STARS(1_690),
    SQUASH(1_740),
    ESCAPE(1_900),
    ALTERNATING_PATS(1_890),
    DUST_CLOUD(2_030),
    STARTLED_HOP(1_740),
    DRAG(1_990),
    SHAKE_FREE(1_770),
    WRESTLE(2_030),
    DANGLING(1_940),
    BALL_BOUNCE(1_900),
    TUMBLE_TOGETHER(2_030),
    SNEAK_POUNCE(1_820),

    CUDDLE_SWAY(1_970, style = FRIENDLY, render = ::friendlyAgentPose),
    HEAD_STROKE(1_630, movesBoth = false, style = FRIENDLY, render = ::friendlyAgentPose),
    HEART_EXCHANGE(1_940, movesBoth = false, style = FRIENDLY, render = ::friendlyAgentPose),
    CATCH_HUG(1_720, style = FRIENDLY, render = ::friendlyAgentPose),
    HUG_SPIN(2_000, style = FRIENDLY, render = ::friendlyAgentPose),
    APOLOGY(1_720, movesBoth = false, style = FRIENDLY, render = ::extraAgentPose, reconciliation = true),
    COMFORT(1_960, style = FRIENDLY, render = ::extraAgentPose),
    PEEK_GLANCES(1_680, style = FRIENDLY, render = ::extraAgentPose),
    CHEER(1_760, movesBoth = false, style = FRIENDLY, render = ::extraAgentPose),
    NAP(2_030, style = DAILY, render = ::extraAgentPose),
    GIFT(1_880, movesBoth = false, style = DAILY, render = ::extraAgentPose),
    FRIENDLY_HANDCLASP(2_020, style = FRIENDLY, render = ::dailyAgentPose),
    FRIENDLY_REASSURE(1_860, movesBoth = false, style = FRIENDLY, render = ::dailyAgentPose),
    FRIENDLY_BOW(1_820, movesBoth = false, style = FRIENDLY, render = ::dailyAgentPose, reconciliation = true),
    FRIENDLY_BACK_HUG(2_010, style = FRIENDLY, render = ::dailyAgentPose),
    FRIENDLY_HEAD_LEAN(1_950, style = FRIENDLY, render = ::dailyAgentPose),
    FRIENDLY_PEEK_RECONCILE(2_020, style = FRIENDLY, render = ::dailyAgentPose, reconciliation = true),
    DAILY_WAKEUP(1_880, movesBoth = false, style = DAILY, render = ::dailyAgentPose),
    DAILY_SHARE_SNACK(2_040, movesBoth = false, style = DAILY, render = ::dailyAgentPose),
    DAILY_SIDE_BY_SIDE(2_060, style = DAILY, render = ::dailyAgentPose),
    DAILY_PIGGYBACK(2_170, style = DAILY, render = ::dailyAgentPose),
    FRIENDLY_HEART_OFFER(1_880, movesBoth = false, style = FRIENDLY, render = ::moreFriendlyAgentPose),
    FRIENDLY_ENCOURAGE(1_960, style = FRIENDLY, render = ::moreFriendlyAgentPose),
    FRIENDLY_HUG_REQUEST(2_090, style = FRIENDLY, render = ::moreFriendlyAgentPose),
    FRIENDLY_REUNION(2_110, style = FRIENDLY, render = ::moreFriendlyAgentPose, reconciliation = true),
    FRIENDLY_COMFORT_PAT(1_900, movesBoth = false, style = FRIENDLY, render = ::moreFriendlyAgentPose),
    FRIENDLY_LAUGH_ALONG(1_860, style = FRIENDLY, render = ::moreFriendlyAgentPose),
    DAILY_WALK_TOGETHER(2_160, style = DAILY, render = ::moreFriendlyAgentPose),
    DAILY_MIRROR_GROOM(2_030, movesBoth = false, style = DAILY, render = ::moreFriendlyAgentPose),
    DAILY_SHARED_SCREEN(2_100, style = DAILY, render = ::moreFriendlyAgentPose),
    DAILY_SET_DOWN_GIFT(2_000, movesBoth = false, style = DAILY, render = ::moreFriendlyAgentPose),
    DAILY_STARGAZE(2_120, style = DAILY, render = ::moreFriendlyAgentPose),
    DAILY_QUIET_COUNTDOWN(1_950, movesBoth = false, style = DAILY, render = ::moreFriendlyAgentPose),

    SYNCHRONIZED_JUMPS(1_850, style = PLAYFUL, render = ::friendlyAgentPose),
    ALTERNATING_JUMPS(1_920, style = PLAYFUL, render = ::friendlyAgentPose),
    ORBIT(2_030, style = PLAYFUL, render = ::friendlyAgentPose),
    DANCE(1_960, movesBoth = false, style = PLAYFUL, render = ::friendlyAgentPose),
    CHASE(2_080, style = PLAYFUL, render = ::friendlyAgentPose),
    RACE(1_960, style = PLAYFUL, render = ::friendlyAgentPose),
    HEAD_BUMP(1_670, style = PLAYFUL, render = ::friendlyAgentPose),
    HIGH_FIVE(1_750, style = PLAYFUL, render = ::friendlyAgentPose),
    SOMERSAULTS(1_900, style = PLAYFUL, render = ::friendlyAgentPose),
    SEESAW(1_880, style = PLAYFUL, render = ::friendlyAgentPose),
    BALL_PASS(2_050, style = PLAYFUL, render = ::friendlyAgentPose),
    LONG_JUMP(1_940, style = PLAYFUL, render = ::friendlyAgentPose),
    MIMIC(1_810, movesBoth = false, style = PLAYFUL, render = ::extraAgentPose),
    SHRINK(1_800, style = PLAYFUL, render = ::extraAgentPose),
    GROW(1_870, style = PLAYFUL, render = ::extraAgentPose),
    BALLOON_FLOAT(1_990, style = PLAYFUL, render = ::extraAgentPose),
    POSITION_SWAP(1_900, style = PLAYFUL, render = ::extraAgentPose),
    FLYING_SPIRAL(2_100, style = PLAYFUL, render = ::extraAgentPose),
    MIRROR_DANCE(1_980, style = PLAYFUL, render = ::additionalPlayAgentPose),
    HOPSCOTCH(1_940, style = PLAYFUL, render = ::additionalPlayAgentPose),
    TUG_AND_REBOUND(2_070, style = PLAYFUL, render = ::additionalPlayAgentPose),
    SPIN_CLAP(1_970, style = PLAYFUL, render = ::additionalPlayAgentPose),
    STACK_AND_HOP(2_040, style = PLAYFUL, render = ::additionalPlayAgentPose),
    BLINK_CONTEST(1_720, movesBoth = false, style = PLAYFUL, render = ::additionalPlayAgentPose),
    LEAPFROG(2_090, style = PLAYFUL, render = ::additionalPlayAgentPose),
    SLALOM_RACE(2_110, style = PLAYFUL, render = ::additionalPlayAgentPose),
    SIDE_BY_SIDE_SWING(1_980, style = PLAYFUL, render = ::additionalPlayAgentPose),
    MAGIC_STAR_SHOWER(2_110, movesBoth = false, style = PLAYFUL, render = ::magicPlayAgentPose),
    PORTAL_POP(2_040, movesBoth = false, style = PLAYFUL, render = ::magicPlayAgentPose),
    MAGIC_PUPPET_LIFT(2_140, style = PLAYFUL, render = ::magicPlayAgentPose),
    SCALE_EXCHANGE(2_070, style = PLAYFUL, render = ::magicPlayAgentPose),
    COMET_CATCH(2_140, style = PLAYFUL, render = ::magicPlayAgentPose),
    BALANCE_THE_BALL(2_040, movesBoth = false, style = PLAYFUL, render = ::magicPlayAgentPose),
    FIGURE_EIGHT(2_180, style = PLAYFUL, render = ::magicPlayAgentPose),
    CHECKERBOARD_SHUFFLE(2_110, style = PLAYFUL, render = ::magicPlayAgentPose),
    RIBBON_WEAVE(2_100, movesBoth = false, style = PLAYFUL, render = ::magicPlayAgentPose),
    DODGE_THE_BALL(2_050, style = PLAYFUL, render = ::magicPlayAgentPose),
    FIREWORK_FINALE(2_170, style = PLAYFUL, render = ::magicPlayAgentPose),
    SKATE_TOGETHER(2_150, style = PLAYFUL, render = ::magicPlayAgentPose),

    PEEKABOO(1_570, movesBoth = false, style = PRANK, render = ::extraAgentPose),
    PLAY_DEAD(1_830, movesBoth = false, style = PRANK, render = ::extraAgentPose),
    BLOW_FUR(1_740, movesBoth = false, style = PRANK, render = ::extraAgentPose),
    JELLY_BUMP(1_750, render = ::extraAgentPose),
    SKID(1_870, style = PRANK, render = ::extraAgentPose),
    DOUBLE_STARS(1_800, render = ::extraAgentPose),
    STATIC_SHOCK(1_900, style = PRANK, render = ::extraAgentPose),
    FAKE_LUNGE(1_790, movesBoth = false, style = PRANK, render = ::prankAgentPose),
    SNEAK_BEHIND(2_030, movesBoth = false, style = PRANK, render = ::prankAgentPose),
    SILLY_FACE(1_830, movesBoth = false, style = PRANK, render = ::prankAgentPose),
    TICKLE_DODGE(1_950, style = PRANK, render = ::prankAgentPose),
    DODGE_AND_TRIP(2_090, style = PRANK, render = ::prankAgentPose),
    HEAD_RUFFLE(1_910, movesBoth = false, style = PRANK, render = ::prankAgentPose),
    FALSE_WHISTLE(1_840, movesBoth = false, style = PRANK, render = ::morePrankAgentPose),
    KNOCK_AND_HIDE(1_980, movesBoth = false, style = PRANK, render = ::morePrankAgentPose),
    BOOP_AND_FREEZE(1_890, movesBoth = false, style = PRANK, render = ::morePrankAgentPose),
    WIND_UP_SLAP(1_970, render = ::morePrankAgentPose),
    LATE_DODGE(2_020, style = PRANK, render = ::morePrankAgentPose),
    FLAT_AND_POP(2_060, render = ::morePrankAgentPose),
    CRAB_CHASE(2_060, style = PRANK, render = ::morePrankAgentPose),
    MIRRORED_SNEEZE(2_100, style = PRANK, render = ::morePrankAgentPose),
    SHADOW_BOX(2_030, render = ::morePrankAgentPose),
    DISTRACT_AND_DART(2_050, movesBoth = false, style = PRANK, render = ::morePrankAgentPose),
    SIT_AND_BOUNCE(2_050, style = PRANK, render = ::morePrankAgentPose),
    RUBBER_REBOUND(2_070, render = ::morePrankAgentPose),
}

internal data class AgentCharacterScene(
    val actorIndex: Int,
    val targetIndex: Int,
    val action: AgentCharacterAction,
    val targetMoves: Boolean,
    val retaliation: Boolean = false,
) {
    fun canPlay(statuses: List<AgentDelegationStatus>, visibleIndices: List<Int>): Boolean {
        if (actorIndex !in visibleIndices || targetIndex !in visibleIndices ||
            statuses.getOrNull(actorIndex) != AgentDelegationStatus.RUNNING
        ) return false
        val targetStatus = statuses.getOrNull(targetIndex)
        return if (targetMoves) targetStatus == AgentDelegationStatus.RUNNING
        else targetStatus == AgentDelegationStatus.QUEUED || targetStatus == AgentDelegationStatus.COMPLETED
    }
}

/** Animation memory belongs to this run and never changes worker state. */
internal class AgentCharacterChoreographer(
    private val random: Random = Random.Default,
    private val runSeed: Int = 0,
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    private val pranksters = mutableMapOf<Int, Int>()
    private val pairs = mutableMapOf<Pair<Int, Int>, PairHistory>()
    private var previousAction: AgentCharacterAction? = null
    private var cooldownUntil = clock.markNow()

    // A stable preference gives each pair some character without fixing every scene to one style.
    private fun interactionPreference(first: Int, second: Int): AgentInteractionStyle {
        val pairSeed = (minOf(first, second).toLong() shl 32) xor maxOf(first, second).toLong()
        val seed = (runSeed.toLong() * -7046029254386353131L) xor pairSeed
        return AgentInteractionStyle.entries.random(Random(seed))
    }

    private fun pairHistory(first: Int, second: Int): PairHistory =
        pairs.getOrPut(minOf(first, second) to maxOf(first, second)) {
            PairHistory(interactionPreference(first, second))
        }

    fun remainingCooldownMillis(): Long = (-cooldownUntil.elapsedNow()).inWholeMilliseconds.coerceAtLeast(0L)

    fun startCooldown() {
        cooldownUntil = clock.markNow() + random.nextLong(2_000L, 3_501L).milliseconds
    }

    fun next(statuses: List<AgentDelegationStatus>, visibleIndices: List<Int>): AgentCharacterScene? {
        val visible = visibleIndices.distinct().filter { it in statuses.indices }
        val running = visible.filter { statuses[it] == AgentDelegationStatus.RUNNING }
        val parked = visible.filter {
            statuses[it] == AgentDelegationStatus.QUEUED || statuses[it] == AgentDelegationStatus.COMPLETED
        }
        for (actor in running) {
            val formerPrankster = pranksters[actor] ?: continue
            if (formerPrankster in parked && statuses[formerPrankster] == AgentDelegationStatus.COMPLETED) {
                val history = pairHistory(actor, formerPrankster)
                if (history.allows(AgentCharacterAction.FIST_FLURRY)) {
                    return select(actor, formerPrankster, AgentCharacterAction.FIST_FLURRY,
                        targetMoves = false, retaliation = true)
                }
            }
        }
        val actor = running.randomOrNull(random) ?: return null
        val peers = running.filter { it != actor }
        val targetMoves = peers.isNotEmpty() && (parked.isEmpty() || random.nextBoolean())
        val target = (if (targetMoves) peers else parked).randomOrNull(random) ?: return null
        val history = pairHistory(actor, target)
        val eligible = (if (targetMoves) AgentCharacterAction.entries else stationaryActions).filter(history::allows)
        val fresh = eligible.filter { it != previousAction && !history.recent(it) }
        val pool = fresh.ifEmpty { eligible.filterNot { it == previousAction }.ifEmpty { eligible } }
        val weighted = pool.groupBy(AgentCharacterAction::style).map { (style, actions) ->
            actions to history.weight(style)
        }
        var draw = random.nextInt(weighted.sumOf { it.second })
        val action = weighted.first { (_, weight) ->
            draw -= weight
            draw < 0
        }.first.random(random)
        return select(actor, target, action, targetMoves)
    }

    private fun select(actor: Int, target: Int, action: AgentCharacterAction, targetMoves: Boolean,
        retaliation: Boolean = false): AgentCharacterScene {
        pairHistory(actor, target).remember(action)
        previousAction = action
        return AgentCharacterScene(actor, target, action, targetMoves, retaliation)
    }

    fun reachedTarget(scene: AgentCharacterScene, statuses: List<AgentDelegationStatus>) {
        pairHistory(scene.actorIndex, scene.targetIndex).contact(scene.action)
        if (scene.retaliation) {
            pranksters.remove(scene.actorIndex)
        } else if (
            scene.action.style.tone == PairTone.MISCHIEF && scene.action != AgentCharacterAction.FACE_OFF &&
            !scene.targetMoves &&
            statuses.getOrNull(scene.targetIndex) == AgentDelegationStatus.QUEUED &&
            statuses.getOrNull(scene.actorIndex) == AgentDelegationStatus.RUNNING
        ) {
            pranksters.putIfAbsent(scene.targetIndex, scene.actorIndex)
        }
    }

    private class PairHistory(private val preferred: AgentInteractionStyle) {
        private val recentActions = ArrayDeque<AgentCharacterAction>()
        private var tone: PairTone? = null
        private var settled = false

        fun allows(action: AgentCharacterAction): Boolean =
            !opposes(action.style) || settled ||
                tone == PairTone.MISCHIEF && action.reconciliation

        fun weight(style: AgentInteractionStyle): Int = when {
            opposes(style) -> if (settled) 1 else 2
            style == recentActions.lastOrNull()?.style -> 3
            style == preferred -> 8
            style.tone != null && style.tone == tone -> 6
            else -> 5
        }

        fun recent(action: AgentCharacterAction): Boolean = action in recentActions

        fun remember(action: AgentCharacterAction) {
            if (recentActions.size == 3) recentActions.removeFirst()
            recentActions.addLast(action)
        }

        fun contact(action: AgentCharacterAction) {
            val nextTone = action.style.tone
            if (nextTone == null || action.reconciliation) {
                if (tone != null) settled = true
            } else {
                tone = nextTone
                settled = false
            }
        }

        private fun opposes(style: AgentInteractionStyle): Boolean =
            tone != null && style.tone != null && style.tone != tone
    }

    private companion object {
        val stationaryActions = AgentCharacterAction.entries.filterNot { it.movesBoth }
    }
}

@Composable
internal fun agentCharacterAnimationsEnabled(): Boolean = ValueAnimator.areAnimatorsEnabled()

@Composable
internal fun rememberAgentCharacterMotion(
    workers: List<AgentDelegationProgress>,
    runKey: Any?,
    expanded: Boolean,
    visibleWorkerIndices: List<Int>,
): State<AgentCharacterMotion?> {
    val statuses by rememberUpdatedState(workers.map { it.status })
    val visibleIndices by rememberUpdatedState(visibleWorkerIndices)
    val enabled = agentCharacterAnimationsEnabled()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val choreographer = remember(runKey) { AgentCharacterChoreographer(runSeed = runKey?.hashCode() ?: 0) }
    val motion = remember(runKey, expanded, enabled) {
        mutableStateOf<AgentCharacterMotion?>(null)
    }

    LaunchedEffect(motion, lifecycle) {
        if (!expanded || !enabled) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive && ValueAnimator.areAnimatorsEnabled()) {
                snapshotFlow { hasVisibleAgentPair(statuses, visibleIndices) }.first { it }
                delay(choreographer.remainingCooldownMillis())
                if (!ValueAnimator.areAnimatorsEnabled()) break
                val scene = choreographer.next(statuses, visibleIndices) ?: continue
                var contacted = false
                var completed = false
                try {
                    AnimationState(initialValue = 0f).animateTo(
                        1f,
                        tween(durationMillis = scene.action.durationMillis, easing = LinearEasing),
                    ) {
                        if (!scene.canPlay(statuses, visibleIndices) || !ValueAnimator.areAnimatorsEnabled()) {
                            cancelAnimation()
                        } else {
                            motion.value = AgentCharacterMotion(scene, value)
                            if (!contacted && value in 0.35f..0.75f) {
                                contacted = true
                                choreographer.reachedTarget(scene, statuses)
                            }
                            completed = value >= 1f
                        }
                    }
                } finally {
                    motion.value = null
                    if (completed) choreographer.startCooldown()
                }
            }
        }
    }
    return motion
}

internal fun hasVisibleAgentPair(
    statuses: List<AgentDelegationStatus>,
    visibleIndices: List<Int>,
): Boolean {
    val visible = visibleIndices.distinct().mapNotNull(statuses::getOrNull)
    return AgentDelegationStatus.RUNNING in visible && visible.count {
        it == AgentDelegationStatus.RUNNING || it == AgentDelegationStatus.QUEUED ||
            it == AgentDelegationStatus.COMPLETED
    } > 1
}

/** Short, recognizable bounce even when an active worker has no suitable partner. */
internal fun activeAgentIdlePose(avatarSizePx: Float, phase: Float): AgentCharacterPose {
    val cycle = (phase * 5f).mod(1f)
    val flight = ((cycle - .035f) / .59f).coerceIn(0f, 1f)
    val lift = sin(flight * PI.toFloat()).coerceAtLeast(0f)
    val squash = 1f - abs((cycle - .65f) / .08f).coerceAtMost(1f)
    if (lift == 0f && squash == 0f) return AgentCharacterPose()
    return AgentCharacterPose(
        translationX = avatarSizePx * .12f * lift * (2f * flight - 1f),
        translationY = -avatarSizePx * .30f * lift,
        rotationZ = lift * (2f * flight - 1f) * 22f,
        scaleX = 1f + .095f * squash - .055f * lift,
        scaleY = 1f - .12f * squash + .085f * lift,
    )
}

internal data class AgentCharacterMotion(
    val scene: AgentCharacterScene,
    val progress: Float,
) {
    val actorIndex: Int get() = scene.actorIndex
    val targetIndex: Int get() = scene.targetIndex

    /**
     * Transforms the art within its fixed slot. A queued or settled target can react with
     * its eyes and a small emblem, while its avatar and touch target stay anchored.
     */
    fun poseFor(
        index: Int,
        status: AgentDelegationStatus,
        centers: Map<Int, Offset>,
        avatarSizePx: Float,
    ): AgentCharacterPose {
        if (progress <= 0f || progress >= 1f) return AgentCharacterPose()
        if (index != actorIndex && index != targetIndex || avatarSizePx <= 0f) return AgentCharacterPose()
        val actor = index == actorIndex
        if (actor && status != AgentDelegationStatus.RUNNING) return AgentCharacterPose()
        val center = centers[index] ?: return AgentCharacterPose()
        val other = centers[if (actor) targetIndex else actorIndex] ?: return AgentCharacterPose()
        val delta = other - center
        val direction = if (delta.x < 0) -1f else 1f
        val approach = ramp(progress, 0f, 0.28f) * (1f - ramp(progress, 0.75f, 1f))
        val contact = ramp(progress, 0.27f, 0.40f) * (1f - ramp(progress, 0.69f, 0.80f))
        val beat = ((progress - 0.28f) / 0.48f).coerceIn(0f, 1f)
        val eyeReaction = AgentCharacterPose(
            lookDirection = direction * approach,
            angry = scene.action.style == MISCHIEVOUS && contact > 0.65f,
        )
        val targetMoves = scene.targetMoves && (actor || status == AgentDelegationStatus.RUNNING)
        val playPose = scene.action.render?.invoke(
            AgentPlayFrame(scene.action, actor, targetMoves, progress, approach, contact, beat, delta,
                direction, avatarSizePx, eyeReaction),
        )

        if (!actor && !targetMoves) {
            if (playPose != null) return playPose.copy(
                translationX = 0f, translationY = 0f, rotationZ = 0f, scaleX = 1f, scaleY = 1f,
            )
            val stars = contact > 0.60f && scene.action != AgentCharacterAction.FACE_OFF
            return eyeReaction.copy(effect = AgentCharacterEffect.STARS.takeIf { stars })
        }
        val pose = playPose ?: if (actor) {
            actorPose(delta, direction, avatarSizePx, approach, contact, beat, eyeReaction)
        } else {
            partnerPose(delta, direction, avatarSizePx, approach, contact, beat, eyeReaction)
        }
        return pose.copy(
            translationX = (center.x + pose.translationX).coerceIn(
                centers.values.minOf { it.x } - avatarSizePx * 0.10f,
                centers.values.maxOf { it.x } + avatarSizePx * 0.10f,
            ) - center.x,
            translationY = (center.y + pose.translationY).coerceIn(
                centers.values.minOf { it.y } - avatarSizePx * 0.50f,
                centers.values.maxOf { it.y } + avatarSizePx * 0.15f,
            ) - center.y,
        )
    }

    private fun actorPose(
        delta: Offset,
        direction: Float,
        size: Float,
        approach: Float,
        hit: Float,
        beat: Float,
        eyes: AgentCharacterPose,
    ): AgentCharacterPose {
        val gap = size * if (scene.targetMoves) 0.59f else 0.53f
        val distance = (abs(delta.x) - gap).coerceAtLeast(0f)
        val pulse = wave(beat, 3)
        val arc = abs(wave(progress, 2))
        val actor = eyes.copy(
            translationX = direction * distance * approach * if (scene.targetMoves) 0.87f else 1f,
            translationY = delta.y * approach * 0.83f - size * 0.13f * arc,
        )
        fun lunge(strength: Float) = actor.copy(
            translationX = actor.translationX + direction * size * strength * pulse * hit,
            rotationZ = direction * 19f * pulse * hit,
            effect = AgentCharacterEffect.IMPACT.takeIf { hit > 0.6f && pulse > 0.45f },
        )
        return when (scene.action) {
            AgentCharacterAction.PAT, AgentCharacterAction.WOBBLE,
            AgentCharacterAction.STARS, AgentCharacterAction.STARTLED_HOP -> lunge(0.15f)
            AgentCharacterAction.FIST_FLURRY -> lunge(if (scene.retaliation) 0.25f else 0.19f)
            AgentCharacterAction.KICK, AgentCharacterAction.SPRING_BACK,
            AgentCharacterAction.BALL_BOUNCE -> lunge(0.22f).copy(
                translationY = actor.translationY - size * 0.13f * hit,
                rotationZ = -direction * 24f * hit,
            )
            AgentCharacterAction.HEAD_PERCH, AgentCharacterAction.SQUASH,
            AgentCharacterAction.WRESTLE, AgentCharacterAction.SNEAK_POUNCE -> actor.copy(
                translationX = delta.x * approach * if (scene.targetMoves) 0.86f else 1f,
                translationY = delta.y * approach - size * (0.46f - 0.09f * pulse) * approach,
                rotationZ = direction * if (scene.action == AgentCharacterAction.SNEAK_POUNCE) 34f * hit else 8f * hit,
                effect = AgentCharacterEffect.IMPACT.takeIf { hit > 0.8f && pulse < -0.45f },
            )
            AgentCharacterAction.ALTERNATING_PATS -> lunge(0.17f)
            AgentCharacterAction.DUST_CLOUD -> lunge(0.22f).copy(
                rotationZ = direction * 32f * pulse * hit,
                effect = AgentCharacterEffect.PUFF.takeIf { hit > 0.4f },
            )
            AgentCharacterAction.DRAG, AgentCharacterAction.DANGLING -> actor.copy(
                translationX = actor.translationX - direction * size * 0.26f * hit,
                translationY = actor.translationY - size * 0.20f * hit,
                rotationZ = -direction * 16f * hit,
            )
            AgentCharacterAction.TUMBLE_TOGETHER -> actor.copy(
                translationY = actor.translationY - size * 0.21f * abs(pulse) * hit,
                rotationZ = direction * 360f * ramp(beat, 0.05f, 0.95f),
            )
            AgentCharacterAction.FACE_OFF -> actor
            else -> lunge(0.18f)
        }
    }

    private fun partnerPose(
        delta: Offset,
        direction: Float,
        size: Float,
        approach: Float,
        hit: Float,
        beat: Float,
        eyes: AgentCharacterPose,
    ): AgentCharacterPose {
        val pulse = wave(beat, 3)
        val partner = eyes.copy(
            translationX = delta.x * 0.11f * approach,
            translationY = delta.y * 0.11f * approach,
        )
        val slide = -direction * size * hit
        val spin = -direction * 360f * ramp(beat, 0.05f, 0.95f)
        val stars = AgentCharacterEffect.STARS.takeIf { hit > 0.52f }
        return when (scene.action) {
            AgentCharacterAction.PAT, AgentCharacterAction.WOBBLE -> partner.copy(rotationZ = 26f * pulse * hit)
            AgentCharacterAction.FIST_FLURRY -> partner.copy(
                scaleX = 1f + 0.09f * hit,
                scaleY = 1f - 0.19f * hit,
                rotationZ = direction * 14f * pulse * hit,
            )
            AgentCharacterAction.HEAD_PERCH, AgentCharacterAction.SQUASH -> partner.copy(
                scaleX = 1f + 0.27f * hit,
                scaleY = 1f - 0.47f * hit,
                translationY = partner.translationY + size * 0.17f * hit,
                effect = stars,
            )
            AgentCharacterAction.SPIN -> partner.copy(rotationZ = spin)
            AgentCharacterAction.BACKWARD_ROLL -> partner.copy(
                translationX = partner.translationX + slide * 0.56f,
                rotationZ = spin,
            )
            AgentCharacterAction.KICK, AgentCharacterAction.SPRING_BACK -> partner.copy(
                translationX = partner.translationX + slide * 0.69f,
                translationY = partner.translationY - size * 0.50f * abs(wave(beat, 1)) * hit,
                rotationZ = -direction * 36f * hit,
                effect = stars,
            )
            AgentCharacterAction.TOPPLE -> partner.copy(
                rotationZ = 12f * pulse * hit - direction * 74f * hit,
                translationY = partner.translationY + size * 0.11f * hit,
                effect = stars,
            )
            AgentCharacterAction.STARS -> partner.copy(rotationZ = direction * 13f * hit, effect = stars)
            AgentCharacterAction.ESCAPE -> partner.copy(
                translationX = partner.translationX + slide * 0.65f,
                translationY = partner.translationY - size * 0.21f * abs(pulse) * hit,
                rotationZ = -direction * 16f * hit,
                effect = AgentCharacterEffect.PUFF.takeIf { hit > 0.63f },
            )
            AgentCharacterAction.ALTERNATING_PATS -> partner.copy(
                translationX = partner.translationX - direction * size * 0.19f * pulse * hit,
                rotationZ = direction * 19f * pulse * hit,
                effect = AgentCharacterEffect.IMPACT.takeIf { hit > 0.6f && pulse < -0.45f },
            )
            AgentCharacterAction.DUST_CLOUD -> partner.copy(
                rotationZ = -direction * 39f * pulse * hit,
                translationX = partner.translationX + slide * 0.23f * pulse,
                effect = AgentCharacterEffect.PUFF.takeIf { hit > 0.4f },
            )
            AgentCharacterAction.STARTLED_HOP, AgentCharacterAction.BALL_BOUNCE -> partner.copy(
                translationX = partner.translationX + slide * 0.31f,
                translationY = partner.translationY - size * 0.47f * abs(pulse) * hit,
                scaleY = 1f - 0.19f * (1f - abs(pulse)) * hit,
            )
            AgentCharacterAction.DRAG -> partner.copy(
                translationX = partner.translationX + delta.x * 0.12f * hit,
                translationY = partner.translationY + delta.y * 0.12f * hit,
                rotationZ = direction * 46f * hit,
            )
            AgentCharacterAction.SHAKE_FREE, AgentCharacterAction.WRESTLE -> partner.copy(
                translationX = partner.translationX + slide * 0.17f * wave(beat, 5),
                rotationZ = 25f * pulse * hit,
                scaleY = 1f - 0.24f * hit,
            )
            AgentCharacterAction.DANGLING -> partner.copy(
                translationY = partner.translationY - size * (0.31f + 0.08f * pulse) * hit,
                rotationZ = 26f * pulse * hit,
                scaleY = 1f + 0.17f * hit,
            )
            AgentCharacterAction.TUMBLE_TOGETHER -> partner.copy(
                translationX = partner.translationX + delta.x * 0.21f * hit,
                translationY = partner.translationY - size * 0.18f * abs(pulse) * hit,
                rotationZ = spin,
            )
            AgentCharacterAction.SNEAK_POUNCE -> partner.copy(
                rotationZ = -direction * 21f * hit,
                translationY = partner.translationY + size * 0.08f * hit,
                effect = stars,
            )
            AgentCharacterAction.FACE_OFF -> partner
            else -> error("Missing character pose for ${scene.action}")
        }
    }
}

private fun wave(fraction: Float, cycles: Int): Float =
    sin((fraction * cycles * 2.0 * PI)).toFloat()

private fun ramp(value: Float, start: Float, end: Float): Float {
    val fraction = ((value - start) / (end - start)).coerceIn(0f, 1f)
    return fraction * fraction * (3f - 2f * fraction)
}
