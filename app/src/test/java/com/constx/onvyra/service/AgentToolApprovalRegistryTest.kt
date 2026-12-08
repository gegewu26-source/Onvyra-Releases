package com.constx.onvyra.service

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.rerere.ai.ui.ToolApprovalState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AgentToolApprovalRegistryTest {
    @Test fun independentWorkerApprovalsCanBeAnsweredInAnyOrder() = runTest {
        val registry = AgentToolApprovalRegistry()
        val published = mutableListOf<String>()
        val first = async { registry.await("one", question = false) { published += "one" } }
        val second = async { registry.await("two", question = false) { published += "two" } }
        runCurrent()
        assertEquals(listOf("one", "two"), published)
        assertTrue(registry.submit("two", AgentToolDecision(ToolApprovalState.Approved)))
        assertFalse(registry.submit("two", AgentToolDecision(ToolApprovalState.Approved)))
        assertEquals(ToolApprovalState.Approved, second.await().state)
        assertFalse(first.isCompleted)
        registry.allowAutomaticCalls()
        assertEquals(ToolApprovalState.Auto, first.await().state)
    }

    @Test fun realQuestionsUseOneComposerAndAreNeverAutomaticallyApproved() = runTest {
        val registry = AgentToolApprovalRegistry()
        val published = mutableListOf<String>()
        val first = async { registry.await("one", question = true) { published += "one" } }
        val second = async { registry.await("two", question = true) { published += "two" } }
        runCurrent()
        assertEquals(listOf("one"), published)
        registry.allowAutomaticCalls()
        assertFalse(registry.submit("one", AgentToolDecision(ToolApprovalState.Approved)))
        assertFalse(registry.submit("two", AgentToolDecision(ToolApprovalState.Answered("later"))))
        assertTrue(registry.submit("one", AgentToolDecision(ToolApprovalState.Answered("first answer"))))
        assertEquals(ToolApprovalState.Answered("first answer"), first.await().state)
        runCurrent()
        assertEquals(listOf("one", "two"), published)
        assertTrue(registry.submit("two", AgentToolDecision(ToolApprovalState.Answered("second answer"))))
        assertEquals(ToolApprovalState.Answered("second answer"), second.await().state)
    }

    @Test fun stoppingTheWorkerClosesItsExactPendingCall() = runTest {
        val registry = AgentToolApprovalRegistry()
        val pending = async { registry.await("stale", question = false) {} }
        runCurrent()
        pending.cancelAndJoin()
        assertFalse(registry.submit("stale", AgentToolDecision(ToolApprovalState.Approved)))
    }
}
