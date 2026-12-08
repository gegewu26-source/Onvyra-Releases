package com.constx.onvyra.ui.components.ai

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.constx.onvyra.data.model.ChatCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatSlashCommandsTest {
    @Test
    fun popupStaysAboveInputWhenKeyboardIsOpen() {
        val position = ChatSlashPopupPosition(top = 24, gap = 5)
        val anchor = IntRect(12, 420, 348, 472)
        val card = IntSize(336, 145)

        assertEquals(
            IntOffset(12, 270),
            position.calculatePosition(anchor, IntSize(360, 540), LayoutDirection.Ltr, card),
        )
    }

    @Test
    fun popupHeightUsesAvailableSpaceAndAlignsToStartInRtl() {
        val position = ChatSlashPopupPosition(top = 24, gap = 5)
        val anchor = IntRect(12, 113, 348, 165)
        val height = position.heightAbove(anchor.top)

        assertEquals(84, height)
        assertEquals(0, position.heightAbove(24))
        assertEquals(
            IntOffset(148, 24),
            position.calculatePosition(anchor, IntSize(360, 230), LayoutDirection.Rtl, IntSize(200, height)),
        )
    }

    @Test
    fun initialSlashShowsAllCommandsAndPrefixFiltersThem() {
        assertEquals(ChatCommand.entries, chatSlashMenu("/", TextRange(1))?.commands)
        assertEquals(listOf(ChatCommand.PLAN), chatSlashMenu("/P", TextRange(2))?.commands)
    }

    @Test
    fun selectionTargetsOnlyTheFirstTokenAndIgnoresTheMessageBody() {
        val input = "/goal keep this draft"
        val menu = chatSlashMenu(input, TextRange(5))
        assertEquals(listOf(ChatCommand.GOAL), menu?.commands)
        assertEquals(" keep this draft", input.substring(requireNotNull(menu).tokenEnd))
        assertNull(chatSlashMenu(input, TextRange(input.length)))
        assertNull(chatSlashMenu(input, TextRange(0, 5)))
    }

    @Test
    fun exactCommandsCanBeSubmittedWithOrWithoutABody() {
        assertEquals(SubmittedChatSlashCommand(ChatCommand.GOAL, 5), submittedChatSlashCommand("/goal"))
        assertEquals(SubmittedChatSlashCommand(ChatCommand.AGENT, 6), submittedChatSlashCommand("/agent review"))
        assertEquals(SubmittedChatSlashCommand(ChatCommand.PLAN, 5), submittedChatSlashCommand("/PLAN\nreview"))
        assertNull(submittedChatSlashCommand("/pl"))
    }

    @Test
    fun numericShortcutsSelectInMenuOrderAsSoonAsTheDigitIsTyped() {
        val commands = requireNotNull(chatSlashMenu("/", TextRange(1))).commands
        commands.forEachIndexed { index, command ->
            val token = "/${index + 1}"
            val expected = SubmittedChatSlashCommand(command, 2)
            assertEquals(expected, typedChatSlashShortcut(token, TextRange(2)))
            assertEquals(expected, typedChatSlashShortcut("$token keep this draft", TextRange(2)))
            assertEquals(expected, submittedChatSlashCommand("$token keep this draft"))
        }
    }

    @Test
    fun numericShortcutsRequireACompleteFirstTokenAndTheTypingPosition() {
        for (text in listOf("/0", "/4", "/12", "/2/source", "/2.txt", "https://example.com/2", "open /2")) {
            assertNull(typedChatSlashShortcut(text, TextRange(2)))
            assertNull(submittedChatSlashCommand(text))
        }
        assertNull(typedChatSlashShortcut("/2 draft", TextRange(8)))
        assertNull(typedChatSlashShortcut("/2", TextRange(0, 2)))
    }

    @Test
    fun pathsAndSlashesInNormalTextRemainOrdinaryDrafts() {
        for (text in listOf("/goal.md", "/agent/log", "//plan", "https://foo.example/goal", "open /plan")) {
            assertNull(chatSlashMenu(text, TextRange(text.length)))
            assertNull(submittedChatSlashCommand(text))
        }
    }
}
