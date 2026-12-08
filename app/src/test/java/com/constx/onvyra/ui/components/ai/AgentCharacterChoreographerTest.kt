package com.constx.onvyra.ui.components.ai

import androidx.compose.ui.geometry.Offset
import com.constx.onvyra.data.ai.tools.AgentDelegationStatus.COMPLETED
import com.constx.onvyra.data.ai.tools.AgentDelegationStatus.FAILED
import com.constx.onvyra.data.ai.tools.AgentDelegationStatus.QUEUED
import com.constx.onvyra.data.ai.tools.AgentDelegationStatus.RUNNING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

class AgentCharacterChoreographerTest {
    @Test
    fun loneActiveWorkerHopsWithoutNeedingAPair() {
        assertFalse(hasVisibleAgentPair(listOf(RUNNING), listOf(0)))
        assertEquals(AgentCharacterPose(), activeAgentIdlePose(32f, 0f))
        val airborne = activeAgentIdlePose(32f, .069f)
        assertTrue(airborne.translationY < -8f)
        assertTrue(airborne.scaleY > 1f)
        assertEquals(0f, activeAgentIdlePose(32f, .13f).translationY, .001f)
    }

    @Test
    fun unrelatedProgressKeepsSceneWhileParticipantsStopWhenTheirStatusChanges() {
        val waitingPartner = listOf(RUNNING, QUEUED, QUEUED)
        val visible = listOf(0, 1)
        val scene = AgentCharacterScene(0, 1, AgentCharacterAction.PAT, targetMoves = false)
        assertTrue(hasVisibleAgentPair(waitingPartner, visible))
        assertTrue(scene.canPlay(waitingPartner, visible))
        assertTrue(scene.canPlay(listOf(RUNNING, QUEUED, FAILED), visible))
        assertFalse(scene.canPlay(waitingPartner, listOf(0)))
        assertFalse(scene.canPlay(listOf(COMPLETED, RUNNING, QUEUED), visible))
        assertFalse(scene.canPlay(listOf(RUNNING, RUNNING, QUEUED), visible))
        assertFalse(hasVisibleAgentPair(listOf(RUNNING, FAILED), visible))

        val twoActiveWorkers = scene.copy(targetMoves = true)
        assertTrue(twoActiveWorkers.canPlay(listOf(RUNNING, RUNNING), visible))
        assertFalse(twoActiveWorkers.canPlay(listOf(RUNNING, COMPLETED), visible))
    }

    @Test
    fun visibleRunningWorkerMayInteractWithVisibleParkedWorker() {
        val choreographer = AgentCharacterChoreographer(Random(19))
        val statuses = listOf(QUEUED, RUNNING, QUEUED, RUNNING)
        val visible = listOf(0, 1, 9, 0)
        val scene = checkNotNull(choreographer.next(statuses, visible))

        assertEquals(1, scene.actorIndex)
        assertEquals(0, scene.targetIndex)
        assertFalse(scene.targetMoves)
        assertFalse(scene.action.movesBoth)
        assertNull(choreographer.next(statuses, listOf(0, 2)))
    }

    @Test
    fun twoVisibleRunningWorkersCanMoveInOneScene() {
        val choreographer = AgentCharacterChoreographer(Random(30))
        val statuses = listOf(RUNNING, RUNNING)
        val scene = checkNotNull(choreographer.next(statuses, listOf(0, 1)))

        assertTrue(scene.targetMoves)
        assertNotEquals(scene.actorIndex, scene.targetIndex)
    }

    @Test
    fun retaliationWaitsForVictimToRunAndPranksterToFinish() {
        val choreographer = AgentCharacterChoreographer(Random(7))
        val visible = listOf(0, 1)
        val prank = AgentCharacterScene(0, 1, AgentCharacterAction.KICK, targetMoves = false)
        choreographer.reachedTarget(prank, listOf(RUNNING, QUEUED))

        assertFalse(checkNotNull(choreographer.next(listOf(RUNNING, QUEUED), visible)).retaliation)
        assertFalse(checkNotNull(choreographer.next(listOf(RUNNING, RUNNING), visible)).retaliation)
        assertNull(choreographer.next(listOf(COMPLETED, RUNNING), listOf(1)))

        val statuses = listOf(COMPLETED, RUNNING)
        val response = checkNotNull(choreographer.next(statuses, visible))
        assertTrue(response.retaliation)
        assertEquals(1, response.actorIndex)
        assertEquals(0, response.targetIndex)
        assertFalse(response.targetMoves)
        choreographer.reachedTarget(response, statuses)
        assertFalse(checkNotNull(choreographer.next(statuses, visible)).retaliation)
    }

    @Test
    fun aPairBlendsCompatibleFamiliesAndDoesNotImmediatelyRepeatAnAction() {
        val statuses = listOf(RUNNING, RUNNING)
        val choreographer = AgentCharacterChoreographer(Random(19), runSeed = 32)
        val actions = List(160) {
            checkNotNull(choreographer.next(statuses, listOf(0, 1))).also {
                choreographer.reachedTarget(it, statuses)
            }.action
        }
        assertTrue(actions.zipWithNext().all { (first, second) -> first != second })
        val adjacentFamilies = actions.zipWithNext { first, second -> setOf(first.style, second.style) }
        assertTrue(setOf(AgentInteractionStyle.MISCHIEVOUS, AgentInteractionStyle.PRANK) in adjacentFamilies)
        assertTrue(setOf(AgentInteractionStyle.FRIENDLY, AgentInteractionStyle.DAILY) in adjacentFamilies)
        assertTrue(actions.any { it.style == AgentInteractionStyle.PLAYFUL })
    }

    @Test
    fun oppositeActionsRequireNeutralPlayOrReconciliationAndRemainUncommon() {
        val visible = listOf(0, 1)
        val statuses = listOf(RUNNING, RUNNING)
        val rough = AgentCharacterScene(0, 1, AgentCharacterAction.KICK, targetMoves = true)
        val affectionate = rough.copy(action = AgentCharacterAction.CUDDLE_SWAY)
        val neutral = rough.copy(action = AgentCharacterAction.DANCE)
        val makingUp = rough.copy(action = AgentCharacterAction.FRIENDLY_BOW)
        fun AgentCharacterAction.isAffectionate() =
            style in setOf(AgentInteractionStyle.FRIENDLY, AgentInteractionStyle.DAILY) && !reconciliation
        fun AgentCharacterAction.isMischief() =
            style in setOf(AgentInteractionStyle.MISCHIEVOUS, AgentInteractionStyle.PRANK)

        var afterNeutral = 0
        var afterReconciliation = 0
        var reverseAfterNeutral = 0
        repeat(160) { seed ->
            val choreographer = AgentCharacterChoreographer(Random(seed), runSeed = seed)
            choreographer.reachedTarget(rough, statuses)
            // The participants may be selected in either order. Their history is shared.
            assertFalse(checkNotNull(choreographer.next(statuses, visible)).action.isAffectionate())
            choreographer.reachedTarget(neutral, statuses)
            if (checkNotNull(choreographer.next(statuses, visible)).action.isAffectionate()) afterNeutral++
            choreographer.reachedTarget(rough, statuses)
            choreographer.reachedTarget(makingUp, statuses)
            if (checkNotNull(choreographer.next(statuses, visible)).action.isAffectionate()) afterReconciliation++

            choreographer.reachedTarget(affectionate, statuses)
            assertFalse(checkNotNull(choreographer.next(statuses, visible)).action.isMischief())
            choreographer.reachedTarget(neutral, statuses)
            if (checkNotNull(choreographer.next(statuses, visible)).action.isMischief()) reverseAfterNeutral++
        }
        val range = 1..50
        assertTrue("After a neutral scene: $afterNeutral", afterNeutral in range)
        assertTrue("After making up: $afterReconciliation", afterReconciliation in range)
        assertTrue("After a neutral scene in reverse: $reverseAfterNeutral", reverseAfterNeutral in range)
    }

    @Test
    fun ordinaryFriendlyScenesDoNotQueueRetaliationAndParkedPartnersKeepTheirSlots() {
        val visible = listOf(0, 1)
        val waiting = listOf(RUNNING, QUEUED)
        val choreographer = AgentCharacterChoreographer(Random(30))
        val comfort = AgentCharacterScene(0, 1, AgentCharacterAction.FRIENDLY_REASSURE, targetMoves = false)
        choreographer.reachedTarget(comfort, waiting)

        val response = checkNotNull(choreographer.next(listOf(COMPLETED, RUNNING), visible))
        assertFalse(response.retaliation)
        assertFalse(response.targetMoves)
        assertFalse(response.action.movesBoth)
    }

    @Test
    fun sceneCooldownSurvivesActivityChangesAndExpiresInTheConfiguredRange() {
        val clock = TestTimeSource()
        val choreographer = AgentCharacterChoreographer(Random(42), clock = clock)
        assertEquals(0L, choreographer.remainingCooldownMillis())
        choreographer.startCooldown()
        val cooldown = choreographer.remainingCooldownMillis()
        assertTrue(cooldown in 2_000L..3_500L)
        choreographer.next(listOf(COMPLETED, RUNNING), listOf(0, 1))
        clock += 1_250.milliseconds
        assertEquals(cooldown - 1_250L, choreographer.remainingCooldownMillis())
        clock += 3_500.milliseconds
        assertEquals(0L, choreographer.remainingCooldownMillis())
    }

    @Test
    fun parkedTargetKeepsBodyAtHomeAndSettledActorSnapsToItsSlot() {
        val centers = mapOf(0 to Offset(34f, 48f), 1 to Offset(102f, 48f))
        val scene = AgentCharacterScene(0, 1, AgentCharacterAction.SQUASH, targetMoves = true)
        val motion = AgentCharacterMotion(scene, 0.5f)

        val queued = motion.poseFor(1, QUEUED, centers, 46f)
        assertEquals(AgentCharacterPose(), queued.copy(
            lookDirection = 0f, angry = false, effect = null,
        ))
        assertTrue(queued.angry)
        assertEquals(AgentCharacterEffect.STARS, queued.effect)
        assertNotEquals(1f, motion.poseFor(1, RUNNING, centers, 46f).scaleY)
        assertEquals(AgentCharacterPose(), motion.poseFor(0, COMPLETED, centers, 46f))
    }

    @Test
    fun everyActionStartsAndEndsAtOriginalSlots() {
        val centers = mapOf(0 to Offset(34f, 48f), 1 to Offset(102f, 48f))
        assertEquals(120, AgentCharacterAction.entries.size)
        for (action in AgentCharacterAction.entries) {
            val scene = AgentCharacterScene(0, 1, action, targetMoves = true)
            for (actor in centers.keys) {
                for (progress in listOf(0f, 1f)) {
                    assertEquals(action.name, AgentCharacterPose(),
                        AgentCharacterMotion(scene, progress).poseFor(actor, RUNNING, centers, 46f))
                }
            }
        }
    }

    @Test
    fun expandedScenesRenderDistinctChangesAndParkedBodiesStayStill() {
        val centers = mapOf(0 to Offset(34f, 48f), 1 to Offset(102f, 107f))
        val phases = List(21) { (it + 1) / 22f }
        val newActions = AgentCharacterAction.entries.filter { it.render != null }
        assertEquals(97, newActions.size)
        val effects = mutableSetOf<AgentCharacterEffect>()
        for (action in newActions) {
            val scene = AgentCharacterScene(0, 1, action, targetMoves = true)
            val actorPoses = phases.map { AgentCharacterMotion(scene, it).poseFor(0, RUNNING, centers, 46f) }
            val replies = phases.map { AgentCharacterMotion(scene, it).poseFor(1, RUNNING, centers, 46f) }
            assertTrue(action.name, actorPoses.any { it != AgentCharacterPose() })
            assertTrue(action.name, replies.any { it != AgentCharacterPose() })
            effects += (actorPoses + replies).mapNotNull { it.effect }

            for (progress in phases) {
                val parked = AgentCharacterMotion(scene, progress).poseFor(1, QUEUED, centers, 46f)
                assertEquals(action.name, AgentCharacterPose(), parked.copy(
                    lookDirection = 0f,
                    angry = false,
                    effect = null,
                    effectOffset = Offset.Zero,
                    eyesClosed = false,
                ))
            }
        }
        val newEffects = setOf(AgentCharacterEffect.HEART, AgentCharacterEffect.BALL, AgentCharacterEffect.GIFT,
            AgentCharacterEffect.LIGHTNING, AgentCharacterEffect.SNOOZE, AgentCharacterEffect.TEAR,
            AgentCharacterEffect.SPARKLES)
        for (effect in newEffects) assertNotNull(effects.find { it == effect })
    }

}
