package com.constx.onvyra.data.datastore

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import com.constx.onvyra.data.datastore.migration.RemoveBuiltinWuzhaModeMigration
import com.constx.onvyra.data.model.Assistant
import com.constx.onvyra.data.model.BUILTIN_PROMPT_MODE_ID
import com.constx.onvyra.data.model.PromptInjection
import com.constx.onvyra.utils.JsonInstant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltinWuzhaModeMigrationTest {
    private val migration = RemoveBuiltinWuzhaModeMigration()

    @Test fun freshInstallDoesNotSeedTheRetiredMode() = runBlocking {
        val fresh = emptyPreferences()
        assertFalse(migration.shouldMigrate(fresh))
        assertEquals(fresh, migration.migrate(fresh))
        assertTrue(Assistant().modeInjectionIds.isEmpty())
        assertFalse(Settings().modeInjections.any { it.id == BUILTIN_PROMPT_MODE_ID })
    }

    @Test fun upgradeRemovesOnlyTheFixedIdAndItsBindings() = runBlocking {
        val customId = "637a0609-6f98-46e9-a779-2ad927c113ea"
        val previousModes = """[
            {"id":"${BUILTIN_PROMPT_MODE_ID.toString().uppercase()}","name":"Renamed legacy mode","content":"retired"},
            {"id":"$customId","name":"无闸","content":"custom","futureField":{"keep":true}}
        ]"""
        val before = mutablePreferencesOf(
            booleanPreferencesKey("builtin_wuzha_mode_locked_v2") to true,
            SettingsStore.MODE_INJECTIONS to previousModes,
            SettingsStore.ASSISTANTS to """[
                {"modeInjectionIds":["$customId","$BUILTIN_PROMPT_MODE_ID"],"futureField":[42]},
                {"name":"no binding"}
            ]""",
            SettingsStore.TITLE_PROMPT to "untouched",
        )
        assertTrue(migration.shouldMigrate(before))
        val result = migration.migrate(before)
        val modes = JsonInstant.parseToJsonElement(result[SettingsStore.MODE_INJECTIONS]!!).jsonArray
        assertEquals(JsonInstant.parseToJsonElement(previousModes).jsonArray[1], modes.single())
        val assistants = JsonInstant.parseToJsonElement(result[SettingsStore.ASSISTANTS]!!).jsonArray
        val expected = JsonInstant.parseToJsonElement("""[
            {"modeInjectionIds":["$customId"],"futureField":[42]},
            {"name":"no binding"}
        ]""")
        assertEquals(expected, assistants)
        assertEquals("untouched", result[SettingsStore.TITLE_PROMPT])
        assertFalse(migration.shouldMigrate(result))
        assertEquals(result, migration.migrate(result))
    }

    @Test fun unreadablePreferencesRemainUntouchedAndValidBindingsAreStillCleaned() = runBlocking {
        val original = mutablePreferencesOf(
            SettingsStore.MODE_INJECTIONS to "malformed",
            SettingsStore.ASSISTANTS to """[
                {"modeInjectionIds":false},
                {"modeInjectionIds":["$BUILTIN_PROMPT_MODE_ID"]}
            ]""",
        )
        val upgraded = migration.migrate(original)
        assertEquals("malformed", upgraded[SettingsStore.MODE_INJECTIONS])
        val assistants = JsonInstant.parseToJsonElement(upgraded[SettingsStore.ASSISTANTS]!!).jsonArray
        assertEquals("false", assistants[0].jsonObject["modeInjectionIds"].toString())
        assertEquals("[]", assistants[1].jsonObject["modeInjectionIds"].toString())
        assertFalse(migration.shouldMigrate(upgraded))
    }

    @Test fun restoringSettingsCannotBringBackTheRetiredId() {
        val custom = PromptInjection.ModeInjection(name = "无闸", content = "User content")
        val restored = Settings(
            modeInjections = listOf(custom.copy(id = BUILTIN_PROMPT_MODE_ID), custom),
            assistants = listOf(Assistant(modeInjectionIds = setOf(BUILTIN_PROMPT_MODE_ID, custom.id))),
        ).normalized()
        assertEquals(listOf(custom), restored.modeInjections)
        assertEquals(setOf(custom.id), restored.assistants.first().modeInjectionIds)
    }
}
