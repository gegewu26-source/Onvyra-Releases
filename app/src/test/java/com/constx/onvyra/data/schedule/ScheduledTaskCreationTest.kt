package com.constx.onvyra.data.schedule

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ScheduledTaskCreationTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun task() = ScheduledTask(
        id = "stable-id", title = "task", assistantId = "assistant", prompt = "news",
        firstRunAtMillis = 10_000, nextRunAtMillis = 10_000, zoneId = "UTC",
    )

    @Test fun repeatedCreationReturnsTheExistingTaskWithoutConstructingOrResettingIt() {
        val existing = task().copy(enabled = false, revision = 4, lastStatus = ScheduledTaskStatus.SUCCEEDED, lastMessage = "done")
        val original = listOf(existing)
        val (updated, returned) = createScheduledTaskIfAbsent(original, existing.id) { error("A retry must not rebuild its task") }
        assertSame(original, updated)
        assertEquals(existing, returned)
    }

    @Test fun firstCreationAddsOneTaskAndPreservesOtherTasks() {
        val other = task().copy(id = "another-task")
        val wanted = task()
        val (updated, returned) = createScheduledTaskIfAbsent(listOf(other), wanted.id) { wanted }
        assertEquals(listOf(other, wanted), updated)
        assertEquals(wanted, returned)
    }

    @Test fun concurrentRetriesCommitOnePersistentTask() = runBlocking {
        val file = File(temporary.newFolder(), "tasks.json")
        val store = ScheduledTaskStore(file) { 0 }
        var builds = 0
        val returned = coroutineScope {
            List(20) {
                async {
                    store.update { current -> createScheduledTaskIfAbsent(current, "stable-id") { builds++; task() } }
                }
            }.awaitAll()
        }
        assertEquals(1, builds)
        assertEquals(listOf(task()), store.tasks.value)
        assertTrue(returned.all { it == task() })
        val reopened = ScheduledTaskStore(file) { 0 }
        reopened.awaitLoaded()
        assertEquals(listOf(task()), reopened.tasks.value)
    }

    @Test fun retryAfterExternalSchedulingFailureCanReuseTheAlreadyPersistedTask() = runBlocking {
        val file = File(temporary.newFolder(), "tasks.json")
        val store = ScheduledTaskStore(file) { 0 }
        val saved = store.update { current -> createScheduledTaskIfAbsent(current, "stable-id", ::task) }
        // Scheduling is outside the atomic write. A later retry must leave this exact record intact.
        val reopened = ScheduledTaskStore(file) { 0 }
        val retried = reopened.update { current -> createScheduledTaskIfAbsent(current, "stable-id") { error("Do not replace") } }
        assertEquals(saved, retried)
        assertEquals(1, reopened.tasks.value.size)
    }

    @Test fun mismatchedFactoryIdCannotCorruptTaskIdentity() {
        assertThrows(IllegalArgumentException::class.java) {
            createScheduledTaskIfAbsent(emptyList(), "expected") { task() }
        }
    }

    @Test fun anEnqueueFailureCanBeRetriedWithoutResettingThePersistedTask() = runBlocking {
        val store = ScheduledTaskStore(File(temporary.newFolder(), "tasks.json")) { 0 }
        var fail = true
        val received = mutableListOf<ScheduledTask>()
        val scheduler = scheduler { value ->
            if (fail) error("WorkManager unavailable")
            received += value
        }
        val first = runCatching { createAndScheduleTask(store, scheduler, "stable-id", ::task) }
        assertTrue(first.isFailure)
        assertEquals(listOf(task()), store.tasks.value)
        fail = false
        val retried = createAndScheduleTask(store, scheduler, "stable-id") { error("Do not reset") }
        assertEquals(task(), retried)
        assertEquals(listOf(task()), received)
        assertEquals(1, store.tasks.value.size)
    }

    @Test fun leavingThePageDuringLocalCommitStillFinishesEnqueue() = runBlocking {
        val store = ScheduledTaskStore(File(temporary.newFolder(), "tasks.json")) { 0 }
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val received = mutableListOf<ScheduledTask>()
        val scheduler = scheduler { value ->
            started.complete(Unit)
            release.await()
            received += value
        }
        val job = launch { createAndScheduleTask(store, scheduler, "stable-id", ::task) }
        started.await()
        job.cancel()
        release.complete(Unit)
        job.join()
        assertEquals(listOf(task()), store.tasks.value)
        assertEquals(listOf(task()), received)
    }

    private fun scheduler(enqueue: suspend (ScheduledTask) -> Unit) = object : ScheduledTaskScheduler {
        override suspend fun enqueue(task: ScheduledTask) = enqueue.invoke(task)
        override suspend fun replace(task: ScheduledTask) = error("Creation must not cancel an existing run")
        override suspend fun cancel(id: String) = error("Creation must not cancel an existing run")
    }
}
