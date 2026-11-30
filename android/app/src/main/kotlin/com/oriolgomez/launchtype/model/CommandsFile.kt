package com.oriolgomez.launchtype.model

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * The whole of a commands JSON file (`commands.json`, `work.json`, ...):
 * the command list plus the lifetime `total_runs` counter, with any
 * unknown top-level keys preserved.
 */
data class CommandsFile(
    val commands: List<Command> = emptyList(),
    val totalRuns: Long? = null,
    val extra: Map<String, JsonElement> = emptyMap(),
) {
    /** Bump a command's run count and the lifetime total. The total counts
     * even when the id is unknown, matching the desktop app. */
    fun recordRun(id: String): CommandsFile = copy(
        commands = commands.map { command ->
            if (command.id == id) command.copy(runCount = (command.runCount ?: 0) + 1) else command
        },
        totalRuns = (totalRuns ?: 0) + 1,
    )

    /** Replace the command with the same id, or append when the id is new. */
    fun upsert(command: Command): CommandsFile {
        val index = commands.indexOfFirst { it.id == command.id }
        return if (index >= 0) {
            copy(commands = commands.toMutableList().also { it[index] = command })
        } else {
            copy(commands = commands + command)
        }
    }

    fun remove(id: String): CommandsFile = copy(commands = commands.filterNot { it.id == id })

    fun toJson(): JsonObject {
        val fields = LinkedHashMap<String, JsonElement>()
        fields["commands"] = JsonArray(commands.map { it.toJson() })
        totalRuns?.let { fields["total_runs"] = JsonPrimitive(it) }
        for ((key, value) in extra) {
            fields[key] = value
        }
        return JsonObject(fields)
    }

    fun encode(): String = Json.encodeToString(JsonObject.serializer(), toJson())

    companion object {
        private val knownKeys = setOf("commands", "total_runs")

        fun fromJson(json: JsonObject): CommandsFile {
            val commands = (json["commands"] as? JsonArray)?.map { element ->
                Command.fromJson(element as? JsonObject ?: throw SerializationException("command is not an object"))
            } ?: emptyList()
            val totalRuns = json["total_runs"]?.let { element ->
                element.jsonPrimitive.longOrNull ?: throw SerializationException("total_runs is not a number")
            }
            return CommandsFile(commands, totalRuns, json.filterKeys { it !in knownKeys })
        }

        fun decode(text: String): CommandsFile = fromJson(Json.parseToJsonElement(text).jsonObject)
    }
}
