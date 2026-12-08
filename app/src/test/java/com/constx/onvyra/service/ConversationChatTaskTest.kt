package com.constx.onvyra.service

import com.constx.onvyra.data.ai.tools.AgentDelegationProgress
import com.constx.onvyra.data.ai.tools.AgentDelegationStatus
import com.constx.onvyra.data.model.ChatAgentRun
import com.constx.onvyra.data.model.ChatAgentRunStatus
import com.constx.onvyra.data.model.ChatCommand
import com.constx.onvyra.data.model.ChatGoalStatus
import com.constx.onvyra.data.model.Conversation
import com.constx.onvyra.data.model.ConversationConfig
import kotlinx.serialization.json.Json
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ConversationChatTaskTest {
    private val request = QueuedMessage(
        parts = listOf(UIMessagePart.Text("Verify the deliverables")),
        commands = setOf(ChatCommand.GOAL, ChatCommand.AGENT),
    )
    private val goalTask = requireNotNull(taskForQueuedMessage(null, request))
    private val conversation = Conversation.ofId(Uuid.random()).copy(config = ConversationConfig())
        .updateCurrentMessages(listOf(UIMessage(id = request.id, role = MessageRole.USER, parts = request.parts)))
        .withChatTask(goalTask)

    @Test fun interruptedGoalRestoresSavedProgressButDoesNotStartItself() {
        val goal = requireNotNull(goalTask.goal).copy(detail = "Checked source and signatures.")
        val restored = conversation.withChatTask(goalTask.copy(goal = goal)).recoverChatTask()

        assertEquals(ChatGoalStatus.PAUSED, restored.chatTask?.goal?.status)
        assertTrue(restored.chatTask?.goal?.detail.orEmpty().contains("Checked source and signatures."))
    }

    @Test fun pendingToolRemainsWaitingForARealDecision() {
        val tool = UIMessagePart.Tool(
            toolCallId = "approval", toolName = "example_tool", input = "{}",
            approvalState = ToolApprovalState.Pending,
        )
        val awaiting = conversation.updateCurrentMessages(conversation.currentMessages + UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(tool),
        )).generationCheckpointSnapshot().recoverChatTask()

        assertEquals(ChatGoalStatus.WAITING, awaiting.chatTask?.goal?.status)
    }

    @Test fun deletingTheOriginalBranchDropsItsTask() {
        val otherBranch = conversation.copy(messageNodes = emptyList()).withChatTask(goalTask)
        assertNull(otherBranch.chatTask)
    }

    @Test fun planningRevisionsInvalidateThePreviousProposal() {
        val first = taskForQueuedMessage(null, request.copy(commands = setOf(ChatCommand.PLAN)))
        val revised = taskForQueuedMessage(first, QueuedMessage(parts = listOf(UIMessagePart.Text("Revise step two"))))

        assertEquals(request.id, revised?.originId)
        assertEquals(true, revised?.plan?.generating)
        assertNull(revised?.plan?.messageId)
    }

    @Test fun completedSubagentEvidenceRemainsStoredAfterANormalFollowUp() {
        val standalone = requireNotNull(
            taskForQueuedMessage(null, request.copy(commands = setOf(ChatCommand.AGENT))),
        )
        val run = ChatAgentRun(request.id, ChatAgentRunStatus.COMPLETED, handoff = "Evidence")
        val followUp = UIMessage.user("Thanks")
        val nextTask = taskForQueuedMessage(
            standalone.copy(agentRun = run),
            QueuedMessage(id = followUp.id, parts = followUp.parts),
        )
        val continued = conversation.updateCurrentMessages(conversation.currentMessages + followUp)
            .withAgentRun(nextTask, null)

        assertEquals(run, continued.chatTask?.agentRun)
        assertNull(continued.agentOrigin(continued.chatTask))
    }

    @Test fun explicitSubagentFollowUpToAGoalUsesTheNewRequest() {
        val previousRun = ChatAgentRun(request.id, ChatAgentRunStatus.COMPLETED)
        val followUp = UIMessage.user("Verify one more thing")
        val nextTask = taskForQueuedMessage(
            goalTask.copy(agentRun = previousRun),
            QueuedMessage(id = followUp.id, parts = followUp.parts, commands = setOf(ChatCommand.AGENT)),
        )
        val continued = conversation.updateCurrentMessages(conversation.currentMessages + followUp)
            .withChatTask(nextTask)

        assertEquals(followUp.id, continued.agentOrigin(continued.chatTask))
    }

    @Test fun interruptedAgentRunRetainsCompletedWorkAndStopsActiveWorkers() {
        val rows = listOf(
            AgentDelegationProgress("Sources", AgentDelegationStatus.COMPLETED, detail = "Found two sources"),
            AgentDelegationProgress("Cross-check", AgentDelegationStatus.RUNNING, currentStep = "Reading"),
        )
        val run = ChatAgentRun(request.id, ChatAgentRunStatus.RUNNING, progress = Json.encodeToString(rows))
        val restored = conversation.withAgentRun(goalTask, run).recoverChatTask()
        val settled = requireNotNull(restored.chatTask?.agentRun)

        assertEquals(ChatAgentRunStatus.CANCELLED, settled.status)
        assertEquals(rows.first(), settled.agentRows().first())
        assertEquals(AgentDelegationStatus.CANCELLED, settled.agentRows().last().status)
        assertNull(settled.agentRows().last().currentStep)
    }

    @Test fun agentProgressCannotAttachToAnUnrelatedConversationBranch() {
        val otherRun = ChatAgentRun(Uuid.random(), ChatAgentRunStatus.COMPLETED)
        assertNull(conversation.withAgentRun(goalTask, otherRun).chatTask?.agentRun)
    }
}
