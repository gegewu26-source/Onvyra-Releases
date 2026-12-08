package com.constx.onvyra.data.ai.compression

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import me.rerere.ai.core.TokenUsage
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.*
import org.junit.Test
import kotlin.uuid.Uuid

class SummaryPreparationTest {
    private val model = Model(contextLength = 1_000_000)
    private val source = listOf(UIMessage.user("old"), UIMessage.assistant("old answer"), UIMessage.user("latest"))
    private val settings = PreparationSettings(Uuid.random(), null, model, autoCompressionBudget(model, null, 510_000),
        8, SummaryTarget(model, ProviderSetting.OpenAI(), "summary prompt", "中文"))
    private val plan = CompressionPlan(0, 2)

    @Test fun providerUsageDrivesBothStagesAtTheEffectiveUserThreshold() {
        for (input in listOf(510_000, 201, Int.MAX_VALUE)) {
            val budget = autoCompressionBudget(model, null, input)
            fun stage(n: Long): CompressionStage {
                val answer = UIMessage.assistant("answer").copy(modelId = model.id,
                    lastRequestUsage = TokenUsage(promptTokens = n.toInt()))
                return autoCompressionStage(source + answer, listOf(UIMessage.user("small")), emptyList(), model, budget, 0)
            }
            val warm = (98 * budget.threshold + 99) / 100
            assertEquals(CompressionStage.BELOW, stage(warm - 1))
            assertEquals(CompressionStage.PREPARE, stage(warm))
            assertEquals(CompressionStage.PREPARE, stage(budget.threshold - 1))
            assertEquals(CompressionStage.COMMIT, stage(budget.threshold))
        }
    }

    @Test fun unfinishedPreparationIsSharedAcrossAppendedTurnsAndConsumedOnce() = runBlocking {
        val cache = SummaryPreparation(this)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        cache.prepare(settings, source, plan) { prefix ->
            assertEquals(source.take(2), prefix)
            started.complete(Unit)
            release.await()
            "summary"
        }
        started.await()
        val appended = source + UIMessage.assistant("another reply") + UIMessage.user("another turn")
        val laterPlan = CompressionPlan(0, 4)
        cache.prepare(settings, appended, laterPlan) { error("Must not submit twice") }
        val prepared = cache.take(settings, appended, laterPlan)!!
        assertEquals(plan, prepared.plan)
        release.complete(Unit)
        assertEquals("summary", prepared.awaitOrNull())
        assertNull(cache.take(settings, appended, laterPlan))
    }

    @Test fun editsInvalidCheckpointsChangedModelsAndChangedBudgetsRejectPreparedSummary() = runBlocking {
        val cache = SummaryPreparation(this)
        val edited = listOf(source[0].copy(parts = listOf(UIMessagePart.Text("changed")))) + source.drop(1)
        val invalid = listOf(source[0].copy(contextCheckpointInvalidated = true)) + source.drop(1)
        val branch = listOf(UIMessage.user("branch")) + source.drop(1)
        for (messages in listOf(edited, invalid, branch)) {
            cache.prepare(settings, source, plan) { "stale" }
            assertNull(cache.take(settings, messages, plan))
        }
        for (changed in listOf(settings.copy(target = settings.target.copy(prompt = "new prompt")),
            settings.copy(chatModel = Model()), settings.copy(budget = autoCompressionBudget(model, null, 100_000)))) {
            cache.prepare(settings, source, plan) { "stale" }
            assertNull(cache.take(changed, source, plan))
        }
        cache.prepare(settings, source, plan) { "stale" }
        assertNull(cache.take(settings, source, CompressionPlan(1, 2)))
    }

    @Test fun abortedPreparationDoesNotTouchHistoryAndFailedRequestPermitsNormalFallback() = runBlocking {
        val cache = SummaryPreparation(this)
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        cache.prepare(settings, source, plan) {
            started.complete(Unit)
            try { awaitCancellation() } finally { cancelled.complete(Unit) }
        }
        started.await()
        cache.clear()
        cancelled.await()
        assertNull(cache.take(settings, source, plan))
        cache.prepare(settings, source, plan) { error("provider unavailable") }
        assertNull(cache.take(settings, source, plan)!!.awaitOrNull())
        assertFalse(source.any { it.isContextCheckpoint })
    }
}
