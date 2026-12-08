package com.constx.onvyra.data.ai.compression

import com.constx.onvyra.data.model.ConversationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.ui.UIMessage
import kotlin.uuid.Uuid

internal data class SummaryTarget(val model: Model, val provider: ProviderSetting, val prompt: String, val locale: String)

internal data class PreparationSettings(
    val assistantId: Uuid, val config: ConversationConfig?, val chatModel: Model,
    val budget: AutoCompressionBudget, val messageLimit: Int, val target: SummaryTarget,
)

/** Only the original prefix and its single summary request are kept, in the live session. */
internal class PreparedSummary(
    val settings: PreparationSettings,
    val plan: CompressionPlan,
    private val prefix: List<UIMessage>,
    private val work: Deferred<String?>,
) {
    fun cancel() = work.cancel()

    suspend fun awaitOrNull(): String? = try {
        work.await()
    } catch (cancelled: CancellationException) {
        // A failed/evicted speculative request must not fail the real send; user cancellation still does.
        currentCoroutineContext().ensureActive()
        null
    }

    fun matches(currentSettings: PreparationSettings, source: List<UIMessage>, currentPlan: CompressionPlan): Boolean {
        if (settings != currentSettings || plan.startIndex != currentPlan.startIndex ||
            plan.cutIndex > currentPlan.cutIndex || source.getOrNull(plan.cutIndex)?.role != MessageRole.USER ||
            !unchangedCompressionPrefix(prefix, source, plan.cutIndex)) return false
        // Appended turns may move the ideal cut. Reuse an earlier whole-turn boundary only if the
        // extra uncompressed tail still fits the same recent-context budget used by the planner.
        if (plan.cutIndex < currentPlan.cutIndex) {
            var tailTokens = 0L
            for (i in plan.cutIndex until source.size) {
                tailTokens += estimateTextTokens(renderCompressionMessage(source[i]))
                if (tailTokens > settings.budget.window / 4) return false
            }
        }
        return true
    }
}

internal class SummaryPreparation(private val scope: CoroutineScope) {
    private var current: PreparedSummary? = null

    @Synchronized
    fun prepare(
        settings: PreparationSettings, source: List<UIMessage>, plan: CompressionPlan,
        summarize: suspend (prefix: List<UIMessage>) -> String,
    ) {
        if (current?.matches(settings, source, plan) == true) return
        clear()
        val prefix = source.take(plan.cutIndex)
        val work = scope.async(Dispatchers.Default) {
            try {
                summarize(prefix)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Remember the failed attempt for this prefix. A full request can retry once.
                null
            }
        }
        current = PreparedSummary(settings, plan, prefix, work)
    }

    @Synchronized
    fun take(settings: PreparationSettings?, source: List<UIMessage>, plan: CompressionPlan): PreparedSummary? {
        val candidate = current ?: return null
        current = null
        if (settings != null && candidate.matches(settings, source, plan)) return candidate
        candidate.cancel()
        return null
    }

    @Synchronized
    fun clear() {
        current?.cancel()
        current = null
    }
}
