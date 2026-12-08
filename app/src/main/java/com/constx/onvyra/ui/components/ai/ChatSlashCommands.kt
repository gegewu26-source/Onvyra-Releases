package com.constx.onvyra.ui.components.ai

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.constx.onvyra.R
import com.constx.onvyra.data.model.ChatCommand
import com.constx.onvyra.ui.hooks.ChatInputState
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.CheckList
import me.rerere.hugeicons.stroke.Target01
import me.rerere.hugeicons.stroke.UserGroup

internal val ChatCommand.token: String
    get() = "/${name.lowercase()}"

private val ChatCommand.shortcut: String
    get() = when (this) {
        ChatCommand.GOAL -> "/1"
        ChatCommand.AGENT -> "/2"
        ChatCommand.PLAN -> "/3"
    }

internal val ChatCommand.icon: ImageVector
    get() = when (this) {
        ChatCommand.GOAL -> HugeIcons.Target01
        ChatCommand.AGENT -> HugeIcons.UserGroup
        ChatCommand.PLAN -> HugeIcons.CheckList
    }

internal val ChatCommand.labelResource: Int
    get() = when (this) {
        ChatCommand.GOAL -> R.string.chat_command_goal
        ChatCommand.AGENT -> R.string.chat_command_agent
        ChatCommand.PLAN -> R.string.chat_command_plan
    }

internal data class ChatSlashMenu(
    val tokenEnd: Int,
    val commands: List<ChatCommand>,
)

internal fun chatSlashMenu(text: CharSequence, selection: TextRange): ChatSlashMenu? {
    val tokenEnd = chatSlashTokenEnd(text) ?: return null
    if (selection.start != selection.end || selection.end !in 1..tokenEnd) return null
    val prefix = text.subSequence(0, selection.end).toString()
    val commands = ChatCommand.entries.filter { it.token.startsWith(prefix, ignoreCase = true) }
    return if (commands.isEmpty()) null else ChatSlashMenu(tokenEnd, commands)
}

internal data class SubmittedChatSlashCommand(
    val command: ChatCommand,
    val tokenEnd: Int,
)

internal fun typedChatSlashShortcut(text: CharSequence, selection: TextRange): SubmittedChatSlashCommand? =
    if (selection == TextRange(2)) numericChatSlashCommand(text) else null

internal fun submittedChatSlashCommand(text: CharSequence): SubmittedChatSlashCommand? {
    numericChatSlashCommand(text)?.let { return it }
    val tokenEnd = chatSlashTokenEnd(text) ?: return null
    val token = text.subSequence(0, tokenEnd).toString()
    val command = ChatCommand.entries.firstOrNull { it.token.equals(token, ignoreCase = true) } ?: return null
    return SubmittedChatSlashCommand(command, tokenEnd)
}

private fun numericChatSlashCommand(text: CharSequence): SubmittedChatSlashCommand? {
    if (text.length < 2 || text.first() != '/' || (text.length > 2 && !text[2].isWhitespace())) return null
    val shortcut = text.subSequence(0, 2).toString()
    val command = ChatCommand.entries.firstOrNull { it.shortcut == shortcut } ?: return null
    return SubmittedChatSlashCommand(command, 2)
}

private fun chatSlashTokenEnd(text: CharSequence): Int? {
    if (text.firstOrNull() != '/') return null
    val separator = text.indexOfFirst { it.isWhitespace() }
    val tokenEnd = if (separator >= 0) separator else text.length
    if (!(1 until tokenEnd).all { text[it] in 'a'..'z' || text[it] in 'A'..'Z' }) return null
    return tokenEnd
}

internal fun ChatInputState.consumeChatSlashToken(tokenEnd: Int) {
    textContent.edit {
        replace(0, tokenEnd, "")
        selection = TextRange(0)
    }
}

internal class ChatSlashPopupPosition(private val top: Int, private val gap: Int) : PopupPositionProvider {
    fun heightAbove(anchorTop: Int): Int = (anchorTop - top - gap).coerceAtLeast(0)

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val start = when (layoutDirection) {
            LayoutDirection.Ltr -> anchorBounds.left
            LayoutDirection.Rtl -> anchorBounds.right - popupContentSize.width
        }
        return IntOffset(
            x = start.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y = (anchorBounds.top - gap - popupContentSize.height).coerceAtLeast(top),
        )
    }
}

@Composable
internal fun ChatSlashCommandPopup(
    anchorSize: IntSize,
    anchorTop: Int,
    menu: ChatSlashMenu,
    agentAvailable: Boolean,
    onDismiss: () -> Unit,
    onSelect: (ChatCommand) -> Unit,
) {
    val density = LocalDensity.current
    val inset = WindowInsets.safeDrawing.getTop(density)
    val gap = with(density) { 5.dp.roundToPx() }
    val position = remember(inset, gap) { ChatSlashPopupPosition(inset, gap) }
    val space = position.heightAbove(anchorTop)
    if (anchorSize.width <= 0 || space <= 0) return

    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = false, dismissOnBackPress = false),
    ) {
        ChatSlashCommandMenu(
            menu = menu,
            agentAvailable = agentAvailable,
            onSelect = onSelect,
            modifier = with(density) {
                Modifier
                    .width(anchorSize.width.toDp())
                    .heightIn(max = minOf(space.toDp(), 128.dp))
            },
        )
    }
}

@Composable
private fun ChatSlashCommandMenu(
    menu: ChatSlashMenu,
    agentAvailable: Boolean,
    onSelect: (ChatCommand) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.testTag("chat_slash_commands"),
        shape = MaterialTheme.shapes.medium,
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.75f)),
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
    ) {
        LazyColumn(contentPadding = PaddingValues(vertical = 2.dp)) {
            items(menu.commands, key = { it.name }) { command ->
                val enabled = command != ChatCommand.AGENT || agentAvailable
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_slash_command_${command.name.lowercase()}")
                        .clickable(enabled = enabled, role = Role.Button) { onSelect(command) }
                        .heightIn(min = 38.dp)
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = command.icon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = colors.onSurfaceVariant,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(command.labelResource),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (enabled) colors.onSurface else colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!enabled) {
                            Text(
                                text = stringResource(R.string.chat_command_agent_unavailable),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        text = command.shortcut,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
