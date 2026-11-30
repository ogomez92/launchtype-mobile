package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.model.AlarmDef
import com.oriolgomez.launchtype.model.CommandsFile
import com.oriolgomez.launchtype.model.TimerDef
import com.oriolgomez.launchtype.storage.AtomicJson
import com.oriolgomez.launchtype.storage.SeedData
import com.oriolgomez.launchtype.storage.SettingsStore
import com.oriolgomez.launchtype.storage.SnippetsStore
import kotlinx.serialization.builtins.ListSerializer
import org.junit.After
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The bundled desktop data lands in Documents on first launch, and every
 * piece of it is readable by the store that owns it. */
class SeedDataTest {
    private val roots = ArrayList<File>()

    @After
    fun cleanUp() {
        roots.forEach { it.deleteRecursively() }
    }

    private fun temp(name: String): File = Files.createTempDirectory(name).toFile().also { roots.add(it) }

    /** The same zip the build packs, made here from the `seed` folder. */
    private fun seedZip(): File {
        val source = File("seed")
        val archive = File(temp("Seed"), "seed.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            source.walkTopDown().filter { it.isFile }.forEach { file ->
                zip.putNextEntry(ZipEntry(file.relativeTo(source).path.replace('\\', '/')))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return archive
    }

    @Test
    fun everySeedFileIsUsableAfterSeeding() {
        val documents = File(temp("Documents"), "Documents")
        seedZip().inputStream().use { SeedData.seedIfNeeded(it, documents) }

        val settings = SettingsStore.load(documents)
        assertTrue(settings.commandSortByUses, "the desktop's settings.json is read")

        val commands = CommandsFile.decode(File(documents, settings.commandsFile).readText())
        assertTrue(commands.commands.size > 10)
        val work = CommandsFile.decode(File(documents, "work.json").readText())
        assertTrue(work.commands.isNotEmpty())

        val timers = AtomicJson.load(ListSerializer(TimerDef.serializer()), File(documents, "timers.json"), emptyList())
        assertEquals(listOf("nococinomas"), timers.map { it.title })
        val alarms = AtomicJson.load(ListSerializer(AlarmDef.serializer()), File(documents, "alarms.json"), emptyList())
        assertTrue(alarms.isEmpty())

        val snippets = SnippetsStore(File(documents, "snippets")).snippets
        assertEquals(File("seed/snippets").listFiles()!!.size, snippets.size)
        assertTrue(snippets.any { it.shortcut == "añr" }, "accented file names survive the zip")
        assertTrue(snippets.any { it.shortcut == "linea diosa holga honduras" })

        val sounds = File(documents, "sounds").list()!!.toSet()
        assertTrue("type.wav" in sounds && "alarm.flac" in sounds && "error.wav" in sounds)
    }

    @Test
    fun seedingNeverOverwritesWhatTheUserAlreadyHas() {
        val documents = File(temp("Documents"), "Documents")
        documents.mkdirs()
        File(documents, "commands.json").writeText("""{"commands": [], "total_runs": 7}""")
        File(documents, "snippets").mkdirs()
        File(documents, "snippets/mine.txt").writeText("mine")

        seedZip().inputStream().use { SeedData.seedIfNeeded(it, documents) }

        assertEquals("""{"commands": [], "total_runs": 7}""", File(documents, "commands.json").readText())
        assertEquals(listOf("mine.txt"), File(documents, "snippets").list()!!.toList(), "a folder the user has is left whole")
        assertTrue(File(documents, "work.json").isFile, "items the user does not have are still added")
    }
}
