package com.constx.onvyra.service

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDateTime
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import com.constx.onvyra.data.model.ChatAgentRun
import com.constx.onvyra.data.model.ChatAgentRunStatus
import com.constx.onvyra.data.model.Conversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ConversationSessionTest {
    @Test
    fun `a text frame reuses history and keeps the selected branch and its live translation`() = runBlocking {
        val first = UIMessage.user("older")
        val checkpoint = UIMessage.user("summary").copy(isContextCheckpoint = true)
        val alt = partialReply()
        val live = UIMessage.assistant("partial").copy(translation = "translated", isTranslating = true)
        val id = Uuid.random()
        val original = Conversation.ofId(id).updateCurrentMessages(listOf(first, checkpoint, alt))
            .updateCurrentMessages(listOf(first, checkpoint, live)).copy(isPinned = true)
        val session = ConversationSession(id, original, this, {})
        val reply = live.copy(parts = listOf(UIMessagePart.Text("longer reply")), translation = null, isTranslating = false)
        assertTrue(session.tryUpdateStreamingText(listOf(first, checkpoint, reply)))
        val updated = session.state.value
        assertSame(original.messageNodes[0], updated.messageNodes[0])
        assertSame(original.messageNodes[1], updated.messageNodes[1])
        assertTrue(updated.isPinned)
        assertSame(alt, updated.messageNodes.last().messages.first())
        assertEquals(1, updated.messageNodes.last().selectIndex)
        assertEquals("translated", updated.currentMessages.last().translation)
        assertTrue(updated.currentMessages.last().isTranslating)
        assertEquals("longer reply", updated.currentMessages.last().toText())
    }

    @Test
    fun `same id edits attachments and questions fall back to full reconciliation`() = runBlocking {
        val user = UIMessage.user("before")
        val reply = UIMessage.assistant("partial")
        val id = Uuid.random()
        val original = Conversation.ofId(id).updateCurrentMessages(listOf(user, reply))
        val session = ConversationSession(id, original, this, {})
        assertFalse(session.tryUpdateStreamingText(listOf(user.copy(parts = listOf(UIMessagePart.Text("edited"))), reply)))
        assertFalse(session.tryUpdateStreamingText(listOf(user, reply.copy(parts = listOf(
            UIMessagePart.Tool(toolCallId = "q", toolName = "ask_user", input = "{}"),
        )))))
        val attachment = reply.copy(parts = listOf(UIMessagePart.Image("file:///old.png")))
        val withAttachment = original.updateCurrentMessages(listOf(user, attachment))
        session.updateConversation(withAttachment)
        assertFalse(session.tryUpdateStreamingText(listOf(user, reply)))
        assertSame(withAttachment, session.state.value)
    }

    @Test
    fun `snapshot merge preserves trailing nodes and updates an unselected matching candidate in place`() {
        val user = UIMessage.user("question")
        val first = partialReply()
        val other = partialReply()
        val tail = UIMessage.user("next")
        val built = Conversation.ofId(Uuid.random()).updateCurrentMessages(listOf(user, first, tail))
            .updateCurrentMessages(listOf(user, other))
        val changed = first.copy(parts = listOf(UIMessagePart.Text("updated alternative")))
        val result = built.updateCurrentMessages(listOf(user, changed))
        assertSame(built.messageNodes[0], result.messageNodes[0])
        assertSame(built.messageNodes[2], result.messageNodes[2])
        assertSame(other, result.messageNodes[1].currentMessage)
        assertSame(changed, result.messageNodes[1].messages.first())
        assertSame(result, result.updateCurrentMessages(listOf(user, changed)))
    }

    @Test
    fun `metadata edits survive reopening and final generation save`() = runBlocking {
        val id = Uuid.random()
        val oldAssistant = Uuid.random()
        val targetAssistant = Uuid.random()
        var persisted = Conversation.ofId(id, assistantId = oldAssistant).copy(folderId = Uuid.random())
        val session = ConversationSession(id, Conversation.ofId(id), this, {})
        session.initialize { persisted }
        val streaming = session.state.value.updateCurrentMessages(listOf(partialReply()))
        session.updateConversation(streaming)

        session.updateMetadata(
            update = { it.copy(isPinned = !it.isPinned) },
            persist = { persisted = persisted.copy(isPinned = it.isPinned) },
        )
        session.updateMetadata(
            update = { it.copy(assistantId = targetAssistant, folderId = null) },
            persist = { persisted = persisted.copy(assistantId = it.assistantId, folderId = null) },
        )

        session.initialize { error("Returning to an active conversation must not reload its messages") }
        assertTrue(session.state.value.isPinned)
        assertEquals(targetAssistant, session.state.value.assistantId)
        assertNull(session.state.value.folderId)
        assertEquals(streaming.messageNodes, session.state.value.messageNodes)
        assertTrue(persisted.messageNodes.isEmpty())

        session.finishGeneration { persisted = it }
        assertTrue(persisted.isPinned)
        assertEquals(targetAssistant, persisted.assistantId)
        assertNull(persisted.folderId)
        assertEquals(streaming.currentMessages.single().id, persisted.currentMessages.single().id)
    }

    @Test
    fun `metadata edit loads history when the conversation has no initialized session`() = runBlocking {
        val id = Uuid.random()
        var persisted = Conversation.ofId(id, assistantId = Uuid.random())
            .updateCurrentMessages(listOf(UIMessage.user("existing history")))
        val session = ConversationSession(id, Conversation.ofId(id), this, {})
        session.initialize { persisted }
        session.updateMetadata(
            update = { it.copy(isPinned = !it.isPinned) },
            persist = { persisted = persisted.copy(isPinned = it.isPinned) },
        )
        session.initialize { error("Must keep the initialized session") }
        assertEquals(persisted, session.state.value)
        assertEquals("existing history", session.state.value.currentMessages.single().toText())
    }

    @Test
    fun `concurrent pin toggles persist in order without replacing streamed messages`() = runBlocking {
        val id = Uuid.random()
        var persisted = Conversation.ofId(id)
        val session = ConversationSession(id, persisted, this, {})
        session.initialize { persisted }
        val allowFirstSave = CompletableDeferred<Unit>()
        val writtenPins = mutableListOf<Boolean>()
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            session.updateMetadata(
                update = { it.copy(isPinned = !it.isPinned) },
                persist = {
                    allowFirstSave.await()
                    persisted = persisted.copy(isPinned = it.isPinned)
                    writtenPins.add(it.isPinned)
                },
            )
        }
        val second = launch(start = CoroutineStart.UNDISPATCHED) {
            session.updateMetadata(
                update = { it.copy(isPinned = !it.isPinned) },
                persist = {
                    persisted = persisted.copy(isPinned = it.isPinned)
                    writtenPins.add(it.isPinned)
                },
            )
        }
        assertTrue(session.state.value.isPinned)
        assertFalse(second.isCompleted)
        val streaming = session.state.value.updateCurrentMessages(listOf(partialReply()))
        session.updateConversation(streaming)
        allowFirstSave.complete(Unit)
        first.join()
        second.join()
        assertEquals(listOf(true, false), writtenPins)
        assertFalse(persisted.isPinned)
        assertFalse(session.state.value.isPinned)
        assertEquals(streaming.messageNodes, session.state.value.messageNodes)
    }

    @Test
    fun `returning to a generating conversation retains reasoning and partial reply`() = runBlocking {
        val id = Uuid.random()
        val persisted = Conversation.ofId(id)
        val session = ConversationSession(id, persisted, this, {})
        session.initialize { persisted }
        val streaming = persisted.updateCurrentMessages(listOf(partialReply()))
        session.updateConversation(streaming)

        val otherId = Uuid.random()
        val other = ConversationSession(otherId, Conversation.ofId(otherId), this, {})
        other.initialize { Conversation.ofId(otherId, assistantId = Uuid.random()) }

        // Android 重新创建 ViewModel、Web 重连及再次发送都会调用初始化。
        repeat(3) { session.initialize { error("Must not reload an active session") } }
        assertEquals(streaming, session.state.value)
        assertTrue(other.state.value.currentMessages.isEmpty())
    }

    @Test
    fun `concurrent initialization loads once without blocking another conversation`() = runBlocking {
        val id = Uuid.random()
        val initial = Conversation.ofId(id)
        val session = ConversationSession(id, initial, this, {})
        val loaded = CompletableDeferred<Conversation>()
        var loads = 0
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            session.initialize { loads++; loaded.await() }
        }
        val second = launch(start = CoroutineStart.UNDISPATCHED) {
            session.initialize { loads++; initial }
        }
        val otherId = Uuid.random()
        val other = ConversationSession(otherId, Conversation.ofId(otherId), this, {})
        other.initialize { Conversation.ofId(otherId) }
        assertFalse(first.isCompleted)
        assertFalse(second.isCompleted)

        val persisted = initial.updateCurrentMessages(listOf(UIMessage.user("history")))
        loaded.complete(persisted)
        first.join()
        second.join()
        assertEquals(1, loads)
        assertEquals(persisted, session.state.value)
    }

    @Test
    fun `late database load cannot overwrite a newer conversation update`() = runBlocking {
        val id = Uuid.random()
        val initial = Conversation.ofId(id)
        val session = ConversationSession(id, initial, this, {})
        val loaded = CompletableDeferred<Conversation>()
        val loading = launch(start = CoroutineStart.UNDISPATCHED) {
            session.initialize { loaded.await() }
        }
        val updated = initial.updateCurrentMessages(listOf(partialReply()))
        session.updateConversation(updated)
        loaded.complete(initial)
        loading.join()
        assertEquals(updated, session.state.value)
    }

    @Test
    fun `cancelled initial load can be retried`() = runBlocking {
        val id = Uuid.random()
        val initial = Conversation.ofId(id)
        val session = ConversationSession(id, initial, this, {})
        val loading = launch(start = CoroutineStart.UNDISPATCHED) {
            session.initialize { awaitCancellation() }
        }
        loading.cancel()
        loading.join()
        val persisted = initial.updateCurrentMessages(listOf(UIMessage.user("history")))
        session.initialize { persisted }
        assertEquals(persisted, session.state.value)
    }

    @Test
    fun `failed stream persists partial content for a recreated session`() = runBlocking {
        val id = Uuid.random()
        var persisted = Conversation.ofId(id)
        val session = ConversationSession(id, persisted, this, {})
        session.initialize { persisted }
        val failure = IllegalStateException("connection lost")
        val result = runCatching {
            flow {
                emit(partialReply())
                throw failure
            }.onCompletion {
                session.finishGeneration { persisted = it }
            }.collect { message ->
                session.updateConversation(session.state.value.updateCurrentMessages(listOf(message)))
            }
        }
        assertSame(failure, result.exceptionOrNull())
        val reopened = ConversationSession(id, Conversation.ofId(id), this, {})
        reopened.initialize { persisted }
        val parts = reopened.state.value.currentMessages.single().parts
        assertEquals("thinking so far", (parts[0] as UIMessagePart.Reasoning).reasoning)
        assertNotNull((parts[0] as UIMessagePart.Reasoning).finishedAt)
        assertEquals(UIMessagePart.Text("partial reply"), parts[1])
        val tool = parts[2] as UIMessagePart.Tool
        assertEquals("edit_file", tool.toolName)
        assertEquals(listOf(UIMessagePart.Text("file updated")), tool.output)
    }

    @Test
    fun `cancelled generation waits for partial content to be persisted`() = runBlocking {
        val id = Uuid.random()
        var persisted = Conversation.ofId(id)
        val session = ConversationSession(id, persisted, this, {})
        session.initialize { persisted }
        val saving = CompletableDeferred<Unit>()
        val allowSave = CompletableDeferred<Unit>()
        val generation = launch(start = CoroutineStart.UNDISPATCHED) {
            flow {
                emit(partialReply())
                awaitCancellation()
            }.onCompletion {
                session.finishGeneration {
                    saving.complete(Unit)
                    allowSave.await()
                    persisted = it
                }
            }.collect { message ->
                session.updateConversation(session.state.value.updateCurrentMessages(listOf(message)))
            }
        }
        session.setJob(generation)
        generation.cancel()
        saving.await()
        assertFalse(generation.isCompleted)
        assertTrue(session.isInUse)
        allowSave.complete(Unit)
        generation.join()
        assertNull(session.getJob())
        assertEquals(session.state.value, persisted)
        assertEquals("partial reply", (persisted.currentMessages.single().parts[1] as UIMessagePart.Text).text)
        session.cleanup()
    }

    @Test
    fun `generation completion freezes only the generated message time`() = runBlocking {
        val old = UIMessage.assistant("older unfinished imported reply")
        val reply = partialReply()
        val initial = Conversation.ofId(Uuid.random())
            .updateCurrentMessages(listOf(old, UIMessage.user("question"), reply))
        val session = ConversationSession(initial.id, initial, this, {})
        var saved = initial

        session.finishGeneration(messageId = reply.id) { saved = it }

        assertNull(saved.currentMessages.first().finishedAt)
        assertNotNull(saved.currentMessages.last().finishedAt)
    }

    @Test
    fun `cancelled resumed tool work freezes time even before another message is emitted`() = runBlocking {
        val priorFinish = LocalDateTime(2000, 1, 1, 0, 0)
        val reply = partialReply().copy(finishedAt = priorFinish)
        val initial = Conversation.ofId(Uuid.random()).updateCurrentMessages(listOf(reply))
        val session = ConversationSession(initial.id, initial, this, {})
        var saved = initial
        val generation = launch(start = CoroutineStart.UNDISPATCHED) {
            flow<Unit> { awaitCancellation() }
                .onCompletion { session.finishGeneration(messageId = reply.id) { saved = it } }
                .collect {}
        }

        generation.cancel()
        generation.join()

        assertNotNull(saved.currentMessages.single().finishedAt)
        assertTrue(saved.currentMessages.single().finishedAt != priorFinish)
        assertEquals(reply.createdAt, saved.currentMessages.single().createdAt)
    }

    private fun partialReply() = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = listOf(
            UIMessagePart.Reasoning("thinking so far", finishedAt = null),
            UIMessagePart.Text("partial reply"),
            UIMessagePart.Tool(
                toolCallId = "edit-1",
                toolName = "edit_file",
                input = "{}",
                output = listOf(UIMessagePart.Text("file updated")),
            ),
        ),
    )

    @Test fun failedImageStreamDiscardsOnlyItsInlinePreviewBeforePersistence() = runBlocking {
        val older = UIMessage.assistant("older").copy(parts = listOf(UIMessagePart.Image("file:///fixture/kept.png")))
        val reply = UIMessage.assistant("").copy(parts = listOf(
            UIMessagePart.Text("partial text"), UIMessagePart.Image("data:image/png;base64,"),
            UIMessagePart.Image("file:///fixture/completed.png")))
        val initial = Conversation.ofId(Uuid.random()).updateCurrentMessages(listOf(older, UIMessage.user("cat"), reply))
        val session = ConversationSession(initial.id, initial, this, {})
        var saved = initial
        session.finishGeneration(reply.id, discardInlineImageData = true) { saved = it }
        assertFalse(saved.currentMessages.last().hasBase64Part())
        assertEquals("file:///fixture/completed.png", saved.currentMessages.last().parts.filterIsInstance<UIMessagePart.Image>().single().url)
        assertEquals(older, saved.currentMessages.first())
        session.cleanup()
    }

    @Test
    fun `stop does not resume queued approval when predecessor cancels immediately`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val session = ConversationSession(id, Conversation.ofId(id), scope, {})
        try {
            var saved = false
            val first = scope.launch(start = CoroutineStart.LAZY) { awaitCancellation() }
            session.setJob(first)
            val second = scope.launch(start = CoroutineStart.LAZY) {
                afterPreviousGeneration(first) { saved = true }
            }
            session.setJob(second, cancelPrevious = false)
            session.cancelJobs().forEach { it.join() }
            assertFalse(saved)
            assertTrue(first.isCancelled)
            assertTrue(second.isCancelled)
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `queued approvals preserve a decision while its save is suspended`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val completions = mutableListOf<Throwable?>()
        val session = ConversationSession(id, Conversation.ofId(id), scope, {},
            { _, cause -> completions.add(cause) })
        try {
            val save = CompletableDeferred<Unit>()
            val decisions = mutableListOf<String>()
            val first = scope.launch(start = CoroutineStart.LAZY) {
                afterPreviousGeneration(null) {
                    save.await()
                    decisions.add("A")
                }
            }
            session.setJob(first, cancelPrevious = false)
            val second = scope.launch(start = CoroutineStart.LAZY) {
                afterPreviousGeneration(first) { decisions.add("B") }
            }
            session.setJob(second, cancelPrevious = false)
            assertTrue(first.isActive)
            assertTrue(decisions.isEmpty())
            save.complete(Unit)
            second.join()
            assertEquals(listOf("A", "B"), decisions)
            assertEquals(listOf<Throwable?>(null), completions)
            assertNull(session.getJob())
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `stopping queued approvals waits for all predecessors to stop`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val session = ConversationSession(id, Conversation.ofId(id), scope, {})
        try {
            val cleanup = CompletableDeferred<Unit>()
            val first = scope.launch(start = CoroutineStart.LAZY) {
                afterPreviousGeneration(null) {
                    try {
                        awaitCancellation()
                    } finally {
                        withContext(NonCancellable) { cleanup.await() }
                    }
                }
            }
            session.setJob(first, cancelPrevious = false)
            val second = scope.launch(start = CoroutineStart.LAZY) {
                afterPreviousGeneration(first) { error("Must not execute") }
            }
            session.setJob(second, cancelPrevious = false)
            val third = scope.launch(start = CoroutineStart.LAZY) {
                afterPreviousGeneration(second) { error("Must not execute") }
            }
            session.setJob(third, cancelPrevious = false)
            val stopped = session.cancelJobs()
            assertTrue(first.isCancelled)
            assertTrue(second.isCancelled)
            assertFalse(third.isCompleted)
            cleanup.complete(Unit)
            stopped.forEach { it.join() }
            assertTrue(third.isCompleted)
            assertTrue(first.isCompleted)
            assertTrue(second.isCompleted)
            assertNull(session.getJob())
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `replaced job finishing late cannot clear successor or advance queue`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val completions = mutableListOf<Throwable?>()
        val id = Uuid.random()
        val session = ConversationSession(
            id,
            Conversation.ofId(id),
            scope,
            {},
            { _, cause -> completions.add(cause) })
        try {
            val releaseOld = CompletableDeferred<Unit>()
            val releaseNew = CompletableDeferred<Unit>()
            val old = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) { releaseOld.await() }
                }
            }
            session.setJob(old)
            val successor = scope.launch(start = CoroutineStart.LAZY) { releaseNew.await() }
            session.setJob(successor)

            releaseOld.complete(Unit)
            old.join()
            assertSame(successor, session.getJob())
            assertTrue(completions.isEmpty())

            releaseNew.complete(Unit)
            successor.join()
            assertNull(session.getJob())
            assertEquals(listOf<Throwable?>(null), completions)
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `child progress stays through the final reply and clears when the turn finishes`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val session = ConversationSession(id, Conversation.ofId(id), scope, {})
        val finishReply = CompletableDeferred<Unit>()
        val run = ChatAgentRun(Uuid.random(), ChatAgentRunStatus.COMPLETED)
        try {
            val generation = scope.launch(start = CoroutineStart.LAZY) { finishReply.await() }
            session.agentRun.value = run
            session.setJob(generation)
            assertEquals(run, session.agentRun.value)

            finishReply.complete(Unit)
            generation.join()
            assertNull(session.agentRun.value)
            assertNull(session.getJob())

            val ordinaryReply = scope.launch(start = CoroutineStart.LAZY) { awaitCancellation() }
            session.setJob(ordinaryReply)
            assertNull(session.agentRun.value)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `instant completion does not leave a stale generation job`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val session = ConversationSession(id, Conversation.ofId(id), scope, {})
        try {
            session.setJob(scope.launch(start = CoroutineStart.LAZY) {})
            assertNull(session.getJob())
            assertFalse(session.isGenerating)
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }

    @Test
    fun `pending messages retain session even when queue is paused and page has no references`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val id = Uuid.random()
        val session = ConversationSession(id, Conversation.ofId(id), scope, {})
        try {
            assertFalse(session.isInUse)
            session.messageQueue.enqueue(listOf(UIMessagePart.Text("next")))
            session.messageQueue.pause()
            assertTrue(session.isInUse)
        } finally {
            session.cleanup()
            scope.cancel()
        }
    }
}
