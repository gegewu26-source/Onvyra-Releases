package com.constx.onvyra.data.datastore.migration

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import com.constx.onvyra.data.datastore.SettingsStore
import com.constx.onvyra.data.model.BUILTIN_PROMPT_MODE_ID
import com.constx.onvyra.utils.JsonInstant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.uuid.Uuid

/** Remove only the retired built-in mode and its saved assistant bindings. */
internal class RemoveBuiltinWuzhaModeMigration : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        cleanedModes(currentData[SettingsStore.MODE_INJECTIONS]) != null ||
            cleanedAssistants(currentData[SettingsStore.ASSISTANTS]) != null

    override suspend fun migrate(currentData: Preferences): Preferences {
        val modes = cleanedModes(currentData[SettingsStore.MODE_INJECTIONS])
        val assistants = cleanedAssistants(currentData[SettingsStore.ASSISTANTS])
        if (modes == null && assistants == null) return currentData
        return currentData.toMutablePreferences().apply {
            if (modes != null) set(SettingsStore.MODE_INJECTIONS, modes)
            if (assistants != null) set(SettingsStore.ASSISTANTS, assistants)
        }.toPreferences()
    }

    override suspend fun cleanUp() = Unit

    private fun cleanedModes(raw: String?): String? = cleanArray(raw) { modes ->
        modes.filterNot { isRetiredId((it as? JsonObject)?.get("id")) }
    }

    private fun cleanedAssistants(raw: String?): String? = cleanArray(raw) { assistants ->
        assistants.map { entry ->
            val assistant = entry as? JsonObject ?: return@map entry
            val selected = assistant["modeInjectionIds"] as? JsonArray ?: return@map assistant
            val updated = selected.filterNot(::isRetiredId)
            if (updated.size == selected.size) assistant
            else JsonObject(assistant + ("modeInjectionIds" to JsonArray(updated)))
        }
    }

    private fun cleanArray(raw: String?, clean: (JsonArray) -> List<JsonElement>): String? {
        if (raw == null) return null
        val list = runCatching { JsonInstant.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return null
        val updated = JsonArray(clean(list))
        return updated.takeUnless { it == list }?.toString()
    }

    private fun isRetiredId(element: JsonElement?): Boolean {
        val value = (element as? JsonPrimitive)?.contentOrNull ?: return false
        return runCatching { Uuid.parse(value) }.getOrNull() == BUILTIN_PROMPT_MODE_ID
    }
}
