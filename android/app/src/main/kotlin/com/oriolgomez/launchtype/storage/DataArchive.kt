package com.oriolgomez.launchtype.storage

import com.oriolgomez.launchtype.model.AlarmDef
import com.oriolgomez.launchtype.model.AppSettings
import com.oriolgomez.launchtype.model.CommandsFile
import com.oriolgomez.launchtype.model.TimerDef
import com.oriolgomez.launchtype.vault.VaultFile
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Whole-app backup. Export zips everything in Documents (every commands
 * file, the snippets and sounds folders, timers, alarms, settings, the
 * encrypted vault). Import validates a backup zip (every recognized JSON file
 * must decode against the real schema) before a single byte is written into
 * Documents.
 */
object DataArchive {
    data class ImportSummary(
        var commands: Int = 0,
        var commandFiles: Int = 0,
        var snippets: Int = 0,
        var timers: Int = 0,
        var alarms: Int = 0,
        var soundFiles: Int = 0,
        var settingsFiles: Int = 0,
        /** Encrypted vault entries. Nothing is decrypted on the way in: the
         * files are copied as they are, and the master password opens them
         * afterwards exactly as it did on the machine they came from. */
        var vaultEntries: Int = 0,
    ) {
        val announcement: String
            get() {
                val base = "Import complete: $commands commands, $snippets snippets, $timers timers, $alarms alarms"
                return if (vaultEntries == 0) base else "$base, $vaultEntries vault entries"
            }
    }

    sealed class ArchiveError(message: String) : Exception(message) {
        class Unreadable : ArchiveError("The file could not be read.")
        class NotAZip : ArchiveError("The file is not a zip archive.")
        class NothingRecognized : ArchiveError("The archive contains no Launchtype data.")
        class InvalidFile(name: String) : ArchiveError("$name is not valid Launchtype data.")
        class ExportFailed : ArchiveError("The backup could not be created.")
    }

    /** Folders whose names identify data even at the zip root, so wrapper
     * stripping never mistakes them for a wrapper. */
    private val dataFolders = setOf("snippets", "sounds", "vault")

    private val json = Json { ignoreUnknownKeys = true }

    // Export

    /** Zip the whole Documents folder into [output], under a `Launchtype/`
     * root so the archive reads well when opened. */
    fun exportZip(documents: File, output: OutputStream) {
        try {
            ZipOutputStream(output.buffered()).use { zip ->
                val root = "Launchtype/"
                zip.putNextEntry(ZipEntry(root))
                zip.closeEntry()
                writeFolder(zip, documents, root)
                zip.finish()
            }
        } catch (error: IOException) {
            throw ArchiveError.ExportFailed()
        }
    }

    private fun writeFolder(zip: ZipOutputStream, folder: File, prefix: String) {
        val items = folder.listFiles()?.filter { !it.name.startsWith(".") }?.sortedBy { it.name } ?: return
        for (item in items) {
            if (item.isDirectory) {
                val path = prefix + item.name + "/"
                zip.putNextEntry(ZipEntry(path))
                zip.closeEntry()
                writeFolder(zip, item, path)
            } else {
                zip.putNextEntry(ZipEntry(prefix + item.name))
                item.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    // Import

    /** Validate a backup zip and write its recognized files into Documents.
     * Throws before writing anything if any recognized file fails to decode. */
    fun importZip(documents: File, archive: File): ImportSummary {
        val reader = try {
            ZipFile(archive)
        } catch (error: ZipException) {
            throw ArchiveError.NotAZip()
        } catch (error: IOException) {
            throw ArchiveError.Unreadable()
        }
        val summary = ImportSummary()
        val payloads = ArrayList<Pair<String, ByteArray>>()
        reader.use { zip ->
            val entries = zip.entries().toList()
            val relativePaths = normalized(entries.map { it.name })
            for ((entry, relativePath) in entries.zip(relativePaths)) {
                if (relativePath == null || entry.isDirectory) {
                    continue
                }
                val contents = try {
                    zip.getInputStream(entry).use { it.readBytes() }
                } catch (error: IOException) {
                    throw ArchiveError.Unreadable()
                }
                if (validate(relativePath, contents, summary)) {
                    payloads.add(relativePath to contents)
                }
            }
        }
        if (payloads.isEmpty()) {
            throw ArchiveError.NothingRecognized()
        }
        for ((path, contents) in payloads) {
            val destination = File(documents, path)
            try {
                AtomicFiles.write(destination, contents)
            } catch (error: IOException) {
                throw ArchiveError.Unreadable()
            }
        }
        return summary
    }

    /** Map raw zip entry paths to Documents-relative paths. Folder entries,
     * AppleDouble/hidden junk, and traversal attempts map to null, and one
     * wrapper folder (the root this app's export or a desktop archiver adds)
     * is stripped, unless that root is itself a data folder. */
    fun normalized(paths: List<String>): List<String?> {
        var result: List<String?> = paths.map { path ->
            if (path.endsWith("/") || path.startsWith("/")) {
                return@map null
            }
            val components = path.split('/')
            if (components.isEmpty() || components.any { it == ".." || it == "__MACOSX" || it.startsWith(".") }) {
                return@map null
            }
            components.joinToString("/")
        }
        val kept = result.filterNotNull()
        val roots = kept.map { it.substringBefore('/') }.toSet()
        if (roots.size == 1) {
            val root = roots.first()
            if (root.lowercase() !in dataFolders && kept.all { it.contains('/') }) {
                result = result.map { path -> path?.substring(root.length + 1) }
            }
        }
        return result
    }

    /** Check one file and count what it contains. Returns whether the file is
     * recognized and should be written; unknown files are skipped, and a
     * recognized file that fails to decode aborts the whole import. */
    private fun validate(path: String, contents: ByteArray, summary: ImportSummary): Boolean {
        val lowered = path.lowercase()
        if (lowered.startsWith("snippets/")) {
            if (!isUtf8(contents)) {
                throw ArchiveError.InvalidFile(path)
            }
            // The user's own named variables live beside the snippets, but
            // are not one.
            if (lowered != "snippets/placeholders.json") {
                summary.snippets += 1
            }
            return true
        }
        if (lowered.startsWith("sounds/")) {
            summary.soundFiles += 1
            return true
        }
        if (lowered.startsWith("vault/")) {
            return validateVaultFile(path, contents, summary)
        }
        if (path.contains('/')) {
            return false
        }
        val text = { contents.toString(Charsets.UTF_8) }
        if (lowered == "timers.json") {
            val defs = decodeOrNull { json.decodeFromString(ListSerializer(TimerDef.serializer()), text()) }
                ?.takeIf { list -> list.all { it.isWellFormed } }
                ?: throw ArchiveError.InvalidFile(path)
            summary.timers += defs.size
            return true
        }
        if (lowered == "alarms.json") {
            val defs = decodeOrNull { json.decodeFromString(ListSerializer(AlarmDef.serializer()), text()) }
                ?: throw ArchiveError.InvalidFile(path)
            summary.alarms += defs.size
            return true
        }
        if (lowered == "settings.json") {
            decodeOrNull { AppSettings.decode(text()) } ?: throw ArchiveError.InvalidFile(path)
            summary.settingsFiles += 1
            return true
        }
        if (lowered.endsWith(".json")) {
            // A root-level JSON object with a `commands` list is a commands
            // file (commands.json, work.json, ...), the same test the desktop
            // uses to list them. The desktop keeps other JSON there too
            // (app_shortcuts.json, steam_shortcuts.json, clipboard_history.json,
            // realtime_history.json) that means nothing on a phone, so those
            // are left out rather than mistaken for broken commands files.
            // Text that is not JSON at all is still refused: that is a
            // damaged file, not one of the desktop's others.
            val parsed = decodeOrNull { Json.parseToJsonElement(text()) } ?: throw ArchiveError.InvalidFile(path)
            if ((parsed as? JsonObject)?.get("commands") !is JsonArray) {
                return false
            }
            val file = decodeOrNull { CommandsFile.decode(text()) } ?: throw ArchiveError.InvalidFile(path)
            summary.commands += file.commands.size
            summary.commandFiles += 1
            return true
        }
        return false
    }

    /** One file out of a backup's `vault/` folder. The three shapes it can
     * have are checked as far as they can be without the master password (a
     * key file that parses, an entry or blob file with the right magic), so a
     * mangled vault is refused at import rather than at unlock, when the user
     * would have no way to tell a bad file from a mistyped password. A blob
     * (the contents of a file or folder entry) is not counted: its entry
     * already is. */
    private fun validateVaultFile(path: String, contents: ByteArray, summary: ImportSummary): Boolean {
        val name = path.split('/').drop(1).joinToString("/")
        if (name.lowercase() == VaultFile.META_NAME) {
            decodeOrNull { json.decodeFromString(VaultFile.Meta.serializer(), contents.toString(Charsets.UTF_8)) }
                ?: throw ArchiveError.InvalidFile(path)
            return true
        }
        if (name.contains('/')) {
            return false
        }
        if (name.lowercase().endsWith(".${VaultFile.BLOB_EXTENSION}")) {
            if (!VaultFile.looksLikeBlob(contents)) {
                throw ArchiveError.InvalidFile(path)
            }
            return true
        }
        if (!name.lowercase().endsWith(".${VaultFile.ENTRY_EXTENSION}")) {
            return false
        }
        if (!VaultFile.looksLikeEntry(contents)) {
            throw ArchiveError.InvalidFile(path)
        }
        summary.vaultEntries += 1
        return true
    }

    private inline fun <T> decodeOrNull(decode: () -> T): T? = try {
        decode()
    } catch (error: Exception) {
        null
    }

    private fun isUtf8(bytes: ByteArray): Boolean = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes))
        true
    } catch (error: CharacterCodingException) {
        false
    }
}
