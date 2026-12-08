package com.constx.onvyra.data.datastore

import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import com.constx.onvyra.data.ai.transformers.transformMessages
import com.constx.onvyra.data.datastore.migration.CharacterPromptModesMigration
import com.constx.onvyra.data.model.Assistant
import com.constx.onvyra.data.model.PromptInjection
import com.constx.onvyra.data.model.isBuiltinMode
import com.constx.onvyra.utils.JsonInstant
import kotlinx.coroutines.runBlocking
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterPromptModesMigrationTest {
    private val migration = CharacterPromptModesMigration()

    @Test fun freshDefaultsAddBothEditableModesWithoutSelectingThem() = runBlocking {
        val seeded = migration.migrate(emptyPreferences())
        assertFalse(migration.shouldMigrate(seeded))
        val modes = Settings().modeInjections.takeLast(2)
        assertEquals(listOf("林夏（女）", "林安（男）"), modes.map { it.name })
        assertTrue(modes.none { it.isBuiltinMode })
        assertTrue(Settings().assistants.all { it.modeInjectionIds.isEmpty() })
    }

    @Test fun upgradePreservesEditsAndDoesNotReseedDeletedModes() = runBlocking {
        val (linXia, linAn) = DEFAULT_CHARACTER_MODES
        val edited = linXia.copy(name = "我的林夏", content = "我的设定")
        val custom = PromptInjection.ModeInjection(name = "自定义", content = "原内容")
        val before = preferencesOf(SettingsStore.MODE_INJECTIONS to JsonInstant.encodeToString(listOf(custom, edited)))
        val upgraded = migration.migrate(before)
        val storedModes = JsonInstant.decodeFromString<List<PromptInjection.ModeInjection>>(
            upgraded[SettingsStore.MODE_INJECTIONS]!!,
        )
        assertEquals(listOf(custom, edited, linAn), storedModes)
        val afterDelete = upgraded.toMutablePreferences().apply {
            set(SettingsStore.MODE_INJECTIONS, "[]")
        }.toPreferences()
        assertFalse(migration.shouldMigrate(afterDelete))
        assertEquals(afterDelete, migration.migrate(afterDelete))
    }

    @Test fun selectedCharacterIsAppendedOnlyToTheSystemMessage() {
        val (linXia, _) = DEFAULT_CHARACTER_MODES
        val messages = listOf(UIMessage.system("原系统提示"), UIMessage.user("你好"))
        val result = transformMessages(
            messages = messages,
            assistant = Assistant(modeInjectionIds = setOf(linXia.id)),
            modeInjections = DEFAULT_MODE_INJECTIONS,
            lorebooks = emptyList(),
            systemModeCompatibility = true,
        )
        assertEquals(listOf(MessageRole.SYSTEM, MessageRole.USER), result.map { it.role })
        assertEquals("原系统提示\n${linXia.content}", result.first().toText())
        assertEquals(messages.last(), result.last())
    }
}
