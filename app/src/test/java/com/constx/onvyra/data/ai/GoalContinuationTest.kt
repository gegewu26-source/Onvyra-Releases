package com.constx.onvyra.data.ai

import com.constx.onvyra.data.model.ChatGoal
import com.constx.onvyra.data.model.ChatGoalStatus
import com.constx.onvyra.data.model.ConversationConfig
import com.constx.onvyra.data.ai.tools.GENERATE_MEDIA_TOOL
import com.constx.onvyra.data.ai.tools.GENERATE_NATIVE_IMAGE_TOOL
import com.constx.onvyra.utils.JsonInstant
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalContinuationTest {
    @Test fun replyWithRemainingWorkDoesNotEndGoal() {
        val run = GoalContinuation(ChatGoal("Check two sources", ChatGoalStatus.RUNNING))
        val first = run.finishRound(UIMessage.assistant("Read source one. Source two is next.\n[[ONVYRA_GOAL:CONTINUE]]"))
        val second = run.finishRound(UIMessage.assistant("Checked both sources and confirmed they agree.\n[[ONVYRA_GOAL:COMPLETE]]\n"))

        assertEquals(ChatGoalStatus.RUNNING, first.status)
        assertEquals(ChatGoalStatus.COMPLETED, second.status)
        assertEquals("Checked both sources and confirmed they agree.", second.detail)
    }

    @Test fun completingMarkerRequiresVisibleResultAndIsHiddenWithTrailingBlankLine() {
        val run = GoalContinuation(ChatGoal("Verify output", ChatGoalStatus.RUNNING))
        val reply = UIMessage.assistant("[[ONVYRA_GOAL:COMPLETE]]\n\n")

        assertEquals(ChatGoalStatus.PAUSED, run.finishRound(reply).status)
        assertTrue(withoutGoalMarker(reply).toText().isBlank())
        assertFalse(withoutGoalMarker(UIMessage.assistant("Progress\n[[ONVYRA_G")).toText().contains("ONVYRA"))
    }

    @Test fun textProgressContinuesPastOldLimitAndRepeatedUpdatesPause() {
        val run = GoalContinuation(ChatGoal("Finish", ChatGoalStatus.RUNNING))
        val replies = (1..12).map { UIMessage.assistant("Checked item $it.\n[[ONVYRA_GOAL:CONTINUE]]") }
        replies.forEach { assertEquals(ChatGoalStatus.RUNNING, run.finishRound(it).status) }
        assertEquals(ChatGoalStatus.PAUSED, run.finishRound(replies.first()).status)
    }

    @Test fun imageWithoutTextContinuesToVerification() {
        val image = UIMessagePart.Image("file:///output.png")
        val replies = listOf(
            UIMessage.assistant("").copy(parts = listOf(image)),
            UIMessage.assistant("").copy(parts = listOf(UIMessagePart.Tool(
                toolCallId = "image-1",
                toolName = GENERATE_MEDIA_TOOL,
                input = """{"kind":"image","prompt":"A red bicycle"}""",
                output = listOf(image),
            ))),
        )
        replies.forEach { imageReply ->
            val run = GoalContinuation(ChatGoal("Draw one red bicycle", ChatGoalStatus.RUNNING))
            val imageRound = run.finishRound(imageReply)

            assertEquals(ChatGoalStatus.RUNNING, imageRound.status)
            assertTrue(run.awaitingImageReview)

            val next = run.finishRound(UIMessage.assistant(
                "The returned image shows one bicycle and its frame is red.\n[[ONVYRA_GOAL:COMPLETE]]",
            ))
            assertEquals(ChatGoalStatus.COMPLETED, next.status)
        }
    }

    @Test fun checkedImageCanBeRevisedButIdenticalRequestsDoNotRepeat() {
        val run = GoalContinuation(ChatGoal("Draw a red bicycle", ChatGoalStatus.RUNNING))
        val original = buildJsonObject { put("prompt", "Draw a bicycle") }
        val revised = buildJsonObject { put("prompt", "Draw a bicycle with a red frame") }
        val initialRevision = run.imageAttemptRevision(0)

        assertNull(run.imageRequestRejection(GENERATE_NATIVE_IMAGE_TOOL, original, 0))
        run.finishRound(UIMessage.assistant("").copy(parts = listOf(UIMessagePart.Image("file:///first.png"))))
        assertEquals(initialRevision, run.imageAttemptRevision(0))

        val review = run.finishRound(UIMessage.assistant(
            "The returned bicycle is blue. Change the frame to red.\n[[ONVYRA_GOAL:REVISE_IMAGE]]",
        ))
        assertEquals(ChatGoalStatus.RUNNING, review.status)
        assertFalse(run.awaitingImageReview)
        assertTrue(run.imageAttemptRevision(0) > initialRevision)
        assertNotNull(run.imageRequestRejection(GENERATE_NATIVE_IMAGE_TOOL, original, 0))
        assertNull(run.imageRequestRejection(GENERATE_NATIVE_IMAGE_TOOL, revised, 0))
        assertNull(run.imageRequestRejection(GENERATE_NATIVE_IMAGE_TOOL, original, 1))
    }

    @Test fun revisionWithoutAUsableImageDoesNotUnlockAnotherAttempt() {
        val run = GoalContinuation(ChatGoal("Draw a red bicycle", ChatGoalStatus.RUNNING))
        val initialRevision = run.imageAttemptRevision(0)
        val failure = UIMessage.assistant("The provider returned a quota error.\n[[ONVYRA_GOAL:REVISE_IMAGE]]")

        assertEquals(ChatGoalStatus.PAUSED, run.finishRound(failure).status)
        assertFalse(run.awaitingImageReview)
        assertEquals(initialRevision, run.imageAttemptRevision(0))
    }

    @Test fun completionClaimInImageResponseStillNeedsSeparateReview() {
        val run = GoalContinuation(ChatGoal("Draw a red bicycle", ChatGoalStatus.RUNNING))
        val reply = UIMessage.assistant("Done.\n[[ONVYRA_GOAL:COMPLETE]]")
        val imageAndClaim = reply.copy(parts = reply.parts + UIMessagePart.Image("file:///first.png"))
        assertEquals(ChatGoalStatus.RUNNING, run.finishRound(imageAndClaim).status)
        assertNotNull(run.imageReviewPrompt)
        assertEquals(ChatGoalStatus.PAUSED, run.finishRound(imageAndClaim).status)

        val confirmed = UIMessage.assistant("I checked the image and its bicycle frame is red.\n[[ONVYRA_GOAL:COMPLETE]]")
        assertEquals(ChatGoalStatus.COMPLETED, run.finishRound(confirmed).status)
    }

    @Test fun pendingRevisionCannotCompleteWithoutANewReviewedImageEvenAfterResume() {
        val goal = ChatGoal("Draw a red bicycle", ChatGoalStatus.RUNNING)
        val run = GoalContinuation(goal)
        val reply = UIMessage.assistant("").copy(parts = listOf(UIMessagePart.Image("file:///first.png")))

        assertEquals(ChatGoalStatus.RUNNING, run.finishRound(reply).status)
        val round = run.finishRound(UIMessage.assistant(
            "The returned bicycle is blue. Change the frame to red.\n[[ONVYRA_GOAL:REVISE_IMAGE]]",
        ))
        assertEquals(ChatGoalStatus.RUNNING, round.status)
        assertTrue(requireNotNull(round.imageCheckpoint).needsRevision)

        val resumed = GoalContinuation(goal.copy(imageCheckpoint = round.imageCheckpoint))
        val claim = UIMessage.assistant("The bicycle is now red.\n[[ONVYRA_GOAL:COMPLETE]]")
        val claimed = resumed.finishRound(claim)
        assertEquals(ChatGoalStatus.RUNNING, claimed.status)
        assertEquals(ChatGoalStatus.PAUSED, resumed.finishRound(claim).status)

        val retry = GoalContinuation(goal.copy(imageCheckpoint = round.imageCheckpoint))
        val revised = UIMessage.assistant(claim.toText()).let {
            it.copy(parts = it.parts + UIMessagePart.Image("file:///second.png"))
        }
        assertEquals(ChatGoalStatus.RUNNING, retry.finishRound(revised).status)
        assertEquals(revised.id, retry.imageReviewMessageId)
        assertEquals(ChatGoalStatus.COMPLETED, retry.finishRound(claim).status)
    }

    @Test fun verifiedNewProgressCanContinuePastTheFormerImageRevisionLimit() {
        val run = GoalContinuation(ChatGoal("Draw a red bicycle", ChatGoalStatus.RUNNING))
        repeat(5) { index ->
            val image = UIMessage.assistant("").copy(parts = listOf(UIMessagePart.Image("file:///image-$index.png")))
            assertEquals(ChatGoalStatus.RUNNING, run.finishRound(image).status)
            val review = UIMessage.assistant("Correct feature $index in the image.\n[[ONVYRA_GOAL:REVISE_IMAGE]]")
            assertEquals(ChatGoalStatus.RUNNING, run.finishRound(review).status)
        }
    }

    @Test fun identicalImageContentCannotSatisfyARevision() {
        val run = GoalContinuation(ChatGoal("Draw a red bicycle", ChatGoalStatus.RUNNING))
        val first = UIMessage.assistant("").copy(parts = listOf(UIMessagePart.Image("data:image/png;base64,YWJj")))
        assertEquals(ChatGoalStatus.RUNNING, run.finishRound(first).status)
        run.finishRound(UIMessage.assistant("Correct the frame color.\n[[ONVYRA_GOAL:REVISE_IMAGE]]"))

        val repeated = UIMessage.assistant("").copy(parts = listOf(UIMessagePart.Image("data:image/webp;base64,YWJj")))
        val round = run.finishRound(repeated)
        assertEquals(ChatGoalStatus.PAUSED, round.status)
        assertTrue(requireNotNull(round.imageCheckpoint).needsRevision)
    }

    @Test fun oldConversationConfigStillDecodesWithRetiredRoundBudget() {
        val stored = """{"chatTask":{"originId":"00000000-0000-0000-0000-000000000001","goal":{"title":"Keep working","status":"PAUSED","remainingRounds":7}}}"""
        val goal = JsonInstant.decodeFromString<ConversationConfig>(stored).chatTask?.goal
        assertEquals(ChatGoal("Keep working", ChatGoalStatus.PAUSED), goal)
    }
}
