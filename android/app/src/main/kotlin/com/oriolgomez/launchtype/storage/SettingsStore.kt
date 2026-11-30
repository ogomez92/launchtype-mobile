package com.oriolgomez.launchtype.storage

import com.oriolgomez.launchtype.model.AppSettings
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File

/**
 * `settings.json`, shared with the desktop app and travelling in through
 * backups. Read once at startup; written only through [update], which
 * patches the keys it is given into the file as it stands, so every key the
 * desktop keeps (and this app never reads) survives a save here.
 */
object SettingsStore {
    private const val FILE_NAME = "settings.json"

    private val pretty = Json { prettyPrint = true }

    fun load(documents: File): AppSettings {
        val file = File(documents, FILE_NAME)
        return try {
            AppSettings.decode(file.readText(Charsets.UTF_8))
        } catch (error: Exception) {
            AppSettings()
        }
    }

    /** Set string [values] in `settings.json`, keeping everything else in the
     * file, and return the settings as they now read. A missing or corrupt
     * file starts from an empty object: there is nothing in it to keep. */
    fun update(documents: File, values: Map<String, String>): AppSettings {
        val file = File(documents, FILE_NAME)
        val current: JsonObject = try {
            Json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject
        } catch (error: Exception) {
            JsonObject(emptyMap())
        }
        val merged = LinkedHashMap<String, JsonElement>(current)
        for ((key, value) in values) {
            merged[key] = JsonPrimitive(value)
        }
        val updated = JsonObject(merged)
        AtomicFiles.write(file, pretty.encodeToString(JsonObject.serializer(), updated))
        return AppSettings.fromJson(updated)
    }
}
