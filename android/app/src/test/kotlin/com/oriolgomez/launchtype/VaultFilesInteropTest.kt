package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.model.VaultEntryKind
import com.oriolgomez.launchtype.storage.DataArchive
import com.oriolgomez.launchtype.vault.FileVaultFolder
import com.oriolgomez.launchtype.vault.VaultError
import com.oriolgomez.launchtype.vault.VaultImport
import com.oriolgomez.launchtype.vault.VaultSession
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * File, folder and authenticator entries written by the desktop app.
 *
 * `src/test/resources/desktop-vault-files` is a real vault produced by
 * `launchtype-core`'s own `VaultSession` (`add_file`, `add_folder`, `save`
 * with `EntryKind::Totp`), at its test-only Argon2 cost. The files' contents
 * are the same deterministic pattern the tests below regenerate. If the blob
 * or entry format ever drifts on either side, this is what fails.
 */
class VaultFilesInteropTest {
    private val password = "correct horse battery"
    private val directories = ArrayList<File>()

    private val passwordId = "1bd76fa5-c1a0-47a6-b243-e2b7edb53584"
    private val totpId = "131b6b9d-5c00-4edc-be62-6c20af51448e"

    /** `manual.pdf`, two chunks and five bytes. */
    private val multiChunkId = "44be6e13-79e6-4ddf-8f11-df8ad592efc7"

    /** `exact.bin`, exactly one chunk. */
    private val exactChunkId = "a95fd1c4-9a81-4a6f-9946-1c5e19250283"

    /** `empty.txt`, nothing at all. */
    private val emptyId = "d13effa3-99fc-4c37-91a2-7d37656c1e8f"

    /** The folder `taxes`: `2025/return.txt`, `readme.txt`, an empty `empty/`. */
    private val folderId = "9edcc72a-4e84-4f97-96e3-96a2662144a7"

    private val fileNames = listOf(passwordId, totpId).map { "$it.enc" } +
        listOf(multiChunkId, exactChunkId, emptyId, folderId).flatMap { listOf("$it.enc", "$it.blob") } +
        "vault.meta"

    @After
    fun cleanUp() {
        directories.forEach { it.deleteRecursively() }
    }

    private fun temporary(): File = Files.createTempDirectory("DesktopVaultFiles").toFile().also { directories.add(it) }

    /** The desktop vault, copied out of the test resources into [directory]. */
    private fun desktopVault(directory: File = File(temporary(), "vault")): File {
        directory.mkdirs()
        for (name in fileNames) {
            val bytes = javaClass.getResourceAsStream("/desktop-vault-files/$name")!!.use { it.readBytes() }
            File(directory, name).writeBytes(bytes)
        }
        return directory
    }

    /** What `launchtype-core`'s fixture wrote: `(i * 31 % 251) as u8`. */
    private fun sample(length: Int) = ByteArray(length) { ((it.toLong() * 31) % 251).toByte() }

    private fun VaultSession.export(id: String): ByteArray =
        ByteArrayOutputStream().also { exportFile(id, it) }.toByteArray()

    @Test
    fun everyKindOfDesktopEntryIsListedAsWhatItIs() = runBlocking<Unit> {
        val session = VaultSession(desktopVault(), lockAfterMinutes = 5)
        session.unlock(password)
        assertEquals(
            listOf(
                "empty file" to VaultEntryKind.FILE,
                "exact chunk" to VaultEntryKind.FILE,
                "github" to VaultEntryKind.PASSWORD,
                "github code" to VaultEntryKind.TOTP,
                "printer manual" to VaultEntryKind.FILE,
                "taxes" to VaultEntryKind.FOLDER,
            ),
            session.entries.map { it.name to it.kind },
        )
        assertEquals("hunter2", session.secret(passwordId))
    }

    @Test
    fun desktopFilesComeOutByteForByte() = runBlocking<Unit> {
        val session = VaultSession(desktopVault(), lockAfterMinutes = 5)
        session.unlock(password)
        assertEquals("manual.pdf", session.originalName(multiChunkId))
        assertContentEquals(sample(2 * 65536 + 5), session.export(multiChunkId))
        assertEquals("exact.bin", session.originalName(exactChunkId))
        assertContentEquals(sample(65536), session.export(exactChunkId))
        assertEquals("empty.txt", session.originalName(emptyId))
        assertContentEquals(ByteArray(0), session.export(emptyId))
    }

    /** A desktop folder comes out as the zip the desktop sealed, which the
     * app saves as `taxes.zip`. */
    @Test
    fun aDesktopFolderComesOutAsItsZip() = runBlocking<Unit> {
        val session = VaultSession(desktopVault(), lockAfterMinutes = 5)
        session.unlock(password)
        assertEquals("taxes", session.originalName(folderId))

        // Read through its central directory, as a file manager or ZipFile
        // does. The desktop streams the zip (sizes after the data), which
        // java.util.zip.ZipInputStream refuses for stored directory entries.
        val zipFile = File(temporary(), "taxes.zip")
        zipFile.outputStream().use { session.exportFile(folderId, it) }
        val found = LinkedHashMap<String, String>()
        ZipFile(zipFile).use { zip ->
            for (entry in zip.entries()) {
                found[entry.name] =
                    if (entry.isDirectory) "<dir>" else zip.getInputStream(entry).use { it.readBytes() }.toString(Charsets.UTF_8)
            }
        }
        assertEquals("numbers", found["2025/return.txt"])
        assertEquals("café ✅", found["readme.txt"])
        assertEquals("<dir>", found["empty/"])
    }

    @Test
    fun aDesktopAuthenticatorEntryGivesTheRfcCode() = runBlocking<Unit> {
        val session = VaultSession(desktopVault(), lockAfterMinutes = 5)
        session.unlock(password)
        val code = session.totpCode(totpId, nowMillis = 1_111_111_109_000L)
        assertEquals("07081804", code.code)
        assertEquals(1, code.secondsRemaining)
    }

    /** The thing that must never happen: editing a desktop file entry here
     * losing its blob's key. */
    @Test
    fun aDesktopFileEntryRenamedHereStillOpens() = runBlocking<Unit> {
        val directory = desktopVault()
        val session = VaultSession(directory, lockAfterMinutes = 5)
        session.unlock(password)
        assertFailsWith<VaultError.WrongKind> { session.save(multiChunkId, "x", "", "y") }
        session.rename(multiChunkId, "manual", "man")
        session.rename(folderId, "tax papers", "")

        session.lock()
        session.unlock(password)
        assertEquals(VaultEntryKind.FILE, session.entries.first { it.id == multiChunkId }.kind)
        assertContentEquals(sample(2 * 65536 + 5), session.export(multiChunkId))
        assertEquals("manual.pdf", session.originalName(multiChunkId))
        assertEquals("taxes", session.originalName(folderId))
    }

    @Test
    fun aDesktopFileEntryDeletedHereTakesItsBlob() = runBlocking<Unit> {
        val directory = desktopVault()
        val session = VaultSession(directory, lockAfterMinutes = 5)
        session.unlock(password)
        session.delete(folderId)
        assertFalse(File(directory, "$folderId.blob").exists())
        assertFalse(File(directory, "$folderId.enc").exists())
    }

    // Importing

    @Test
    fun importingTheDesktopFolderBringsTheBlobsAlong() = runBlocking<Unit> {
        val source = desktopVault()
        // Junk a vault folder can pick up: a blob whose entry is gone, and
        // something called .blob that is not one.
        File(source, "00000000-0000-4000-8000-000000000000.blob").writeBytes(File(source, "$emptyId.blob").readBytes())
        File(source, "$passwordId.blob").writeBytes("not a blob at all, but long enough".toByteArray())

        val candidate = VaultImport.candidate(FileVaultFolder(source.parentFile!!))
        assertEquals(6, candidate.entryCount)
        assertEquals(
            listOf(multiChunkId, exactChunkId, emptyId, folderId).map { "$it.blob" }.sorted(),
            candidate.blobs.sorted(),
        )

        val destination = File(temporary(), "vault")
        VaultImport.write(candidate, destination)
        assertEquals(fileNames.sorted(), destination.list()!!.sorted(), "and no temporary files")

        val session = VaultSession(destination, lockAfterMinutes = 5)
        session.unlock(password)
        assertContentEquals(sample(2 * 65536 + 5), session.export(multiChunkId))
    }

    @Test
    fun aBackupZipWithBlobsImports() {
        val vault = desktopVault()
        val archive = File(temporary(), "backup.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            for (name in fileNames) {
                zip.putNextEntry(ZipEntry("Launchtype/vault/$name"))
                zip.write(File(vault, name).readBytes())
                zip.closeEntry()
            }
        }
        val documents = temporary()
        val summary = DataArchive.importZip(documents, archive)
        assertEquals(6, summary.vaultEntries, "blobs are not counted as entries of their own")
        assertEquals(fileNames.sorted(), File(documents, "vault").list()!!.sorted())
        runBlocking {
            val session = VaultSession(File(documents, "vault"), lockAfterMinutes = 5)
            session.unlock(password)
            assertContentEquals(sample(65536), session.export(exactChunkId))
        }
    }

    @Test
    fun aBackupZipWithAMangledBlobIsRefusedBeforeAnythingIsWritten() {
        val archive = File(temporary(), "backup.zip")
        ZipOutputStream(archive.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("vault/$emptyId.blob"))
            zip.write("LTV1 this is an entry's magic, not a blob's".toByteArray())
            zip.closeEntry()
        }
        val documents = temporary()
        assertFailsWith<DataArchive.ArchiveError.InvalidFile> { DataArchive.importZip(documents, archive) }
        assertTrue(documents.list()!!.isEmpty())
    }
}
