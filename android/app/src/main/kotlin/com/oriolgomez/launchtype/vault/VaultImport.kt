package com.oriolgomez.launchtype.vault

import com.oriolgomez.launchtype.storage.AtomicFiles
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * A folder as the vault importer reads it: the real file system in tests,
 * a Storage Access Framework tree when the user picks one in the app.
 */
interface VaultFolder {
    /** The names of the files directly inside this folder. */
    fun fileNames(): List<String>

    /** The bytes of a file directly inside this folder, or null when there
     * is no such file. Throws on a file that exists but cannot be read. */
    fun read(name: String): ByteArray?

    /** A sub-folder, or null when there is none by that name. */
    fun child(name: String): VaultFolder?

    /** A stream over a file directly inside this folder, or null when there
     * is no such file: how a blob, which can be 200 MiB, is copied without
     * holding it in memory. The caller closes it. */
    fun open(name: String): InputStream?
}

/** [VaultFolder] over a plain directory. */
class FileVaultFolder(private val directory: File) : VaultFolder {
    override fun fileNames(): List<String> =
        directory.listFiles()?.filter { it.isFile && !it.name.startsWith(".") }?.map { it.name } ?: emptyList()

    override fun read(name: String): ByteArray? {
        val file = File(directory, name)
        return if (file.isFile) file.readBytes() else null
    }

    override fun child(name: String): VaultFolder? {
        val file = File(directory, name)
        return if (file.isDirectory) FileVaultFolder(file) else null
    }

    override fun open(name: String): InputStream? {
        val file = File(directory, name)
        return if (file.isFile) file.inputStream() else null
    }
}

/**
 * Bringing a vault over from the desktop app.
 *
 * The vault is portable by design (a folder of `vault.meta` plus one `.enc`
 * file per entry and one `.blob` per file or folder entry, all of it useless
 * without the master password), so
 * importing is a copy and nothing more. What this adds is the checking: that
 * the folder really is a vault, and that copying it will not strand entries
 * that are already on the phone.
 *
 * A backup zip that contains a `vault/` folder is handled by `DataArchive`
 * instead; this is the path for the folder itself, picked with the system
 * folder picker.
 */
object VaultImport {
    sealed class ImportError(message: String) : Exception(message) {
        class NotAVault : ImportError("That folder is not a Launchtype vault: it has no vault.meta file in it.")
        class Unreadable(message: String) : ImportError(message)
    }

    /** A vault folder that has been read and checked but not yet written.
     * Entries are small and held in memory; blobs are only named here and
     * streamed out of [source] when the candidate is written. */
    class Candidate(
        val meta: ByteArray,
        val entries: List<Pair<String, ByteArray>>,
        val blobs: List<String> = emptyList(),
        private val source: VaultFolder? = null,
    ) {
        val entryCount: Int get() = entries.size

        internal fun openBlob(name: String): InputStream? = source?.open(name)
    }

    /** What the import did, for the announcement afterwards. */
    data class Summary(
        val entries: Int,
        /** Whether a vault that was already on this device was replaced. Its
         * entries, if any, can no longer be opened by any password. */
        val replacedExistingVault: Boolean,
    ) {
        val announcement: String
            get() = if (entries == 1) "Vault imported: 1 entry" else "Vault imported: $entries entries"
    }

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Read the vault out of [folder], which may be the vault folder itself or
     * a folder with one inside it (the whole Launchtype folder, say).
     *
     * Everything is read and checked before anything is written, so a folder
     * that turns out not to be a vault leaves the device's own vault alone.
     */
    fun candidate(folder: VaultFolder): Candidate {
        var root = folder
        if (folder.fileNames().none { it == VaultFile.META_NAME }) {
            root = folder.child(VaultFile.DIRECTORY_NAME) ?: throw ImportError.NotAVault()
        }
        val meta = try {
            root.read(VaultFile.META_NAME)
        } catch (error: IOException) {
            throw ImportError.Unreadable(error.message ?: "vault.meta could not be read.")
        } ?: throw ImportError.NotAVault()
        try {
            json.decodeFromString(VaultFile.Meta.serializer(), meta.toString(Charsets.UTF_8))
        } catch (error: Exception) {
            throw ImportError.NotAVault()
        }

        val entries = ArrayList<Pair<String, ByteArray>>()
        for (name in root.fileNames()) {
            if (!name.endsWith(".${VaultFile.ENTRY_EXTENSION}")) {
                continue
            }
            val data = try {
                root.read(name)
            } catch (error: IOException) {
                throw ImportError.Unreadable("$name could not be read.")
            } ?: throw ImportError.Unreadable("$name could not be read.")
            // A file that is not an entry is skipped rather than copied in to
            // fail later at unlock time.
            if (VaultFile.looksLikeEntry(data)) {
                entries.add(name to data)
            }
        }

        // The contents of file and folder entries. Only a blob whose entry
        // is coming along is worth copying: without it no key opens it.
        val entryIds = entries.map { it.first.removeSuffix(".${VaultFile.ENTRY_EXTENSION}") }.toSet()
        val blobs = ArrayList<String>()
        for (name in root.fileNames()) {
            if (!name.endsWith(".${VaultFile.BLOB_EXTENSION}")) {
                continue
            }
            if (name.removeSuffix(".${VaultFile.BLOB_EXTENSION}") !in entryIds) {
                continue
            }
            val head = try {
                root.open(name)?.use { readHead(it, VaultBlob.MIN_LENGTH) }
            } catch (error: IOException) {
                throw ImportError.Unreadable("$name could not be read.")
            } ?: throw ImportError.Unreadable("$name could not be read.")
            if (VaultFile.looksLikeBlob(head)) {
                blobs.add(name)
            }
        }
        return Candidate(meta, entries, blobs, root)
    }

    /** Up to [count] bytes off the front of [stream]. */
    private fun readHead(stream: InputStream, count: Int): ByteArray {
        val head = ByteArray(count)
        var filled = 0
        while (filled < count) {
            val read = stream.read(head, filled, count - filled)
            if (read < 0) {
                break
            }
            filled += read
        }
        return head.copyOf(filled)
    }

    /** Whether writing a candidate would replace a vault already in
     * [vaultDirectory], which the caller must confirm first, because the
     * entries there now would stop opening: they are sealed with the vault
     * key inside the `vault.meta` about to be overwritten. */
    fun wouldReplaceExistingVault(vaultDirectory: File): Boolean =
        File(vaultDirectory, VaultFile.META_NAME).exists()

    /** Write a checked candidate into [vaultDirectory]. */
    fun write(candidate: Candidate, vaultDirectory: File): Summary {
        val replacing = wouldReplaceExistingVault(vaultDirectory)
        try {
            if (!vaultDirectory.isDirectory && !vaultDirectory.mkdirs()) {
                throw IOException("The vault folder could not be created.")
            }
            AtomicFiles.write(File(vaultDirectory, VaultFile.META_NAME), candidate.meta)
            // Blobs before entries, as the vault itself writes them: an entry
            // is never on disk without the blob it holds the key to.
            for (name in candidate.blobs) {
                val stream = candidate.openBlob(name) ?: throw IOException("$name could not be read.")
                stream.use { input -> AtomicFiles.write(File(vaultDirectory, name)) { input.copyTo(it) } }
            }
            for ((name, contents) in candidate.entries) {
                AtomicFiles.write(File(vaultDirectory, name), contents)
            }
        } catch (error: IOException) {
            throw ImportError.Unreadable(error.message ?: "The vault could not be written.")
        }
        return Summary(entries = candidate.entries.size, replacedExistingVault = replacing)
    }
}
