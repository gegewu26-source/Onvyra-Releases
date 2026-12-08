package com.constx.onvyra.data.ai.tools

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.rerere.ai.util.HttpErrorCategory
import me.rerere.ai.util.HttpException
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private const val DEFAULT_RETRY_DELAY_MS = 1_500L
private const val MAX_AUTOMATIC_WAIT_MS = 15_000L

/** Normal batches use two model calls in parallel. A rate limit moves the remaining calls to a shared queue. */
internal class AgentRequestGate {
    private val serial = Mutex()
    private val rateLimit = AtomicReference<TimeMark?>()
    private val blocked = AtomicReference<HttpException?>()
    val blockedFailure: HttpException? get() = blocked.get()

    suspend fun <T> execute(onWait: (String) -> Unit, operation: suspend () -> T): T {
        checkBlocked()
        return if (rateLimit.get() != null) serial.withLock {
            waitForRateLimit(onWait)
            request(onWait, serialized = true, operation)
        } else request(onWait, serialized = false, operation)
    }

    private suspend fun <T> request(
        onWait: (String) -> Unit,
        serialized: Boolean,
        operation: suspend () -> T,
    ): T {
        val failure = try {
            return attempt(operation)
        } catch (failure: HttpException) {
            if (failure.category == HttpErrorCategory.QUOTA_EXHAUSTED) throw failure
            failure
        }
        when (failure.statusCode) {
            429 -> noteRateLimit(failure)
            503, 529 -> {
                val wait = failure.retryAfterMillis ?: DEFAULT_RETRY_DELAY_MS
                if (wait > MAX_AUTOMATIC_WAIT_MS) throw failure
                onWait("模型服务暂时繁忙，等待后重试一次")
                delay(wait)
            }
            else -> throw failure
        }

        suspend fun retryOnce(): T {
            waitForRateLimit(onWait)
            return try {
                attempt(operation)
            } catch (retryFailure: HttpException) {
                if (retryFailure.statusCode == 429 && retryFailure.category != HttpErrorCategory.QUOTA_EXHAUSTED) {
                    if (failure.statusCode == 429) blocked.compareAndSet(null, retryFailure)
                    else noteRateLimit(retryFailure)
                }
                throw retryFailure
            }
        }
        return if (!serialized && rateLimit.get() != null) serial.withLock { retryOnce() } else retryOnce()
    }

    private suspend fun <T> attempt(operation: suspend () -> T): T {
        checkBlocked()
        return try {
            operation()
        } catch (failure: HttpException) {
            if (failure.category == HttpErrorCategory.QUOTA_EXHAUSTED) blocked.set(failure)
            throw failure
        }
    }

    private fun noteRateLimit(failure: HttpException) {
        checkBlocked()
        val wait = failure.retryAfterMillis ?: DEFAULT_RETRY_DELAY_MS
        if (wait > MAX_AUTOMATIC_WAIT_MS) {
            blocked.compareAndSet(null, failure)
            throw failure
        }
        val next = TimeSource.Monotonic.markNow() + wait.milliseconds
        rateLimit.updateAndGet { existing ->
            if (existing == null || next.elapsedNow() < existing.elapsedNow()) next else existing
        }
    }

    private suspend fun waitForRateLimit(onWait: (String) -> Unit) {
        do {
            checkBlocked()
            val mark = rateLimit.get() ?: return
            val waiting = -mark.elapsedNow()
            if (waiting.isPositive()) {
                onWait("模型服务请求过快，正在按服务商要求等待")
                delay(waiting.inWholeMilliseconds + 1L)
            }
        } while (rateLimit.get() !== mark)
        checkBlocked()
    }

    private fun checkBlocked() {
        blocked.get()?.let { throw it }
    }
}

internal fun HttpException.agentFailureSummary(): String = when {
    category == HttpErrorCategory.QUOTA_EXHAUSTED ->
        "服务商账户额度不足。请检查所用模型的账户用量或等待额度恢复。"
    statusCode == 429 -> "服务商暂时限制请求频率（HTTP 429），可稍后再试。"
    statusCode == 503 || statusCode == 529 -> "模型服务暂时不可用（HTTP $statusCode）。"
    else -> "模型服务商拒绝了子任务请求。"
}
