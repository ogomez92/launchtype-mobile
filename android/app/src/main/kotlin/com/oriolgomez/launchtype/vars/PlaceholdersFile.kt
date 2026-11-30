package com.oriolgomez.launchtype.vars

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/**
 * `snippets/placeholders.json`: the user's own `{"name": "text"}` placeholders.
 * Port of the desktop `placeholders.rs` (core) reading and `read` (services).
 * Read-only here; the file is written by the desktop app or by hand.
 */
object PlaceholdersFile {
    /** What the file is called, inside the snippets folder. */
    const val FILE_NAME = "placeholders.json"

    /** The file inside [snippetsDirectory]. */
    fun file(snippetsDirectory: File): File = File(snippetsDirectory, FILE_NAME)

    /** Read [file]. Missing, unreadable (e.g. a folder) or malformed: an
     * empty map, never an exception. */
    fun read(file: File): Map<String, String> {
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (error: Exception) {
            return emptyMap()
        }
        return fromJson(text)
    }

    /**
     * Parse the file's contents. Anything that is not a JSON object is an
     * empty map; a non-string value or a blank name is skipped while its
     * neighbours still load. Names are trimmed; two spellings of one name
     * (case-insensitively) keep the later one. The result iterates in name
     * order (folded), like the desktop's sorted set.
     */
    fun fromJson(text: String): Map<String, String> {
        val parsed = try {
            Json.parseToJsonElement(text)
        } catch (error: Exception) {
            return emptyMap()
        }
        val root = parsed as? JsonObject ?: return emptyMap()

        val entries = ArrayList<Pair<String, String>>()
        for ((name, value) in root) {
            val primitive = value as? JsonPrimitive ?: continue
            if (!primitive.isString) continue
            val trimmed = name.trim()
            if (trimmed.isEmpty()) continue
            val folded = fold(trimmed)
            entries.removeAll { fold(it.first) == folded }
            entries.add(trimmed to primitive.content)
        }
        val sorted = entries.sortedWith { a, b -> compareCodePoints(fold(a.first), fold(b.first)) }
        return LinkedHashMap<String, String>().apply { sorted.forEach { put(it.first, it.second) } }
    }

    private fun fold(name: String): String = name.trim().lowercase()

    /** Rust `String` ordering (by code point), not UTF-16 unit order. */
    private fun compareCodePoints(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a.codePointAt(i)
            val cb = b.codePointAt(j)
            if (ca != cb) return ca.compareTo(cb)
            i += Character.charCount(ca)
            j += Character.charCount(cb)
        }
        return (a.length - i).compareTo(b.length - j)
    }
}
