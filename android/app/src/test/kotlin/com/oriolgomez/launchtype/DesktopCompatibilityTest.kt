package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.model.AppSettings
import com.oriolgomez.launchtype.model.TimerDef
import com.oriolgomez.launchtype.services.SoundFiles
import com.oriolgomez.launchtype.storage.AtomicJson
import com.oriolgomez.launchtype.storage.DataArchive
import com.oriolgomez.launchtype.storage.SettingsStore
import com.oriolgomez.launchtype.storage.TimerEngine
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the desktop app writes today has to come in, and go back out,
 * intact: stopwatches, sounds in folders, the extra JSON files it keeps,
 * and the settings keys this app never reads. */
class DesktopCompatibilityTest {
    private val roots = ArrayList<File>()

    @After
    fun cleanUp() {
        roots.forEach { it.deleteRecursively() }
    }

    private fun temp(name: String): File = Files.createTempDirectory(name).toFile().also { roots.add(it) }

    private val timersJson = """[
        {"id": "a", "type": "timer", "title": "tea", "description": "", "minutes": 5, "repeating": false, "sound": "timers/premium-badge-reveal.wav"},
        {"id": "b", "type": "stopwatch", "title": "talk", "description": "", "every": 1, "unit": "minute", "sound": "stopwatch/mini-gong.wav"}
    ]"""

    @Test
    fun stopwatchesDecodeAndSaveInTheDesktopShape() {
        val defs = AtomicJson.json.decodeFromString(ListSerializer(TimerDef.serializer()), timersJson)
        assertEquals(2, defs.size)
        assertTrue(defs[1].isStopwatch)
        assertEquals(60_000L, defs[1].periodMillis)
        assertTrue(defs.all { it.isWellFormed })

        val written = Json.parseToJsonElement(AtomicJson.json.encodeToString(ListSerializer(TimerDef.serializer()), defs))
        val stopwatch = (written as kotlinx.serialization.json.JsonArray)[1].jsonObject
        assertEquals("stopwatch", stopwatch["type"]!!.jsonPrimitive.content)
        assertFalse("minutes" in stopwatch)
        assertFalse("repeating" in stopwatch)
        val countdown = written[0].jsonObject
        assertFalse("every" in countdown)
        assertFalse("unit" in countdown)
    }

    @Test
    fun stopwatchesKeepToWholeIntervals() {
        val talk = TimerDef.stopwatch(id = "s", title = "talk", every = 1, unit = TimerDef.UNIT_MINUTE)
        val engine = TimerEngine(listOf(talk), 0)
        assertFalse(engine.isActive("s"), "a stopwatch does not start by itself")
        assertEquals(true, engine.toggle("s", 0))
        assertEquals(listOf(talk), engine.due(60_500))
        // Late by half a second, but the next mark is still at two minutes.
        assertEquals(59_500L, engine.remainingMillis("s", 60_500))
        assertEquals(60L, engine.elapsedSeconds("s", 60_500))
        assertTrue(engine.itemLabel(talk, 60_500).startsWith("talk - stopwatch, sounds every 1 min (running, 1:00 elapsed"))
        assertEquals(false, engine.toggle("s", 61_000))
        assertNull(engine.elapsedSeconds("s", 61_000))
        assertEquals("talk: 1 hour, 5 minutes", TimerEngine.tickMessage("talk", 3_900))
    }

    @Test
    fun soundsAreFoundInTheirFolders() {
        val sounds = temp("Sounds")
        File(sounds, "timers").mkdirs()
        File(sounds, "timers/bell.wav").writeText("x")
        File(sounds, "timer.wav").writeText("x")
        assertEquals(File(sounds, "timers/bell.wav"), SoundFiles.resolve(sounds, "timers/bell.wav"))
        assertEquals(File(sounds, "timers/bell.wav"), SoundFiles.resolve(sounds, "bell.wav"))
        assertEquals(File(sounds, "timer.wav"), SoundFiles.resolve(sounds, "alarms/timer.wav"))
        assertNull(SoundFiles.resolve(sounds, "../timer.wav"))
        assertNull(SoundFiles.resolve(sounds, "missing.wav"))
        assertEquals(listOf("timers/bell.wav"), SoundFiles.catalog(sounds, "timers"))
    }

    @Test
    fun settingsUpdateKeepsEveryOtherKey() {
        val documents = temp("Settings")
        File(documents, "settings.json").writeText(
            """{"enable_sounds": true, "ssh_host": "example.org", "ssh_port": 22, "date_format": "eu", "google_calendar_url": ""}""",
        )
        val updated = SettingsStore.update(
            documents,
            mapOf(AppSettings.KEY_GOOGLE_CALENDAR_URL to "https://script.google.com/x", AppSettings.KEY_GOOGLE_CALENDAR_TOKEN to "t"),
        )
        assertTrue(updated.googleCalendarConfigured)
        assertTrue(updated.dayFirst)
        val written = Json.parseToJsonElement(File(documents, "settings.json").readText()).jsonObject
        assertEquals("example.org", written["ssh_host"]!!.jsonPrimitive.content)
        assertEquals("22", written["ssh_port"]!!.jsonPrimitive.content)
        assertEquals("t", written["google_calendar_token"]!!.jsonPrimitive.content)
        assertEquals(updated, SettingsStore.load(documents))
    }

    /** A backup zipped straight from a desktop install, with everything the
     * desktop keeps there nowadays. */
    @Test
    fun aCurrentDesktopFolderImports() {
        val archive = File(temp("Desktop"), "launchtype.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            put("launchtype/commands.json", """{"commands": [{"path": "{{chrome}}", "name": "g", "args": "https://www.google.com/search?q={{query}}", "id": "1"}]}""")
            put("launchtype/settings.json", """{"google_calendar_url": "https://script.google.com/macros/s/x/exec", "google_calendar_token": "abc", "date_format": "us"}""")
            put("launchtype/timers.json", timersJson)
            put("launchtype/alarms.json", "[]")
            put("launchtype/app_shortcuts.json", """{"notepad": "n"}""")
            put("launchtype/steam_shortcuts.json", """{"123": "hl"}""")
            put("launchtype/clipboard_history.json", """["one", "two"]""")
            put("launchtype/realtime_history.json", """{"items": []}""")
            put("launchtype/snippets/placeholders.json", """{"email": "me@example.org"}""")
            put("launchtype/snippets/sig.txt", "{{email}}")
            put("launchtype/sounds/timers/premium-badge-reveal.wav", "RIFF")
            put("launchtype/ssh_known_hosts", "host key")
        }
        val documents = temp("Documents")
        val summary = DataArchive.importZip(documents, archive)
        assertEquals(1, summary.commandFiles)
        assertEquals(2, summary.timers)
        assertEquals(1, summary.snippets, "placeholders.json is not a snippet")
        assertTrue(File(documents, "snippets/placeholders.json").isFile)
        assertTrue(File(documents, "sounds/timers/premium-badge-reveal.wav").isFile)
        assertFalse(File(documents, "app_shortcuts.json").exists())
        assertFalse(File(documents, "clipboard_history.json").exists())
        assertTrue(SettingsStore.load(documents).googleCalendarConfigured)
    }
}
