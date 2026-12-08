package com.constx.onvyra.data.ai.tools

import com.constx.onvyra.data.datastore.Settings
import com.constx.onvyra.data.datastore.findModelById
import com.constx.onvyra.data.datastore.findProvider
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Modality
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelType
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.isDedicatedImageModel

internal fun Model.isEligibleForAgentWorker(): Boolean =
    type == ModelType.CHAT && !isDedicatedImageModel() &&
        Modality.TEXT in inputModalities && Modality.TEXT in outputModalities

internal data class AgentWorkerTarget(val model: Model, val provider: ProviderSetting?)

internal fun Settings.resolveAgentWorkerTargets(mainModel: Model): List<AgentWorkerTarget> {
    val inherited = AgentWorkerTarget(mainModel, mainModel.findProvider(providers))
    return listOf(agentWorkerModelId, agentSecondWorkerModelId).map { selection ->
        val model = findModelById(selection)?.takeIf {
            it.isEligibleForAgentWorker() && it.findProvider(providers, checkOverwrite = false)?.enabled == true
        }
        val provider = model?.findProvider(providers)?.takeIf { it.enabled }
        if (model != null && provider != null) AgentWorkerTarget(model, provider) else inherited
    }
}

internal class AgentExecutionSlot(
    val tools: List<Tool>,
    val newRequest: () -> AgentModelRequest,
    val requestGate: AgentRequestGate,
    val hostedReads: Set<BuiltInTools> = emptySet(),
)

internal class AgentExecutionRouting(val phase: AgentExecutionSlot, val workers: List<AgentExecutionSlot>)

internal fun Settings.createAgentExecutionRouting(
    mainModel: Model,
    tools: List<Tool>,
    allowChatTools: Boolean = false,
    newRequest: (Model) -> AgentModelRequest,
): AgentExecutionRouting {
    val gates = mutableMapOf<ProviderSetting?, AgentRequestGate>()
    fun gateFor(provider: ProviderSetting?): AgentRequestGate {
        // The effective provider can be a model-level override. Strip the model list so
        // endpoint/credential settings rather than the list of sibling models identify it.
        val route = provider?.copyProvider(models = emptyList())
        return gates.getOrPut(route) { AgentRequestGate() }
    }

    val workers = resolveAgentWorkerTargets(mainModel).map { target ->
        val supportedHostedReads = when (val provider = target.provider) {
            is ProviderSetting.Google -> setOf(BuiltInTools.Search, BuiltInTools.UrlContext)
            is ProviderSetting.Claude -> setOf(BuiltInTools.Search)
            is ProviderSetting.OpenAI -> if (provider.useResponseApi) setOf(BuiltInTools.Search) else emptySet()
            null -> emptySet()
        }
        val workerModel = target.model.copy(tools = target.model.tools.intersect(supportedHostedReads))
        AgentExecutionSlot(
            tools = eligibleAgentTools(workerModel, tools, allowChatTools)
                .filterNot { !allowChatTools && it.name == "search_web" && BuiltInTools.Search in workerModel.tools },
            newRequest = { newRequest(workerModel) },
            requestGate = gateFor(target.provider),
            hostedReads = workerModel.tools,
        )
    }
    val phase = AgentExecutionSlot(
        tools = workers.flatMap { it.tools }.distinctBy { it.name },
        newRequest = { newRequest(mainModel.copy(tools = emptySet())) },
        requestGate = gateFor(mainModel.findProvider(providers)),
    )
    return AgentExecutionRouting(phase, workers)
}
