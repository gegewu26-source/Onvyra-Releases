package com.constx.onvyra.ui.components.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.constx.onvyra.R
import com.constx.onvyra.data.ai.taskToolChangesState
import com.constx.onvyra.data.ai.tools.AgentDelegationProgress
import com.constx.onvyra.data.ai.tools.AgentDelegationStatus
import com.constx.onvyra.data.media.parseVideoPreviewPayload
import com.constx.onvyra.ui.components.message.ChatMessageToolStep
import com.constx.onvyra.ui.components.message.GeneratedMediaPreview
import com.constx.onvyra.ui.components.message.ResolvedVideoPreview
import com.constx.onvyra.ui.components.richtext.MarkdownBlock
import com.constx.onvyra.ui.components.ui.ChainOfThoughtRow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Brain02
import me.rerere.hugeicons.stroke.Internet
import me.rerere.hugeicons.stroke.Wrench01
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val HostedReads = setOf("provider_search_web", "provider_web_fetch")
private val MediaTools = setOf("generate_media", "video_resolve", "video_search")
private const val ProgressPrefix = "进展 · "

internal sealed interface WorkerActivityEntry {
    data class Note(val text: String) : WorkerActivityEntry
    data class Tools(val calls: List<UIMessagePart.Tool>) : WorkerActivityEntry {
        val id: String get() = calls.first().toolCallId

        fun isExpanded(expandedGroups: Map<String, Boolean>): Boolean =
            expandedGroups[id] ?: calls.any { it.isPending }
    }
}

/** Keep transcript notes beside their recorded call rather than matching them by visible labels. */
internal fun buildWorkerActivityTimeline(
    worker: AgentDelegationProgress,
    tools: List<UIMessagePart.Tool>,
): List<WorkerActivityEntry> = buildList {
    if (worker.updates.isEmpty()) {
        val notes = worker.activity.filter { it.startsWith(ProgressPrefix) }.map { it.removePrefix(ProgressPrefix) }
        notes.forEach { add(WorkerActivityEntry.Note(it)) }
        worker.currentStep
            ?.takeIf { tools.isEmpty() && it.isNotBlank() && it.removePrefix(ProgressPrefix) !in notes }
            ?.let { add(WorkerActivityEntry.Note(it)) }
        if (tools.isNotEmpty()) add(WorkerActivityEntry.Tools(tools))
        return@buildList
    }

    val notesByAnchor = worker.updates.groupBy { it.afterToolCallId }
    notesByAnchor[null].orEmpty().forEach { add(WorkerActivityEntry.Note(it.text)) }
    val calls = mutableListOf<UIMessagePart.Tool>()
    val displayedIds = mutableSetOf<String>()
    for (tool in tools) {
        calls += tool
        val notes = notesByAnchor[tool.toolCallId].orEmpty()
        if (notes.isNotEmpty() && displayedIds.add(tool.toolCallId)) {
            add(WorkerActivityEntry.Tools(calls.toList()))
            calls.clear()
            notes.forEach { add(WorkerActivityEntry.Note(it.text)) }
        }
    }
    if (calls.isNotEmpty()) add(WorkerActivityEntry.Tools(calls.toList()))
    // A saved run may retain a progress update whose originating tool is no longer in history.
    worker.updates.filter { it.afterToolCallId != null && it.afterToolCallId !in displayedIds }
        .forEach { add(WorkerActivityEntry.Note(it.text)) }
}

internal fun LazyListScope.agentWorkerDetails(
    worker: AgentDelegationProgress,
    timeline: List<WorkerActivityEntry>,
    expandedGroups: MutableMap<String, Boolean>,
    onToolApproval: ((String, Boolean, String) -> Unit)?,
) {
    worker.assignment?.takeIf(String::isNotBlank)?.let { assignment ->
        item(key = "worker-assignment") {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        stringResource(R.string.chat_command_agent_worker_task),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { heading() },
                    )
                    WorkerExcerpt(assignment)
                }
            }
        }
    }
    timeline.forEachIndexed { index, entry ->
        when (entry) {
            is WorkerActivityEntry.Note -> item(key = "worker-note-$index") { WorkerProgressNote(entry.text) }
            is WorkerActivityEntry.Tools -> {
                val expanded = entry.isExpanded(expandedGroups)
                val groupKey = "worker-tools-${entry.id}-$index"
                item(key = groupKey) {
                    WorkerToolGroupSummary(entry.calls, expanded, onToggle = { expandedGroups[entry.id] = !expanded })
                }
                if (expanded) {
                    items(
                        count = entry.calls.size,
                        key = { toolIndex -> "$groupKey-call-$toolIndex" },
                        contentType = { "worker-tool" },
                    ) { toolIndex ->
                        WorkerToolRow(
                            entry.calls[toolIndex],
                            isFirst = toolIndex == 0,
                            isLast = toolIndex == entry.calls.lastIndex,
                            onToolApproval = onToolApproval,
                        )
                    }
                }
            }
        }
    }
    if (worker.updates.isEmpty() && timeline.none { it is WorkerActivityEntry.Tools }) {
        val activity = worker.activity.filterNot { it.startsWith(ProgressPrefix) || it == worker.currentStep }
        if (activity.isNotEmpty()) item(key = "worker-old-activity") { WorkerLegacyActivity(activity) }
    }
    worker.detail?.substringBefore("\n\n已取得的工具结果摘要\n")?.takeIf(String::isNotBlank)?.let { detail ->
        item(key = "worker-result") { WorkerResult(worker.status, detail) }
    }
}

internal fun workerPendingDetailIndex(
    worker: AgentDelegationProgress,
    timeline: List<WorkerActivityEntry>,
    expandedGroups: Map<String, Boolean>,
): Int? {
    var index = if (worker.assignment.isNullOrBlank()) 0 else 1
    for (entry in timeline) {
        index++
        if (entry is WorkerActivityEntry.Tools && entry.isExpanded(expandedGroups)) {
            val pending = entry.calls.indexOfFirst { it.isPending }
            if (pending >= 0) return index + pending
            index += entry.calls.size
        }
    }
    return null
}

@Composable
private fun WorkerProgressNote(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            HugeIcons.Brain02,
            contentDescription = null,
            modifier = Modifier.padding(top = 2.dp).size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun WorkerLegacyActivity(activity: List<String>) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    WorkerDisclosure(
        title = stringResource(R.string.chat_command_agent_activity),
        expanded = expanded,
        icon = HugeIcons.Brain02,
        modifier = Modifier.testTag("chat_agent_worker_activity"),
        onClick = { expanded = !expanded },
    )
    if (expanded) {
        for (entry in activity) WorkerProgressNote(entry)
    }
}

@Composable
private fun WorkerToolGroupSummary(
    tools: List<UIMessagePart.Tool>,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val (reads, executions) = remember(tools) {
        val completed = tools.filter { it.isExecuted && it.approvalState !is ToolApprovalState.Denied }
        val readCount = completed.count { it.toolName in HostedReads || !taskToolChangesState(it.toolName, it.inputAsJson()) }
        readCount to (completed.size - readCount)
    }
    val hasPending = tools.any { it.isPending }
    val labels = mutableListOf<String>()
    if (reads > 0) labels += stringResource(R.string.chat_command_agent_tools_read, reads)
    if (executions > 0) labels += stringResource(R.string.chat_command_agent_tools_executed, executions)
    if (hasPending) labels += stringResource(R.string.chat_command_agent_approval_waiting)
    val title = if (labels.isEmpty()) stringResource(R.string.chat_command_agent_tools_count, tools.size)
        else labels.joinToString(" · ")
    WorkerDisclosure(
        title = title,
        expanded = expanded,
        icon = if (reads > 0 && executions == 0) HugeIcons.Internet else HugeIcons.Wrench01,
        modifier = Modifier.testTag("chat_agent_worker_tools"),
        onClick = onToggle,
    )
}

@Composable
private fun WorkerToolRow(
    tool: UIMessagePart.Tool,
    isFirst: Boolean,
    isLast: Boolean,
    onToolApproval: ((String, Boolean, String) -> Unit)?,
) {
    Column(Modifier.fillMaxWidth().padding(start = 12.dp).testTag("chat_agent_tool_${tool.toolCallId}")) {
        ChainOfThoughtRow(isFirst, isLast) {
            ChatMessageToolStep(
                tool = tool,
                loading = !tool.isExecuted && !tool.isPending,
                onToolApproval = onToolApproval,
                titleOverride = workerWebToolTitle(tool),
                showWorkerName = false,
            )
        }
        if (tool.isExecuted && tool.toolName in MediaTools) {
            tool.output.filterIsInstance<UIMessagePart.Text>().forEach { output ->
                if (tool.toolName == "generate_media") {
                    GeneratedMediaPreview(output.text)
                } else {
                    val preview = remember(output.text) { parseVideoPreviewPayload(output.text) }
                    if (preview != null) key(preview.playbackId) { ResolvedVideoPreview(preview) }
                }
            }
        }
    }
}

@Composable
private fun workerWebToolTitle(tool: UIMessagePart.Tool): String? {
    val title = when (tool.toolName) {
        "provider_search_web" -> R.string.chat_command_agent_hosted_search
        "provider_web_fetch" -> R.string.chat_command_agent_hosted_read
        "web_fetch" -> R.string.chat_command_agent_web_read
        else -> return null
    }
    val input = tool.inputAsJson() as? JsonObject
    val subject = if (tool.toolName == "provider_search_web") {
        (input?.get("query") as? JsonPrimitive)?.contentOrNull
    } else {
        (input?.get("url") as? JsonPrimitive)?.contentOrNull?.toHttpUrlOrNull()?.host
    }
    val label = stringResource(title)
    return subject?.takeIf(String::isNotBlank)?.let { "$label · $it" } ?: label
}

@Composable
private fun WorkerDisclosure(
    title: String,
    expanded: Boolean,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val action = stringResource(
        if (expanded) R.string.chat_command_agent_collapse else R.string.chat_command_agent_expand,
    )
    Row(
        modifier = modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
            .clickable(onClickLabel = action, role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(
            if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun WorkerResult(status: AgentDelegationStatus, detail: String) {
    val failed = status == AgentDelegationStatus.FAILED
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            stringResource(if (failed) R.string.chat_command_agent_worker_error else R.string.chat_command_agent_worker_result),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.labelMedium,
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        WorkerExcerpt(detail, markdown = true, collapsedLines = 4)
    }
}

@Composable
private fun WorkerExcerpt(text: String, markdown: Boolean = false, collapsedLines: Int = 3) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var overflowing by remember(text) { mutableStateOf(false) }
    val compactMarkdown = markdown && text.length <= 144 && text.count { it == '\n' } <= 1
    if (compactMarkdown || expanded && markdown) {
        MarkdownBlock(content = text, style = MaterialTheme.typography.bodyMedium)
    } else {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflowing = it.hasVisualOverflow },
        )
    }
    if (expanded || overflowing) {
        WorkerDisclosure(
            title = stringResource(if (expanded) R.string.chat_command_agent_collapse else R.string.chat_command_agent_expand),
            expanded = expanded,
            onClick = { expanded = !expanded },
        )
    }
}
