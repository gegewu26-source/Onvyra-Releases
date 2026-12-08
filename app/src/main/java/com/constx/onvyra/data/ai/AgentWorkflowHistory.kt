package com.constx.onvyra.data.ai

import com.constx.onvyra.data.ai.tools.AgentDelegationProgress
import com.constx.onvyra.data.model.ChatAgentRunStatus
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import kotlin.uuid.Uuid

private const val AGENT_DISPATCH_TEXT = "onvyra_agent_dispatch"
private const val WORKFLOW_REQUEST = "onvyra_agent_request_id"
private const val WORKFLOW_HISTORY = "onvyra_agent_history"

@Serializable
internal data class AgentWorkflowHistory(
    val requestId: Uuid,
    val status: ChatAgentRunStatus,
    val rows: List<AgentDelegationProgress>,
)

internal fun UIMessagePart.isAgentDispatchText(): Boolean =
    this is UIMessagePart.Text && metadata?.get(AGENT_DISPATCH_TEXT) == JsonPrimitive(true)

private fun UIMessage.agentDispatchPart(): UIMessagePart.Text? =
    if (role == MessageRole.ASSISTANT) parts.firstOrNull { it.isAgentDispatchText() } as? UIMessagePart.Text else null

internal fun UIMessage.hasAgentDispatchAnnouncement(): Boolean = agentDispatchPart() != null

internal fun UIMessage.agentWorkflowRequestId(): Uuid? {
    val id = (agentDispatchPart()?.metadata?.get(WORKFLOW_REQUEST) as? JsonPrimitive)?.contentOrNull
    return id?.let { runCatching { Uuid.parse(it) }.getOrNull() }
}

internal fun UIMessage.agentWorkflowHistory(): AgentWorkflowHistory? {
    val archived = agentDispatchPart()?.metadata?.get(WORKFLOW_HISTORY) ?: return null
    return runCatching { Json.decodeFromJsonElement<AgentWorkflowHistory>(archived) }.getOrNull()
}

internal fun agentDispatchAnnouncement(announcement: String, requestId: Uuid): UIMessagePart.Text =
    UIMessagePart.Text(announcement, JsonObject(mapOf(
        AGENT_DISPATCH_TEXT to JsonPrimitive(true),
        WORKFLOW_REQUEST to JsonPrimitive(requestId.toString()),
    )))

internal fun UIMessage.withAgentWorkflowHistory(history: AgentWorkflowHistory): UIMessage {
    val dispatch = agentDispatchPart()?.takeIf { agentWorkflowRequestId() == history.requestId } ?: return this
    val archived = Json.encodeToJsonElement(history)
    if (dispatch.metadata?.get(WORKFLOW_HISTORY) == archived) return this
    val updated = dispatch.copy(metadata = JsonObject(dispatch.metadata.orEmpty() + (WORKFLOW_HISTORY to archived)))
    return copy(parts = parts.map { if (it === dispatch) updated else it })
}
