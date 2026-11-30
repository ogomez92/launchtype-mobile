package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.storage.CommandsStore
import com.oriolgomez.launchtype.storage.DataArchive
import com.oriolgomez.launchtype.storage.SettingsStore
import com.oriolgomez.launchtype.storage.SnippetsStore
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Imports a real desktop backup zip. Off unless `LAUNCHTYPE_LIVE_BACKUP`
 * names one; prints counts only.
 */
class LiveBackupImportTest {
    @Test
    fun importsARealDesktopBackup() {
        val path = System.getenv("LAUNCHTYPE_LIVE_BACKUP")
        assumeTrue(path != null)
        val documents = Files.createTempDirectory("LiveImport").toFile()
        try {
            val summary = DataArchive.importZip(documents, File(path!!))
            val settings = SettingsStore.load(documents)
            val commands = CommandsStore(documents, settings.commandsFile, settings.commandSortByUses)
            val snippets = SnippetsStore(File(documents, "snippets"))
            val blobs = File(documents, "vault").listFiles()?.count { it.name.endsWith(".blob") } ?: 0
            println(
                "LIVE IMPORT: ${summary.announcement}; ${commands.visible.size} commands open on a phone; " +
                    "${snippets.snippets.size} snippets listed; calendar configured=${settings.googleCalendarConfigured}; " +
                    "vault blobs copied=$blobs; sound files=${summary.soundFiles}",
            )
        } finally {
            documents.deleteRecursively()
        }
    }
}
