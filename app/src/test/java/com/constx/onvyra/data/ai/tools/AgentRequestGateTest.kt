package com.constx.onvyra.data.ai.tools

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.rerere.ai.util.HttpErrorCategory
import me.rerere.ai.util.HttpException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AgentRequestGateTest {
    @Test
    fun shortRateLimitWaitsThenRetriesOnce() = runTest {
        val gate = AgentRequestGate()
        var calls = 0
        val progress = mutableListOf<String>()
        val result = async {
            gate.execute(progress::add) {
                if (++calls == 1) throw HttpException("limited", statusCode = 429, retryAfterMillis = 1_000)
                "Recovered"
            }
        }
        runCurrent()
        assertEquals(1, calls)
        assertTrue(progress.any { it.contains("等待") })
        advanceTimeBy(1_100)
        assertEquals("Recovered", result.await())
        assertEquals(2, calls)
        assertNull(gate.blockedFailure)
    }

    @Test
    fun repeatedRateLimitStopsFurtherCalls() = runTest {
        val gate = AgentRequestGate()
        var calls = 0
        repeat(3) {
            val result = runCatching {
                gate.execute({}) {
                    calls++
                    throw HttpException("slow down", statusCode = 429, retryAfterMillis = 1)
                }
            }
            assertTrue(result.isFailure)
        }
        assertEquals(2, calls)
        assertNotNull(gate.blockedFailure)
    }

    @Test
    fun overloadFollowedByRateLimitRetriesOnlyOnceAndQueuesOtherWorkers() = runTest {
        val gate = AgentRequestGate()
        val progress = mutableListOf<String>()
        val calls = mutableListOf<String>()
        val first = async {
            runCatching {
                gate.execute(progress::add) {
                    calls += "first"
                    if (calls.size == 1) throw HttpException("busy", statusCode = 503, retryAfterMillis = 1)
                    throw HttpException("limited", statusCode = 429, retryAfterMillis = 2_000)
                }
            }
        }
        assertTrue(first.await().isFailure)
        assertEquals(listOf("first", "first"), calls)
        val second = async {
            gate.execute(progress::add) {
                calls += "second"
                "Resumed"
            }
        }
        runCurrent()
        assertEquals(listOf("first", "first"), calls)
        advanceTimeBy(2_100)
        assertEquals("Resumed", second.await())
        assertEquals(listOf("first", "first", "second"), calls)
    }

    @Test
    fun hardQuotaAndLongRetryAfterDoNotSendAdditionalRequests() = runTest {
        val failures = listOf(
            HttpException("hard cap", HttpErrorCategory.QUOTA_EXHAUSTED, statusCode = 429),
            HttpException("long limit", statusCode = 429, retryAfterMillis = 120_000),
        )
        for (failure in failures) {
            val gate = AgentRequestGate()
            var calls = 0
            repeat(3) {
                val result = runCatching { gate.execute({}) { calls++; throw failure } }
                assertTrue(result.isFailure)
            }
            assertEquals(1, calls)
            assertEquals(failure, gate.blockedFailure)
        }
    }
}
