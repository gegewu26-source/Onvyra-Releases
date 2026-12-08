package com.constx.onvyra.ui.components.ai

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.constx.onvyra.R
import com.constx.onvyra.data.model.ChatCommand
import com.constx.onvyra.data.model.ChatCommandState
import com.constx.onvyra.data.model.ChatGoal
import com.constx.onvyra.data.model.ChatGoalStatus
import com.constx.onvyra.data.model.ChatPlan
import com.constx.onvyra.ui.components.richtext.MarkdownBlock
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01

@Composable
internal fun ChatCommandPanels(
    state: ChatCommandState,
    canApprovePlan: Boolean,
    onClearCommand: (ChatCommand) -> Unit,
    onPauseGoal: () -> Unit,
    onResumeGoal: () -> Unit,
    onEndGoal: () -> Unit,
    onApprovePlan: () -> Unit,
    onDismissPlan: () -> Unit,
    onAgentToolApproval: ((String, Boolean, String) -> Unit)? = null,
) {
    state.plan?.let { plan ->
        ChatPlanPanel(
            plan = plan,
            canApprove = canApprovePlan,
            onApprove = onApprovePlan,
            onDismiss = onDismissPlan,
        )
    }
    if (state.selected.isEmpty() && state.goal == null && !state.agentSessionActive) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ChatCommand.GOAL in state.selected) {
            PendingChatCommandButton(ChatCommand.GOAL, "chat_goal_indicator", onClearCommand)
        } else if (state.goal != null) {
            ChatGoalButton(
                goal = state.goal,
                onPause = onPauseGoal,
                onResume = onResumeGoal,
                onEnd = onEndGoal,
            )
        }

        if (state.agentSessionActive) {
            ChatAgentProgressButton(
                agents = state.agents,
                runStatus = state.agentRunStatus,
                runKey = state.agentRunKey,
                tools = state.agentTools,
                onToolApproval = onAgentToolApproval,
            )
        }
        if (ChatCommand.AGENT in state.selected) {
            PendingChatCommandButton(ChatCommand.AGENT, "chat_agent_selected", onClearCommand)
        }

        if (ChatCommand.PLAN in state.selected) {
            val label = stringResource(ChatCommand.PLAN.labelResource)
            InputChip(
                selected = true,
                onClick = { onClearCommand(ChatCommand.PLAN) },
                label = { Text(label) },
                leadingIcon = {
                    Icon(ChatCommand.PLAN.icon, contentDescription = null, modifier = Modifier.size(16.dp))
                },
                trailingIcon = {
                    Icon(
                        HugeIcons.Cancel01,
                        contentDescription = stringResource(R.string.chat_command_clear, label),
                        modifier = Modifier.size(16.dp),
                    )
                },
            )
        }
    }
}

@Composable
private fun PendingChatCommandButton(
    command: ChatCommand,
    testTag: String,
    onClearCommand: (ChatCommand) -> Unit,
) {
    ChatCommandIconButton(
        command = command,
        description = stringResource(R.string.chat_command_clear, stringResource(command.labelResource)),
        modifier = Modifier.testTag(testTag),
        onClick = { onClearCommand(command) },
    )
}

@Composable
private fun ChatCommandIconButton(
    command: ChatCommand,
    description: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val buttonModifier = modifier.minimumInteractiveComponentSize().size(28.dp)
    if (command == ChatCommand.AGENT) {
        IconButton(onClick = onClick, modifier = buttonModifier) {
            AgentAvatarArtwork(
                avatar = AgentAvatar.PARENT,
                modifier = Modifier.size(28.dp).semantics { contentDescription = description },
            )
        }
    } else {
        FilledTonalIconButton(onClick = onClick, modifier = buttonModifier) {
            Icon(command.icon, contentDescription = description, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun ChatGoalButton(
    goal: ChatGoal,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onEnd: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val status = stringResource(
        when (goal.status) {
            ChatGoalStatus.RUNNING -> R.string.chat_command_goal_running
            ChatGoalStatus.WAITING -> R.string.chat_command_goal_waiting
            ChatGoalStatus.PAUSED -> R.string.chat_command_goal_paused
            ChatGoalStatus.COMPLETED -> R.string.chat_command_goal_completed
        }
    )
    ChatCommandIconButton(
        command = ChatCommand.GOAL,
        description = stringResource(R.string.chat_command_goal_details),
        modifier = Modifier.testTag("chat_goal_indicator").semantics { stateDescription = status },
        onClick = { expanded = true },
    )
    if (expanded) {
        AlertDialog(
            onDismissRequest = { expanded = false },
            title = { Text(stringResource(R.string.chat_command_goal_details)) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 300.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Text(goal.title, style = MaterialTheme.typography.titleSmall)
                    Text(status, color = MaterialTheme.colorScheme.primary)
                    if (goal.detail.isNotBlank()) Text(goal.detail)
                }
            },
            confirmButton = {
                val (label, action) = when (goal.status) {
                    ChatGoalStatus.RUNNING, ChatGoalStatus.WAITING -> R.string.chat_command_goal_pause to onPause
                    ChatGoalStatus.PAUSED -> R.string.chat_command_goal_resume to onResume
                    ChatGoalStatus.COMPLETED -> R.string.chat_command_close to {}
                }
                TextButton(onClick = {
                    expanded = false
                    action()
                }) {
                    Text(stringResource(label))
                }
            },
            dismissButton = {
                val label = when (goal.status) {
                    ChatGoalStatus.COMPLETED -> R.string.chat_command_goal_remove
                    else -> R.string.chat_command_goal_end
                }
                TextButton(onClick = {
                    expanded = false
                    onEnd()
                }) {
                    Text(stringResource(label))
                }
            },
        )
    }
}

@Composable
private fun ChatPlanPanel(
    plan: ChatPlan,
    canApprove: Boolean,
    onApprove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val hasPlan = !plan.generating && plan.text.isNotBlank()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("chat_plan_review"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    ChatCommand.PLAN.icon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    stringResource(
                        when {
                            plan.generating -> R.string.chat_command_plan_generating
                            hasPlan -> R.string.chat_command_plan_review
                            else -> R.string.chat_command_plan
                        }
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (hasPlan) {
                    TextButton(onClick = { expanded = true }) {
                        Text(stringResource(R.string.chat_command_plan_details))
                    }
                }
            }
            if (plan.generating) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_command_plan_exit)) }
                if (hasPlan) {
                    TextButton(
                        onClick = onApprove,
                        enabled = canApprove,
                        modifier = Modifier.testTag("chat_plan_approve"),
                    ) {
                        Text(stringResource(R.string.chat_command_plan_start))
                    }
                }
            }
        }
    }
    if (expanded && hasPlan) {
        AlertDialog(
            onDismissRequest = { expanded = false },
            title = { Text(stringResource(R.string.chat_command_plan_review)) },
            text = {
                MarkdownBlock(
                    content = plan.text,
                    modifier = Modifier
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        expanded = false
                        onApprove()
                    },
                    enabled = canApprove,
                ) { Text(stringResource(R.string.chat_command_plan_start)) }
            },
            dismissButton = {
                TextButton(onClick = { expanded = false }) { Text(stringResource(R.string.chat_command_close)) }
            },
        )
    }
}
