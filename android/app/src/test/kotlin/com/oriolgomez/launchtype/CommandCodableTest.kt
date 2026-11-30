package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.model.Command
import com.oriolgomez.launchtype.model.CommandsFile
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CommandCodableTest {
    @Test
    fun unknownKeysSurviveRoundTrip() {
        val json = """
            {"commands": [{"path": "{{firefox}}", "name": "jitsi radio",
            "args": "https://meet.gomsen.com/radio", "shortcut": "jr",
            "id": "6bb2507a", "type": "command", "custom": {"nested": [1, 2]}}],
            "total_runs": 1446, "future_key": true}
        """.trimIndent()
        val decoded = CommandsFile.decode(json)
        assertEquals(1, decoded.commands.size)
        assertEquals(JsonPrimitive("command"), decoded.commands[0].extra["type"])
        assertEquals(1446L, decoded.totalRuns)
        assertEquals(JsonPrimitive(true), decoded.extra["future_key"])

        val again = CommandsFile.decode(decoded.encode())
        assertEquals(decoded, again)
    }

    @Test
    fun legacyRecordWithoutOptionalsDecodes() {
        val decoded = CommandsFile.decode("""{"commands": [{"path": "x", "name": "n", "id": "abc"}]}""")
        assertNull(decoded.commands[0].args)
        assertNull(decoded.commands[0].shortcut)
        assertNull(decoded.commands[0].runCount)
        assertNull(decoded.totalRuns)
    }

    @Test
    fun recordRunBumpsCommandAndTotal() {
        var file = CommandsFile(commands = listOf(Command(path = "p", name = "n", id = "one")))
        file = file.recordRun("one")
        assertEquals(1L, file.commands[0].runCount)
        assertEquals(1L, file.totalRuns)
        // The lifetime total counts even for an unknown id, like the desktop.
        file = file.recordRun("missing")
        assertEquals(2L, file.totalRuns)
    }

    @Test
    fun theSeedCommandsFileDecodesAndKeepsItsExtraKeys() {
        val text = java.io.File("seed/commands.json").readText()
        val decoded = CommandsFile.decode(text)
        assert(decoded.commands.isNotEmpty())
        val first = decoded.commands.first()
        assertEquals("alter aeon sets", first.name)
        assertEquals(JsonPrimitive("command"), first.extra["type"])
        // Everything the desktop wrote comes back out.
        val again = CommandsFile.decode(decoded.encode())
        assertEquals(decoded, again)
    }
}
