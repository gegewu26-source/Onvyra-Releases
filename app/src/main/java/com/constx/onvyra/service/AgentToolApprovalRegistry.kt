package com.constx.onvyra.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessagePart

internal data class AgentToolDecision(
    val state: ToolApprovalState,
    val attachments: List<UIMessagePart> = emptyList(),
)

/** Distinct worker call IDs may wait concurrently without replacing the parent generation. */
internal class AgentToolApprovalRegistry {
    private data class Waiter(val question: Boolean, val result: CompletableDeferred<AgentToolDecision>)
    private val pending = mutableMapOf<String, Waiter>()
    private val questionOrder = Mutex()

    suspend fun await(callId: String, question: Boolean, publish: suspend () -> Unit): AgentToolDecision =
        if (question) questionOrder.withLock { awaitVisible(callId, true, publish) }
        else awaitVisible(callId, false, publish)

    private suspend fun awaitVisible(callId: String, question: Boolean, publish: suspend () -> Unit): AgentToolDecision {
        val waiter = synchronized(this) {
            check(callId !in pending) { "Duplicate agent tool call" }
            Waiter(question, CompletableDeferred()).also { pending[callId] = it }
        }
        try {
            publish()
            return waiter.result.await()
        } finally {
            synchronized(this) { if (pending[callId] === waiter) pending.remove(callId) }
            waiter.result.cancel()
        }
    }

    @Synchronized
    fun submit(callId: String, decision: AgentToolDecision): Boolean {
        val waiter = pending[callId] ?: return false
        if (waiter.question != (decision.state is ToolApprovalState.Answered) &&
            decision.state !is ToolApprovalState.Denied) return false
        return waiter.result.complete(decision)
    }

    @Synchronized
    fun allowAutomaticCalls() {
        pending.values.filterNot { it.question }.forEach {
            it.result.complete(AgentToolDecision(ToolApprovalState.Auto))
        }
    }
}
