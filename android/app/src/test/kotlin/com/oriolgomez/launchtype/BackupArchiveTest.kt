package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.storage.DataArchive
import org.junit.After
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BackupArchiveTest {
    private val roots = ArrayList<File>()

    @After
    fun cleanUp() {
        roots.forEach { it.deleteRecursively() }
    }

    private fun temp(name: String): File = Files.createTempDirectory(name).toFile().also { roots.add(it) }

    /** An export must read back byte-identical through import, with the
     * `Launchtype/` wrapper stripped on the way in. */
    @Test
    fun exportThenImportRoundTrips() {
        val source = temp("Export")
        File(source, "snippets").mkdirs()
        File(source, "commands.json").writeText("""{"commands": []}""")
        val body = "hello snippets ".repeat(500)
        File(source, "snippets/greet.txt").writeText(body)
        File(source, "timers.json").writeText("""[{"id": "t", "title": "tea", "minutes": 5, "repeating": false}]""")

        val archive = File(temp("Archive"), "backup.zip")
        archive.outputStream().use { DataArchive.exportZip(source, it) }

        ZipFile(archive).use { zip ->
            val paths = zip.entries().toList().filter { !it.isDirectory }.map { it.name }.toSet()
            assertTrue("Launchtype/commands.json" in paths)
            assertTrue("Launchtype/snippets/greet.txt" in paths)
        }

        val destination = temp("Import")
        val summary = DataArchive.importZip(destination, archive)
        assertEquals(1, summary.commandFiles)
        assertEquals(1, summary.snippets)
        assertEquals(1, summary.timers)
        assertEquals(body, File(destination, "snippets/greet.txt").readText())
        assertEquals("""{"commands": []}""", File(destination, "commands.json").readText())
    }

    @Test
    fun aRecognizedFileThatDoesNotDecodeAbortsTheWholeImport() {
        val archive = File(temp("Bad"), "bad.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("Launchtype/commands.json"))
            zip.write("""{"commands": []}""".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("Launchtype/timers.json"))
            zip.write("not json at all".toByteArray())
            zip.closeEntry()
        }
        val destination = temp("Import")
        assertFailsWith<DataArchive.ArchiveError.InvalidFile> { DataArchive.importZip(destination, archive) }
        assertTrue(destination.listFiles().isNullOrEmpty(), "nothing is written when validation fails")
    }

    @Test
    fun normalizationStripsWrapperAndJunk() {
        val normalized = DataArchive.normalized(
            listOf(
                "Launchtype/",
                "Launchtype/commands.json",
                "Launchtype/snippets/a.txt",
                "__MACOSX/Launchtype/._commands.json",
                "Launchtype/.DS_Store",
            ),
        )
        assertEquals(listOf(null, "commands.json", "snippets/a.txt", null, null), normalized)
    }

    @Test
    fun dataFolderAtRootIsNotTreatedAsWrapper() {
        val normalized = DataArchive.normalized(listOf("snippets/a.txt", "snippets/b.txt"))
        assertEquals(listOf("snippets/a.txt", "snippets/b.txt"), normalized)
    }

    @Test
    fun traversalAndAbsolutePathsAreDropped() {
        val normalized = DataArchive.normalized(listOf("../outside.txt", "/etc/passwd", "timers.json"))
        assertEquals(listOf(null, null, "timers.json"), normalized)
    }

    @Test
    fun garbageIsNotAZip() {
        val file = File(temp("Garbage"), "nope.zip")
        file.writeText("definitely not a zip archive")
        assertFailsWith<DataArchive.ArchiveError.NotAZip> { DataArchive.importZip(temp("Import"), file) }
    }
}
