package com.constx.onvyra.service

import com.constx.onvyra.data.ai.withoutAgentDispatch
import com.constx.onvyra.data.ai.tools.AgentDelegationProgress
import com.constx.onvyra.data.ai.tools.AgentDelegationStatus
import com.constx.onvyra.data.model.ChatAgentRun
import com.constx.onvyra.data.model.ChatAgentRunStatus
import com.constx.onvyra.data.model.ChatCommand
import com.constx.onvyra.data.model.ChatGoal
import com.constx.onvyra.data.model.ChatGoalStatus
import com.constx.onvyra.data.model.ChatPlan
import com.constx.onvyra.data.model.Conversation
import com.constx.onvyra.data.model.ConversationTask
import com.constx.onvyra.data.model.isAwaitingTaskAnswer
import com.constx.onvyra.data.model.isTaskAnswerSubmitted
import kotlinx.serialization.json.Json
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import kotlin.uuid.Uuid

internal val Conversation.chatTask get() = config?.chatTask

internal fun Conversation.hasCurrentPlan(plan: ChatPlan): Boolean =
    currentMessages.lastOrNull()?.let { it.id == plan.messageId && it.withoutAgentDispatch().toText().trim() == plan.text } == true

internal fun Conversation.withChatTask(task: ConversationTask?): Conversation {
    val config = config ?: return this
    val active = task?.takeIf { candidate ->
        messageNodes.any { it.messages.getOrNull(it.selectIndex)?.id == candidate.originId }
    }?.let { candidate ->
        val run = candidate.agentRun
        if (run == null || currentMessages.any { it.id == run.requestId }) candidate
        else candidate.copy(agentRun = null)
    }
    return if (config.chatTask == active) this else copy(config = config.copy(chatTask = active))
}

internal fun Conversation.recoverChatTask(): Conversation {
    val task = chatTask ?: return this
    val goal = task.goal?.let {
        if (it.status != ChatGoalStatus.RUNNING && it.status != ChatGoalStatus.WAITING) it
        else if (hasPendingGoalInput()) it.copy(status = ChatGoalStatus.WAITING)
        else it.copy(status = ChatGoalStatus.PAUSED, detail = withGoalDetail("上次运行已中断。可从已保存的进度继续。", it.detail))
    }
    return withChatTask(task.copy(
        goal = goal,
        plan = task.plan?.copy(generating = false),
        agentRun = task.agentRun?.interrupt(),
    ))
}

internal fun ChatAgentRun.agentRows(): List<AgentDelegationProgress> =
    if (progress.isBlank()) emptyList() else runCatching {
        Json.decodeFromString<List<AgentDelegationProgress>>(progress)
    }.getOrDefault(emptyList())

internal fun ChatAgentRun.interrupt(): ChatAgentRun =
    if (status == ChatAgentRunStatus.PREPARING || status == ChatAgentRunStatus.RUNNING) {
        copy(status = ChatAgentRunStatus.CANCELLED, progress = Json.encodeToString(agentRows().map { row ->
            if (row.status == AgentDelegationStatus.QUEUED || row.status == AgentDelegationStatus.RUNNING) {
                row.copy(status = AgentDelegationStatus.CANCELLED, currentStep = null)
            } else row
        }))
    } else this

internal fun Conversation.withAgentRun(task: ConversationTask?, liveRun: ChatAgentRun?): Conversation {
    val run = liveRun?.takeIf { candidate -> currentMessages.any { it.id == candidate.requestId } }
    val updated = when {
        run == null -> task
        task == null -> ConversationTask(originId = run.requestId, agentRun = run)
        else -> task.copy(agentRun = run)
    }
    return withChatTask(updated)
}

internal fun Conversation.hasPendingGoalInput(): Boolean = currentMessages.any { message ->
    message.getTools().any { !it.isTaskAnswerSubmitted && (it.isPending || it.isAwaitingTaskAnswer) }
}

internal fun withGoalDetail(note: String, detail: String): String =
    if (detail.isBlank()) note else "$note\n${detail.takeLast(1500)}"

internal fun Conversation.agentOrigin(task: ConversationTask?): Uuid? {
    task ?: return null
    val userId = currentMessages.lastOrNull { it.role == MessageRole.USER }?.id
    val activeGoal = task.goal?.status == ChatGoalStatus.RUNNING || task.goal?.status == ChatGoalStatus.WAITING
    return when {
        task.agentTurnId != null && task.agentTurnId == userId -> task.agentTurnId
        task.agentRun != null && task.agentRun.requestId == userId -> task.agentRun.requestId
        task.useAgents && (task.plan != null || activeGoal || userId == task.originId) ->
            task.agentRun?.requestId ?: task.originId
        else -> null
    }
}

internal fun taskAfterUserEdit(task: ConversationTask?, originalId: Uuid, edited: UIMessage): ConversationTask? {
    if (task == null || edited.role != MessageRole.USER || edited.id == originalId) return task
    val useAgents = edited.subagentRequested == true
    if (task.originId == originalId) {
        if (task.plan == null && task.goal == null) {
            return ConversationTask(originId = edited.id, useAgents = true).takeIf { useAgents }
        }
        return task.copy(
            originId = edited.id,
            useAgents = useAgents,
            agentTurnId = null,
            agentRun = null,
            plan = task.plan?.let { ChatPlan(generating = false) },
            goal = task.goal?.let {
                ChatGoal(
                    title = edited.toText().trim().ifBlank { "完成这条消息所附资料中的任务" },
                    status = ChatGoalStatus.PAUSED,
                )
            },
        )
    }
    if (task.agentTurnId != originalId && task.agentRun?.requestId != originalId) return task
    return task.copy(
        agentTurnId = edited.id.takeIf { useAgents },
        agentRun = task.agentRun?.takeUnless { it.requestId == originalId },
    )
}

internal fun taskForQueuedMessage(
    previous: ConversationTask?,
    queued: QueuedMessage,
    useAgents: Boolean = queued.requestsSubagents(),
): ConversationTask? {
    if (!queued.answer) return previous
    return when {
        ChatCommand.GOAL in queued.commands -> ConversationTask(
            queued.id,
            goal = ChatGoal(
                title = queued.parts.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }.trim()
                    .ifBlank { "完成这条消息所附资料中的任务" },
                status = ChatGoalStatus.RUNNING,
            ),
            useAgents = useAgents,
        )
        ChatCommand.PLAN in queued.commands -> ConversationTask(queued.id, plan = ChatPlan(), useAgents = useAgents)
        previous?.plan != null -> previous.copy(
            plan = ChatPlan(),
            agentTurnId = queued.id.takeIf { useAgents },
        )
        previous?.goal != null -> previous.copy(
            // Keep the goal's delegation setting for a later explicit resume.
            agentTurnId = queued.id.takeIf { useAgents },
        )
        useAgents -> ConversationTask(queued.id, useAgents = true)
        previous?.agentRun != null -> ConversationTask(previous.agentRun.requestId, agentRun = previous.agentRun)
        else -> null
    }
}
