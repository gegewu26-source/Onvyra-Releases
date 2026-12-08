package com.constx.onvyra.data.datastore.migration

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import com.constx.onvyra.data.datastore.DEFAULT_CHARACTER_MODES
import com.constx.onvyra.data.datastore.SettingsStore
import com.constx.onvyra.utils.JsonInstant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlin.uuid.Uuid

/** Seed editable character modes once, preserving later edits and deletions. */
internal class CharacterPromptModesMigration : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        currentData[SEEDED] != true

    override suspend fun migrate(currentData: Preferences): Preferences {
        if (!shouldMigrate(currentData)) return currentData
        val raw = currentData[SettingsStore.MODE_INJECTIONS]
        val existing = raw?.let {
            runCatching { JsonInstant.parseToJsonElement(it) as? JsonArray }.getOrNull()
                ?: return currentData
        }
        return currentData.toMutablePreferences().apply {
            // With no saved list, Settings already supplies the default entries.
            if (existing != null) {
                val ids = existing.mapNotNull { entry ->
                    val id = ((entry as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull
                        ?: return@mapNotNull null
                    runCatching { Uuid.parse(id) }.getOrNull()
                }.toSet()
                val additions = DEFAULT_CHARACTER_MODES
                    .filterNot { it.id in ids }
                    .map { JsonInstant.encodeToJsonElement(it) }
                if (additions.isNotEmpty()) {
                    set(SettingsStore.MODE_INJECTIONS, JsonArray(existing + additions).toString())
                }
            }
            set(SEEDED, true)
        }.toPreferences()
    }

    override suspend fun cleanUp() = Unit

    private companion object {
        val SEEDED = booleanPreferencesKey("character_prompt_modes_seeded")
    }
}
