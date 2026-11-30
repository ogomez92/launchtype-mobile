package com.oriolgomez.launchtype.model

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * One entry of `commands.json`, byte-compatible with the desktop app's
 * schema. Unknown keys survive in [extra] so the file can round-trip
 * between this port and the desktop app without loss.
 */
data class Command(
    val path: String,
    val name: String,
    val args: String? = null,
    val shortcut: String? = null,
    val id: String,
    val runAsAdmin: Boolean? = null,
    val runCount: Long? = null,
    val extra: Map<String, JsonElement> = emptyMap(),
) {
    fun toJson(): JsonObject {
        val fields = LinkedHashMap<String, JsonElement>()
        fields["path"] = JsonPrimitive(path)
        fields["name"] = JsonPrimitive(name)
        args?.let { fields["args"] = JsonPrimitive(it) }
        shortcut?.let { fields["shortcut"] = JsonPrimitive(it) }
        fields["id"] = JsonPrimitive(id)
        runAsAdmin?.let { fields["run_as_admin"] = JsonPrimitive(it) }
        runCount?.let { fields["run_count"] = JsonPrimitive(it) }
        for ((key, value) in extra) {
            fields[key] = value
        }
        return JsonObject(fields)
    }

    companion object {
        private val knownKeys = setOf("path", "name", "args", "shortcut", "id", "run_as_admin", "run_count")

        fun fromJson(json: JsonObject): Command = Command(
            path = json.requiredString("path"),
            name = json.requiredString("name"),
            args = json.optionalString("args"),
            shortcut = json.optionalString("shortcut"),
            id = json.requiredString("id"),
            runAsAdmin = json["run_as_admin"]?.let { element ->
                element.jsonPrimitive.booleanOrNull ?: throw SerializationException("run_as_admin is not a boolean")
            },
            runCount = json["run_count"]?.let { element ->
                element.jsonPrimitive.longOrNull ?: throw SerializationException("run_count is not a number")
            },
            extra = json.filterKeys { it !in knownKeys },
        )
    }
}

/** A string field that must be present; a missing or non-string value is a
 * decoding failure, as it is for Codable. */
internal fun JsonObject.requiredString(key: String): String =
    optionalString(key) ?: throw SerializationException("$key is missing")

/** A string field that may be absent. JSON null reads as absent. */
internal fun JsonObject.optionalString(key: String): String? {
    val element = this[key] ?: return null
    val primitive = element as? JsonPrimitive ?: throw SerializationException("$key is not a string")
    if (primitive is kotlinx.serialization.json.JsonNull) {
        return null
    }
    if (!primitive.isString) {
        throw SerializationException("$key is not a string")
    }
    return primitive.content
}
