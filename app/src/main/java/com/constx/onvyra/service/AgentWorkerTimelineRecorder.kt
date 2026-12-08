package com.constx.onvyra.service

import com.constx.onvyra.data.ai.agentWorkerName
import com.constx.onvyra.data.ai.requiresTaskUserAnswer
import com.constx.onvyra.data.ai.tools.AgentDelegationProgress
import com.constx.onvyra.data.ai.tools.AgentDelegationStage
import com.constx.onvyra.data.ai.tools.AgentWorkerUpdate
import me.rerere.ai.ui.UIMessagePart

private const val MAX_WORKER_PROGRESS_UPDATES = 48
private const val WORKER_UPDATE_PREFIX = "进展 · "

/** Stores public worker updates next to the tools that were visible when the update arrived. */
internal class AgentWorkerTimelineRecorder {
    private class WorkerTimeline {
        var lastStep: String? = null
        var lastToolCallId: String? = null
        val toolIds = mutableSetOf<String>()
        var updates = emptyList<AgentWorkerUpdate>()
    }

    private val timelines = mutableMapOf<String, WorkerTimeline>()

    @Synchronized
    fun recordTool(tool: UIMessagePart.Tool) {
        val worker = tool.agentWorkerName() ?: return
        if (requiresTaskUserAnswer(tool.toolName)) return
        val timeline = timelines.getOrPut(worker) { WorkerTimeline() }
        if (timeline.toolIds.add(tool.toolCallId)) timeline.lastToolCallId = tool.toolCallId
    }

    @Synchronized
    fun attachUpdates(rows: List<AgentDelegationProgress>): List<AgentDelegationProgress> = rows.map { row ->
        if (row.stage != AgentDelegationStage.WORKER) return@map row
        val timeline = timelines.getOrPut(row.name) { WorkerTimeline() }
        val step = row.currentStep
        if (step != timeline.lastStep) {
            timeline.lastStep = step
            if (step?.startsWith(WORKER_UPDATE_PREFIX) == true) {
                val text = step.removePrefix(WORKER_UPDATE_PREFIX).trim()
                if (text.isNotEmpty()) {
                    val update = AgentWorkerUpdate(text, timeline.lastToolCallId)
                    if (update != timeline.updates.lastOrNull()) {
                        timeline.updates = (timeline.updates + update).takeLast(MAX_WORKER_PROGRESS_UPDATES)
                    }
                }
            }
        }
        if (timeline.updates.isEmpty()) row else row.copy(updates = timeline.updates)
    }
}
