package com.constx.onvyra.data.ai.tools

import com.constx.onvyra.data.datastore.DEFAULT_AUTO_MODEL_ID
import com.constx.onvyra.data.datastore.Settings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationResult
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.util.HttpErrorCategory
import me.rerere.ai.util.HttpException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

@OptIn(ExperimentalCoroutinesApi::class)
class AgentWorkerModelRoutingTest {
    private val chatModel = Model(modelId = "chat-model")
    private val firstWorker = Model(modelId = "first-worker")
    private val secondWorker = Model(modelId = "second-worker")

    @Test
    fun configuredWorkersResolveTheirOwnModelsAndEffectiveProviders() {
        val chatProvider = ProviderSetting.OpenAI(name = "Chat", models = listOf(chatModel))
        val firstProvider = ProviderSetting.Google(name = "First", models = listOf(firstWorker))
        val effectiveProvider = ProviderSetting.Claude(name = "Second override")
        val configuredSecond = secondWorker.copy(providerOverwrite = effectiveProvider)
        val secondProvider = ProviderSetting.OpenAI(name = "Second", models = listOf(configuredSecond))
        val settings = Settings(
            providers = listOf(chatProvider, firstProvider, secondProvider),
            agentWorkerModelId = firstWorker.id,
            agentSecondWorkerModelId = configuredSecond.id,
        )

        val targets = settings.resolveAgentWorkerTargets(chatModel)

        assertEquals(listOf(firstWorker, configuredSecond), targets.map { it.model })
        assertEquals(listOf(firstProvider.id, effectiveProvider.id), targets.map { it.provider?.id })
    }

    @Test
    fun unconfiguredOrUnavailableWorkersFollowTheActualChatModelIndependently() {
        val globalDefault = Model(modelId = "global-default")
        val image = Model(modelId = "image-only", type = ModelType.IMAGE)
        val chatProvider = ProviderSetting.OpenAI(name = "Chat", models = listOf(chatModel, globalDefault, image))
        val disabledProvider = ProviderSetting.Claude(enabled = false, models = listOf(secondWorker))
        val disabledOverride = Model(
            modelId = "disabled-effective-provider",
            providerOverwrite = ProviderSetting.OpenAI(enabled = false),
        )
        val enabledProvider = ProviderSetting.Google(models = listOf(firstWorker, disabledOverride))
        val settings = Settings(
            providers = listOf(chatProvider, disabledProvider, enabledProvider),
            chatModelId = globalDefault.id,
        )
        val noUsableOverride = listOf(null, Uuid.random(), secondWorker.id, disabledOverride.id, image.id)

        for (modelId in noUsableOverride) {
            val targets = settings.copy(
                agentWorkerModelId = firstWorker.id,
                agentSecondWorkerModelId = modelId,
            ).resolveAgentWorkerTargets(chatModel)
            assertEquals(listOf(firstWorker, chatModel), targets.map { it.model })
            assertEquals(listOf(enabledProvider.id, chatProvider.id), targets.map { it.provider?.id })
        }
        assertEquals(listOf(chatModel, chatModel), settings.resolveAgentWorkerTargets(chatModel).map { it.model })
    }

    @Test
    fun aStoredIdThatCoincidesWithTheHistoricalDefaultCanStillSelectAModel() {
        val customAuto = Model(modelId = "explicit-auto", id = DEFAULT_AUTO_MODEL_ID)
        val provider = ProviderSetting.OpenAI(models = listOf(chatModel, customAuto))
        val settings = Settings(providers = listOf(provider), agentWorkerModelId = customAuto.id)

        assertEquals(listOf(customAuto, chatModel), settings.resolveAgentWorkerTargets(chatModel).map { it.model })
    }

    @Test
    fun readOnlyToolsFollowWorkerModelAbilitiesAndGatesFollowProvider() {
        val toolModel = firstWorker.copy(abilities = listOf(ModelAbility.TOOL))
        val chatProvider = ProviderSetting.OpenAI(models = listOf(chatModel, toolModel))
        val otherProvider = ProviderSetting.Google(models = listOf(secondWorker))
        val settings = Settings(
            providers = listOf(chatProvider, otherProvider),
            agentWorkerModelId = toolModel.id,
            agentSecondWorkerModelId = secondWorker.id,
        )
        val search = Tool("search_web", "Search sources", execute = { emptyList() })
        val change = Tool("write_file", "Write files", execute = { emptyList() })

        val routing = settings.createAgentExecutionRouting(chatModel, listOf(search, change)) { model ->
            { _, _ -> reply(model, "Unused") }
        }

        assertEquals(listOf("search_web"), routing.workers[0].tools.map { it.name })
        assertTrue(routing.workers[1].tools.isEmpty())
        assertSame(routing.phase.requestGate, routing.workers[0].requestGate)
        assertNotSame(routing.phase.requestGate, routing.workers[1].requestGate)
    }

    @Test
    fun workerKeepsConfiguredHostedSearchAndFallsBackToLocalSearchOnChatCompletions() {
        val modelFeatures = setOf(BuiltInTools.Search, BuiltInTools.UrlContext, BuiltInTools.ImageGeneration)
        val main = chatModel.copy(abilities = listOf(ModelAbility.TOOL), tools = modelFeatures)
        val google = firstWorker.copy(abilities = listOf(ModelAbility.TOOL), tools = modelFeatures)
        val fallback = secondWorker.copy(abilities = listOf(ModelAbility.TOOL), tools = modelFeatures)
        val settings = Settings(
            providers = listOf(
                ProviderSetting.OpenAI(models = listOf(main, fallback)),
                ProviderSetting.Google(models = listOf(google)),
            ),
            agentWorkerModelId = google.id,
            agentSecondWorkerModelId = fallback.id,
        )
        val tools = listOf("search_web", "web_fetch", "write_file").map { name ->
            Tool(name, name, execute = { emptyList() })
        }
        val requestModels = mutableListOf<Model>()
        val routing = settings.createAgentExecutionRouting(main, tools) { model ->
            requestModels += model
            val request: AgentModelRequest = { _, _ -> reply(model, "Unused") }
            request
        }

        routing.phase.newRequest()
        routing.workers.forEach { it.newRequest() }
        assertEquals(listOf(main.id, google.id, fallback.id), requestModels.map { it.id })
        assertEquals(
            listOf(emptySet(), setOf(BuiltInTools.Search, BuiltInTools.UrlContext), emptySet()),
            requestModels.map { it.tools },
        )
        assertEquals(listOf("web_fetch"), routing.workers[0].tools.map { it.name })
        assertEquals(listOf("search_web", "web_fetch"), routing.workers[1].tools.map { it.name })
    }

    @Test
    fun planningAndSynthesisStayOnChatModelAndTheNextTaskUsesTheFreeSlot() = runTest {
        val calls = mutableListOf<Pair<String, String>>()
        val releaseFirst = CompletableDeferred<Unit>()
        val releaseSecond = CompletableDeferred<Unit>()
        val routing = distinctProviders().createAgentExecutionRouting(chatModel, emptyList()) { model ->
            { messages, _ ->
                val firstMessage = messages.first().toText()
                when {
                    firstMessage.startsWith("You are the planning agent.") -> {
                        calls += "plan" to model.modelId
                        reply(model, THREE_TASK_PLAN)
                    }
                    firstMessage.startsWith("You are the synthesis editor.") -> {
                        calls += "synthesis" to model.modelId
                        val evidence = messages.last().toText()
                        assertTrue(evidence.contains("First investigation confirmed"))
                        assertTrue(evidence.contains("Second investigation confirmed"))
                        assertTrue(evidence.contains("Third investigation confirmed"))
                        reply(model, "Combined verified findings")
                    }
                    else -> {
                        val assignment = messages.last().toText()
                        calls += assignment to model.modelId
                        when (assignment) {
                            "First investigation" -> releaseFirst.await()
                            "Second investigation" -> releaseSecond.await()
                        }
                        reply(model, "$assignment confirmed")
                    }
                }
            }
        }
        val workflow = async {
            runAgentWorkflow(
                request = UIMessage.user("Compare the sources"),
                context = emptyList(),
                tools = routing.phase.tools,
                newRequest = routing.phase.newRequest,
                phaseGate = routing.phase.requestGate,
                workerSlots = routing.workers,
                onProgress = {},
            )
        }

        runCurrent()
        assertEquals(
            listOf(
                "plan" to chatModel.modelId,
                "First investigation" to firstWorker.modelId,
                "Second investigation" to secondWorker.modelId,
            ),
            calls,
        )
        releaseSecond.complete(Unit)
        runCurrent()
        assertEquals("Third investigation" to secondWorker.modelId, calls.last())
        assertFalse(workflow.isCompleted)
        releaseFirst.complete(Unit)
        assertEquals("Combined verified findings", workflow.await().handoff)
        assertEquals("synthesis" to chatModel.modelId, calls.last())
    }

    @Test
    fun aWorkerQuotaFailureLeavesQueuedTasksForTheOtherProviderAndDoesNotBlockTheChatModel() = runTest {
        val chatCalls = mutableListOf<String>()
        val investigated = mutableListOf<Pair<String, String>>()
        val routing = distinctProviders().createAgentExecutionRouting(chatModel, emptyList()) { model ->
            { messages, _ ->
                when (model.id) {
                    firstWorker.id -> {
                        investigated += messages.last().toText() to model.modelId
                        throw HttpException(
                            "fixture exhaustion",
                            category = HttpErrorCategory.QUOTA_EXHAUSTED,
                            statusCode = 429,
                        )
                    }
                    secondWorker.id -> {
                        val assignment = messages.last().toText()
                        investigated += assignment to model.modelId
                        reply(model, "$assignment verified by second provider")
                    }
                    else -> {
                        assertEquals(chatModel.id, model.id)
                        chatCalls += messages.first().toText()
                        if (chatCalls.size == 1) {
                            reply(model, THREE_TASK_PLAN)
                        } else {
                            val handoff = messages.last().toText()
                            assertTrue(handoff.contains("Second investigation verified by second provider"))
                            assertTrue(handoff.contains("Third investigation verified by second provider"))
                            reply(model, "Verified two sources")
                        }
                    }
                }
            }
        }
        val workflow = runAgentWorkflow(
            request = UIMessage.user("Review three sources"),
            context = emptyList(),
            tools = routing.phase.tools,
            newRequest = routing.phase.newRequest,
            phaseGate = routing.phase.requestGate,
            workerSlots = routing.workers,
            onProgress = {},
        )

        val workers = workflow.rows.filter { it.stage == AgentDelegationStage.WORKER }
        assertEquals(
            listOf(AgentDelegationStatus.FAILED, AgentDelegationStatus.COMPLETED, AgentDelegationStatus.COMPLETED),
            workers.map { it.status },
        )
        assertEquals(
            setOf(
                "First investigation" to firstWorker.modelId,
                "Second investigation" to secondWorker.modelId,
                "Third investigation" to secondWorker.modelId,
            ),
            investigated.toSet(),
        )
        assertEquals(3, investigated.size)
        assertEquals(2, chatCalls.size)
        assertTrue(workflow.hasUsableEvidence)
        assertEquals("Verified two sources", workflow.handoff)
    }

    private fun reply(model: Model, text: String) =
        TextGenerationResult("fixture", model.modelId, UIMessage.assistant(text), "stop")

    private fun distinctProviders() = Settings(
        providers = listOf(
            ProviderSetting.OpenAI(models = listOf(chatModel)),
            ProviderSetting.Google(models = listOf(firstWorker)),
            ProviderSetting.Claude(models = listOf(secondWorker)),
        ),
        agentWorkerModelId = firstWorker.id,
        agentSecondWorkerModelId = secondWorker.id,
    )

    private companion object {
        const val THREE_TASK_PLAN = """{"tasks":[{"name":"A","assignment":"First investigation"},""" +
            """{"name":"B","assignment":"Second investigation"},{"name":"C","assignment":"Third investigation"}]}"""
    }
}
