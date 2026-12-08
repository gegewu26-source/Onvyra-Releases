package com.constx.onvyra.data.model

import com.constx.onvyra.data.ai.tools.AgentDelegationProgress
import kotlinx.serialization.Serializable
import me.rerere.ai.ui.UIMessagePart
import kotlin.uuid.Uuid

enum class ChatCommand { GOAL, AGENT, PLAN }

@Serializable
enum class ChatGoalStatus { RUNNING, WAITING, PAUSED, COMPLETED }

@Serializable
data class ChatGoal(
    val title: String,
    val status: ChatGoalStatus,
    val detail: String = "",
    val imageCheckpoint: ChatGoalImageCheckpoint? = null,
)

@Serializable
data class ChatGoalImageCheckpoint(
    val messageId: Uuid,
    val fingerprint: String,
    val needsRevision: Boolean = false,
)

@Serializable
data class ChatPlan(
    val text: String = "",
    val generating: Boolean = true,
    val messageId: Uuid? = null,
)

@Serializable
data class ConversationTask(
    val originId: Uuid,
    val goal: ChatGoal? = null,
    val plan: ChatPlan? = null,
    val useAgents: Boolean = false,
    val agentTurnId: Uuid? = null,
    val agentRun: ChatAgentRun? = null,
)

@Serializable
enum class ChatAgentRunStatus { PREPARING, RUNNING, COMPLETED, FAILED, CANCELLED }

@Serializable
data class ChatAgentRun(
    val requestId: Uuid,
    val status: ChatAgentRunStatus = ChatAgentRunStatus.PREPARING,
    val progress: String = "",
    val handoff: String = "",
)

internal data class ChatCommandState(
    val selected: Set<ChatCommand> = emptySet(),
    val goal: ChatGoal? = null,
    val plan: ChatPlan? = null,
    val agents: List<AgentDelegationProgress> = emptyList(),
    val agentAvailable: Boolean = false,
    val agentSessionActive: Boolean = false,
    val agentRunStatus: ChatAgentRunStatus? = null,
    val agentRunKey: Uuid? = null,
    val agentTools: List<UIMessagePart.Tool> = emptyList(),
)
