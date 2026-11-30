package com.oriolgomez.launchtype.storage

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * JSON load/save with the desktop app's tolerance: a missing or corrupt file
 * decodes to the caller's default instead of failing, and writes are atomic
 * so a crash never leaves a half-written data file.
 */
object AtomicJson {
    /** Standard output; the desktop's Python-style byte formatting is not
     * replicated, only losslessness matters, and the desktop app parses
     * standard JSON fine. Defaults are written out so a file always carries
     * every field, and nulls are left out as the desktop's `Option` expects. */
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun <T> load(serializer: KSerializer<T>, file: File, fallback: T): T {
        val text = try {
            if (!file.isFile) return fallback
            file.readText(Charsets.UTF_8)
        } catch (error: Exception) {
            return fallback
        }
        return try {
            json.decodeFromString(serializer, text)
        } catch (error: Exception) {
            fallback
        }
    }

    fun <T> save(serializer: KSerializer<T>, value: T, file: File) {
        try {
            AtomicFiles.write(file, json.encodeToString(serializer, value))
        } catch (error: Exception) {
            // A failed save is silent, as it is on the desktop; the in-memory
            // state stays correct and the next save tries again.
        }
    }
}
