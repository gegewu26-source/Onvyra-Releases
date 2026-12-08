package com.constx.onvyra.ui.components.ai

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.constx.onvyra.R
import com.constx.onvyra.data.ai.agentWorkerName
import com.constx.onvyra.data.ai.requiresTaskUserAnswer
import com.constx.onvyra.data.ai.tools.AgentDelegationProgress
import com.constx.onvyra.data.ai.tools.AgentDelegationStage
import com.constx.onvyra.data.ai.tools.AgentDelegationStatus
import com.constx.onvyra.data.model.ChatAgentRunStatus
import com.constx.onvyra.ui.components.richtext.MarkdownBlock
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.uuid.Uuid
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01

private const val CollapsedWorkerCount = 5
private const val ParentDetail = -1
private val AgentAvatarSize = 38.dp

@Composable
internal fun ChatAgentProgressButton(
    agents: List<AgentDelegationProgress>,
    runStatus: ChatAgentRunStatus?,
    runKey: Uuid? = null,
    tools: List<UIMessagePart.Tool> = emptyList(),
    onToolApproval: ((String, Boolean, String) -> Unit)? = null,
    historical: Boolean = false,
) {
    val identity = runKey?.toString()
    var expanded by rememberSaveable(identity) { mutableStateOf(false) }
    var showAll by rememberSaveable(identity) { mutableStateOf(false) }
    var selectedIndex by rememberSaveable(identity) { mutableStateOf<Int?>(null) }
    val workers = agents.filter { it.stage == AgentDelegationStage.WORKER }
    val planning = agents.firstOrNull { it.stage == AgentDelegationStage.PLANNING }
    val synthesis = agents.firstOrNull { it.stage == AgentDelegationStage.SYNTHESIS }
    val workerTools = remember(tools) {
        tools.filterNot { requiresTaskUserAnswer(it.toolName) }.groupBy { it.agentWorkerName() }
    }
    val pendingWorkers = remember(workers, workerTools) {
        workers.filter { worker -> workerTools[worker.name].orEmpty().any { it.isPending } }
            .mapTo(mutableSetOf()) { it.name }
    }
    val approvalLabel = stringResource(R.string.chat_command_agent_approval_waiting)
    val active = workers.count { it.status == AgentDelegationStatus.RUNNING }
    val queued = workers.count { it.status == AgentDelegationStatus.QUEUED }
    val runLabel = runStatus?.let { stringResource(it.labelResource) }
    val title = stringResource(R.string.chat_command_agent_panel_title)
    val summary = if (workers.isNotEmpty()) {
        stringResource(R.string.chat_command_agent_counts, active, queued, workers.size - active - queued, workers.size)
    } else if (runStatus == ChatAgentRunStatus.PREPARING) {
        stringResource(R.string.chat_command_agent_running)
    } else {
        runLabel ?: stringResource(R.string.chat_command_agent_no_workers)
    }
    val palette = remember(identity) {
        AgentAvatar.entries.filter { it != AgentAvatar.PARENT }.shuffled(Random(identity?.hashCode() ?: 0))
    }
    val visibleIndices = remember(workers.size, showAll) {
        val count = if (showAll) workers.size else minOf(CollapsedWorkerCount, workers.size)
        List(count) { it }
    }
    val motion = rememberAgentCharacterMotion(workers, runKey, expanded, visibleIndices)
    val animations = agentCharacterAnimationsEnabled()
    val running = runStatus == ChatAgentRunStatus.PREPARING || runStatus == ChatAgentRunStatus.RUNNING ||
        agents.any { it.status == AgentDelegationStatus.RUNNING }
    val composerClock = rememberAgentEyeClock(rememberAgentAvatarClock(animations && running && !expanded))

    IconButton(
        onClick = {
            if (pendingWorkers.size == 1) {
                selectedIndex = workers.indexOfFirst { it.name in pendingWorkers }
                if ((selectedIndex ?: -1) >= CollapsedWorkerCount) showAll = true
            }
            expanded = true
        },
        modifier = Modifier
            .testTag(if (historical) "chat_agent_history_progress" else "chat_agent_progress")
            .semantics {
                contentDescription = title
                stateDescription = listOfNotNull(
                    runLabel?.takeIf { it != summary },
                    summary,
                    approvalLabel.takeIf { pendingWorkers.isNotEmpty() },
                ).joinToString(" · ")
            }
            .minimumInteractiveComponentSize()
            .size(28.dp),
    ) {
        Box(Modifier.size(28.dp)) {
            AgentAvatarArtwork(AgentAvatar.PARENT, Modifier.size(28.dp), composerClock)
            if (pendingWorkers.isNotEmpty()) AgentApprovalBadge(Modifier.align(Alignment.TopEnd))
        }
    }

    if (expanded) {
        ChatAgentProgressSheet(
            title = title,
            summary = summary,
            workers = workers,
            workerTools = workerTools,
            pendingWorkers = pendingWorkers,
            planning = planning,
            synthesis = synthesis,
            palette = palette,
            visibleIndices = visibleIndices,
            showAll = showAll,
            selectedIndex = selectedIndex,
            motion = motion,
            animations = animations,
            onToolApproval = onToolApproval,
            onMore = {
                showAll = !showAll
                if (!showAll && (selectedIndex ?: -1) >= CollapsedWorkerCount) selectedIndex = null
            },
            onSelect = { selectedIndex = it.takeUnless { index -> index == selectedIndex } },
            onDismissDetails = { selectedIndex = null },
            onDismiss = {
                selectedIndex = null
                expanded = false
            },
        )
    }
}

@Composable
private fun ChatAgentProgressSheet(
    title: String,
    summary: String,
    workers: List<AgentDelegationProgress>,
    workerTools: Map<String?, List<UIMessagePart.Tool>>,
    pendingWorkers: Set<String>,
    planning: AgentDelegationProgress?,
    synthesis: AgentDelegationProgress?,
    palette: List<AgentAvatar>,
    visibleIndices: List<Int>,
    showAll: Boolean,
    selectedIndex: Int?,
    motion: State<AgentCharacterMotion?>,
    animations: Boolean,
    onToolApproval: ((String, Boolean, String) -> Unit)?,
    onMore: () -> Unit,
    onSelect: (Int) -> Unit,
    onDismissDetails: () -> Unit,
    onDismiss: () -> Unit,
) {
    val clock = rememberAgentAvatarClock(animations, workers.any { it.status == AgentDelegationStatus.RUNNING })
    val eyeClock = rememberAgentEyeClock(clock)
    val selectedWorker = selectedIndex?.let(workers::getOrNull)
    val selectedTools = selectedWorker?.let { workerTools[it.name] }.orEmpty()
    val workerTimeline = remember(selectedWorker, selectedTools) {
        selectedWorker?.let { buildWorkerActivityTimeline(it, selectedTools) }.orEmpty()
    }
    val expandedToolGroups = remember(selectedIndex) { mutableStateMapOf<String, Boolean>() }
    val pendingGroups = remember(workerTimeline) {
        workerTimeline.filterIsInstance<WorkerActivityEntry.Tools>().flatMap { group ->
            group.calls.filter { it.isPending }.map { group.id to it.toolCallId }
        }
    }
    LaunchedEffect(selectedIndex, pendingGroups) {
        pendingGroups.forEach { (groupId) -> expandedToolGroups[groupId] = true }
    }
    val pendingDetailItem = selectedWorker?.let { workerPendingDetailIndex(it, workerTimeline, expandedToolGroups) }
    val phases = listOfNotNull(planning, synthesis)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        dragHandle = null,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("chat_agent_panel")
                .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onDismiss) {
                    Icon(HugeIcons.Cancel01, contentDescription = stringResource(R.string.chat_command_close))
                }
            }
            var anchorWidth by remember { mutableStateOf(0) }
            var anchorTop by remember { mutableStateOf(0) }
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
                    .onGloballyPositioned { coordinates ->
                        if (!coordinates.isAttached) return@onGloballyPositioned
                        anchorWidth = coordinates.size.width
                        anchorTop = coordinates.positionInWindow().y.roundToInt()
                    },
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (workers.isNotEmpty()) {
                        AgentWorkerArena(
                            workers = workers,
                            pendingWorkers = pendingWorkers,
                            palette = palette,
                            visibleIndices = visibleIndices,
                            showAll = showAll,
                            selectedIndex = selectedIndex,
                            motion = motion,
                            clock = clock,
                            eyeClock = eyeClock,
                            onMore = onMore,
                            onSelect = onSelect,
                        )
                    }
                    AgentParentSection(
                        planning = planning,
                        synthesis = synthesis,
                        expanded = selectedIndex == ParentDetail,
                        eyeClock = eyeClock,
                        onClick = { onSelect(ParentDetail) },
                    )
                }
                if (selectedWorker != null || selectedIndex == ParentDetail && phases.isNotEmpty()) {
                    key(selectedIndex) {
                        AgentDetailsPopup(
                            anchorWidth = anchorWidth,
                            anchorTop = anchorTop,
                            tag = if (selectedWorker != null) "chat_agent_worker_detail" else "chat_agent_phase_detail",
                            pendingDetailItem = pendingDetailItem,
                            heading = {
                                if (selectedWorker != null) {
                                    AgentWorkHeader(selectedWorker.name, selectedWorker.status)
                                } else {
                                    AgentWorkHeader(
                                        stringResource(R.string.chat_command_agent_parent),
                                        phases.last().status,
                                    )
                                }
                            },
                            onDismiss = onDismissDetails,
                        ) {
                            if (selectedWorker != null) {
                                agentWorkerDetails(selectedWorker, workerTimeline, expandedToolGroups, onToolApproval)
                            } else {
                                item(key = "parent-details") { AgentParentDetails(phases) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentParentSection(
    planning: AgentDelegationProgress?,
    synthesis: AgentDelegationProgress?,
    expanded: Boolean,
    eyeClock: State<Float>?,
    onClick: () -> Unit,
) {
    val title = stringResource(R.string.chat_command_agent_parent)
    val status = (synthesis ?: planning)?.status
    val statusLabel = status?.let { stringResource(it.labelResource) }
    Column(
        modifier = Modifier.fillMaxWidth().testTag("chat_agent_summary"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.labelMedium)
        IconButton(
            onClick = onClick,
            enabled = status != null,
            modifier = Modifier
                .size(48.dp)
                .testTag("chat_agent_parent_detail")
                .semantics {
                    contentDescription = title
                    selected = expanded
                    if (statusLabel != null) stateDescription = statusLabel
                },
        ) {
            Box(Modifier.size(AgentAvatarSize)) {
                AgentAvatarArtwork(AgentAvatar.PARENT, Modifier.size(AgentAvatarSize), eyeClock, phase = .13f)
                if (status != null) AgentWorkerStatus(status, Modifier.align(Alignment.BottomEnd))
            }
        }
    }
}

@Composable
private fun AgentWorkerArena(
    workers: List<AgentDelegationProgress>,
    pendingWorkers: Set<String>,
    palette: List<AgentAvatar>,
    visibleIndices: List<Int>,
    showAll: Boolean,
    selectedIndex: Int?,
    motion: State<AgentCharacterMotion?>,
    clock: State<Float>?,
    eyeClock: State<Float>?,
    onMore: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    val hiddenCount = (workers.size - CollapsedWorkerCount).coerceAtLeast(0)
    val overflow = hiddenCount > 0
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val approvalLabel = stringResource(R.string.chat_command_agent_approval_waiting)
    val participants by remember(motion) {
        derivedStateOf(structuralEqualityPolicy()) { motion.value?.let { it.actorIndex to it.targetIndex } }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().clipToBounds().testTag("chat_agent_worker_track")) {
        val displayedCount = visibleIndices.size + if (overflow) 1 else 0
        val slotWidth = (maxWidth / displayedCount.coerceIn(1, 6)).coerceAtLeast(48.dp)
        val trackWidth = slotWidth * displayedCount
        val trackHeight = 72.dp
        val centerY = 42.dp
        val avatarSize = AgentAvatarSize
        val scroll = rememberScrollState()
        fun slotNumber(workerIndex: Int): Int =
            if (workerIndex < CollapsedWorkerCount) workerIndex else workerIndex + 1
        fun left(slot: Int) = slotWidth * if (rtl) displayedCount - 1 - slot else slot
        val centers = remember(visibleIndices, slotWidth, displayedCount, density, rtl) {
            visibleIndices.associateWith { index ->
                val slot = slotNumber(index)
                with(density) {
                    Offset(
                        (left(slot) + slotWidth / 2).toPx(),
                        centerY.toPx(),
                    )
                }
            }
        }
        val avatarPixels = with(density) { avatarSize.toPx() }

        Box(Modifier.fillMaxWidth().horizontalScroll(scroll).width(trackWidth).height(trackHeight)) {
            for (index in visibleIndices) {
                val agent = workers[index]
                val slot = slotNumber(index)
                key(index) {
                    val status = stringResource(agent.status.labelResource)
                    Box(
                        modifier = Modifier
                            .absoluteOffset(x = left(slot) + (slotWidth - 48.dp) / 2, y = centerY - 24.dp)
                            .size(48.dp)
                            .testTag("chat_agent_worker_$index")
                            .clip(MaterialTheme.shapes.medium)
                            .clickable(role = Role.Button) { onSelect(index) }
                            .semantics {
                                contentDescription = agent.name
                                stateDescription = if (agent.name in pendingWorkers) "$status · $approvalLabel" else status
                                selected = selectedIndex == index
                            },
                    ) {
                        if (selectedIndex == index) {
                            Box(
                                Modifier.align(Alignment.BottomCenter)
                                    .width(14.dp)
                                    .height(2.dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                            )
                        }
                    }
                }
            }
            if (overflow) {
                val overflowWorkers = (CollapsedWorkerCount until workers.size).sortedBy {
                    workers[it].status == AgentDelegationStatus.RUNNING
                }.takeLast(3)
                val hiddenActive = !showAll && overflowWorkers.any {
                    workers[it].status == AgentDelegationStatus.RUNNING
                }
                AgentOverflowButton(
                    modifier = Modifier
                        .absoluteOffset(x = left(CollapsedWorkerCount), y = centerY - 24.dp)
                        .width(slotWidth)
                        .height(48.dp)
                        .testTag("chat_agent_more"),
                    workerIndices = overflowWorkers,
                    workers = workers,
                    palette = palette,
                    count = hiddenCount,
                    showAll = showAll,
                    hiddenActive = hiddenActive,
                    hiddenApproval = !showAll && workers.drop(CollapsedWorkerCount).any { it.name in pendingWorkers },
                    clock = clock,
                    onClick = onMore,
                )
            }
            // Draw characters over fixed interaction slots. Choreography never moves the hit target.
            val paintOrder = if (participants == null) visibleIndices else visibleIndices.sortedBy {
                when (it) {
                    participants?.first -> 2
                    participants?.second -> 1
                    else -> 0
                }
            }
            for (index in paintOrder) {
                val agent = workers[index]
                val slot = slotNumber(index)
                key(index) {
                    val poseState = remember(motion, index, agent.status, centers, avatarPixels) {
                        derivedStateOf(structuralEqualityPolicy()) {
                            val frame = motion.value
                            if (frame != null && (frame.actorIndex == index || frame.targetIndex == index)) {
                                frame.poseFor(index, agent.status, centers, avatarPixels)
                            } else null
                        }
                    }
                    val pose = remember(poseState) { { poseState.value } }
                    Box(
                        modifier = Modifier
                            .absoluteOffset(
                                x = left(slot) + (slotWidth - avatarSize) / 2,
                                y = centerY - avatarSize / 2,
                            )
                            .size(avatarSize),
                    ) {
                        AgentAvatarArtwork(
                            avatar = palette[index % palette.size],
                            clock = eyeClock,
                            phase = index * .17f,
                            reactingPose = pose,
                            modifier = Modifier.size(avatarSize).graphicsLayer {
                                val frame = pose() ?: if (
                                    clock != null && agent.status == AgentDelegationStatus.RUNNING
                                ) activeAgentIdlePose(avatarPixels, clock.value + index * .047f) else null
                                translationX = frame?.translationX ?: 0f
                                translationY = frame?.translationY ?: 0f
                                rotationZ = frame?.rotationZ ?: 0f
                                scaleX = frame?.scaleX ?: 1f
                                scaleY = frame?.scaleY ?: 1f
                            },
                        )
                        if (clock != null && (participants?.first == index || participants?.second == index)) {
                            AgentChoreographyEffect(Modifier.size(avatarSize), pose)
                        }
                        AgentWorkerStatus(agent.status, Modifier.align(Alignment.BottomEnd))
                        if (agent.name in pendingWorkers) AgentApprovalBadge(Modifier.align(Alignment.TopEnd))
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentOverflowButton(
    modifier: Modifier,
    workerIndices: List<Int>,
    workers: List<AgentDelegationProgress>,
    palette: List<AgentAvatar>,
    count: Int,
    showAll: Boolean,
    hiddenActive: Boolean,
    hiddenApproval: Boolean,
    clock: State<Float>?,
    onClick: () -> Unit,
) {
    val runningLabel = stringResource(R.string.chat_command_agent_running)
    val approvalLabel = stringResource(R.string.chat_command_agent_approval_waiting)
    Column(
        modifier = modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick)
            .semantics {
                if (hiddenApproval) stateDescription = approvalLabel
                else if (hiddenActive) stateDescription = runningLabel
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val label = if (showAll) stringResource(R.string.chat_command_agent_hide_workers)
        else stringResource(R.string.chat_command_agent_more_workers, count)
        Box(Modifier.width(44.dp).height(24.dp)) {
            for ((index, workerIndex) in workerIndices.withIndex()) {
                key(workerIndex) {
                    val active = !showAll && workers[workerIndex].status == AgentDelegationStatus.RUNNING
                    AgentAvatarArtwork(
                        avatar = palette[workerIndex % palette.size],
                        modifier = Modifier.absoluteOffset(x = (index * 10).dp).size(24.dp).graphicsLayer {
                            if (active && clock != null) {
                                val hop = activeAgentIdlePose(24.dp.toPx(), clock.value + workerIndex * .047f)
                                translationY = hop.translationY * .45f
                                rotationZ = hop.rotationZ * .55f
                            }
                        },
                    )
                }
            }
            if (hiddenActive) {
                AgentWorkerStatus(AgentDelegationStatus.RUNNING, Modifier.align(Alignment.BottomEnd))
            }
            if (hiddenApproval) AgentApprovalBadge(Modifier.align(Alignment.TopEnd))
        }
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AgentApprovalBadge(modifier: Modifier) {
    Box(modifier.size(8.dp).background(MaterialTheme.colorScheme.error, CircleShape))
}

@Composable
private fun AgentWorkerStatus(status: AgentDelegationStatus, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val color = when (status) {
        AgentDelegationStatus.RUNNING -> colors.primary
        AgentDelegationStatus.QUEUED -> colors.outlineVariant
        AgentDelegationStatus.COMPLETED -> colors.tertiary
        AgentDelegationStatus.FAILED -> colors.error
        AgentDelegationStatus.CANCELLED -> colors.outline
    }
    Canvas(modifier.size(9.dp)) {
        drawCircle(color, radius = size.width * .34f)
        if (status == AgentDelegationStatus.COMPLETED) {
            val check = Path().apply {
                moveTo(size.width * .34f, size.height * .52f)
                lineTo(size.width * .45f, size.height * .64f)
                lineTo(size.width * .67f, size.height * .37f)
            }
            drawPath(check, colors.onTertiary, style = Stroke(size.width * .09f))
        }
    }
}

@Composable
private fun AgentDetailsPopup(
    anchorWidth: Int,
    anchorTop: Int,
    tag: String,
    pendingDetailItem: Int?,
    heading: @Composable () -> Unit,
    onDismiss: () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    val density = LocalDensity.current
    val top = WindowInsets.safeDrawing.getTop(density)
    val bottom = WindowInsets.safeDrawing.getBottom(density)
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val gap = with(density) { 6.dp.roundToPx() }
    val heightAbove = with(density) { (anchorTop - top - gap).coerceAtLeast(0).toDp() }
    val safeHeight = with(density) { (windowHeight - top - bottom).coerceAtLeast(0).toDp() }
    // On a short window allow the card to overlap the sheet rather than move the avatar row.
    val heightLimit = minOf(maxOf(heightAbove, 140.dp), safeHeight, 464.dp)
    if (anchorWidth <= 0 || heightLimit < 72.dp) return
    val position = remember(top, gap) { AgentDetailsPopupPosition(top, gap) }
    Popup(
        popupPositionProvider = position,
        properties = PopupProperties(focusable = false, dismissOnBackPress = false, dismissOnClickOutside = false),
    ) {
        Surface(
            modifier = with(density) {
                Modifier.width(minOf(anchorWidth.toDp(), 480.dp)).heightIn(max = heightLimit)
            }.testTag(tag),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { heading() }
                    IconButton(onClick = onDismiss) {
                        Icon(HugeIcons.Cancel01, contentDescription = stringResource(R.string.chat_command_close))
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val scrollState = rememberLazyListState()
                LaunchedEffect(pendingDetailItem) {
                    if (pendingDetailItem != null &&
                        scrollState.layoutInfo.visibleItemsInfo.none { it.index == pendingDetailItem }
                    ) {
                        scrollState.scrollToItem(pendingDetailItem)
                    }
                }
                LazyColumn(
                    state = scrollState,
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).testTag("chat_agent_detail_scroll"),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    content = content,
                )
            }
        }
    }
}

private class AgentDetailsPopupPosition(private val top: Int, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset = IntOffset(
        x = (anchorBounds.center.x - popupContentSize.width / 2)
            .coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
        y = (anchorBounds.top - gap - popupContentSize.height).coerceAtLeast(top),
    )
}

@Composable
private fun AgentParentDetails(phases: List<AgentDelegationProgress>) {
    for (phase in phases) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            AgentWorkHeader(
                title = stringResource(
                    if (phase.stage == AgentDelegationStage.PLANNING) R.string.chat_command_agent_stage_planning
                    else R.string.chat_command_agent_stage_synthesis,
                ),
                status = phase.status,
            )
            AgentWorkDetails(phase)
        }
    }
}

@Composable
private fun AgentWorkHeader(
    title: String,
    status: AgentDelegationStatus,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            modifier = Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            stringResource(status.labelResource),
            style = MaterialTheme.typography.labelMedium,
            color = if (status == AgentDelegationStatus.FAILED) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AgentWorkDetails(agent: AgentDelegationProgress) {
    val history = agent.activity
    val latestStep = agent.currentStep?.takeIf(String::isNotBlank)
    agent.assignment?.takeIf(String::isNotBlank)?.let {
        Text(stringResource(R.string.chat_command_agent_assignment, it), style = MaterialTheme.typography.bodyMedium)
    }
    latestStep?.takeUnless { it == history.lastOrNull() }?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
    if (history.isNotEmpty()) {
        Text(
            stringResource(R.string.chat_command_agent_activity),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.semantics { heading() },
        )
        for ((index, activity) in history.withIndex()) {
            val inProgress = index == history.lastIndex && latestStep == activity &&
                agent.status == AgentDelegationStatus.RUNNING
            val color = if (inProgress) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(4.dp).background(color, CircleShape))
                Text(activity, style = MaterialTheme.typography.bodySmall, color = color)
            }
        }
    }
    agent.detail?.takeIf(String::isNotBlank)?.let {
        MarkdownBlock(content = it, style = MaterialTheme.typography.bodyMedium)
    }
}

private val ChatAgentRunStatus.labelResource: Int
    get() = when (this) {
        ChatAgentRunStatus.PREPARING -> R.string.chat_command_agent_preparing
        ChatAgentRunStatus.RUNNING -> R.string.chat_command_agent_running
        ChatAgentRunStatus.COMPLETED -> R.string.chat_command_agent_completed
        ChatAgentRunStatus.FAILED -> R.string.chat_command_agent_failed
        ChatAgentRunStatus.CANCELLED -> R.string.chat_command_agent_cancelled
    }

private val AgentDelegationStatus.labelResource: Int
    get() = when (this) {
        AgentDelegationStatus.QUEUED -> R.string.chat_command_agent_queued
        AgentDelegationStatus.RUNNING -> R.string.chat_command_agent_running
        AgentDelegationStatus.COMPLETED -> R.string.chat_command_agent_completed
        AgentDelegationStatus.FAILED -> R.string.chat_command_agent_failed
        AgentDelegationStatus.CANCELLED -> R.string.chat_command_agent_cancelled
    }
