package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.crypto.Argon2id
import com.oriolgomez.launchtype.model.VaultEntryKind
import com.oriolgomez.launchtype.vault.Totp
import com.oriolgomez.launchtype.vault.VaultError
import com.oriolgomez.launchtype.vault.VaultSession
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Entry kinds, file entries and authenticator codes, ported from the desktop
 * app's `vault.rs` tests. The payload-shape tests reach into the session for
 * its vault key, because what matters there is the exact JSON sealed inside.
 */
class VaultFilesTest {
    private val password = "correct horse battery"
    private val directories = ArrayList<File>()

    @After
    fun cleanUp() {
        directories.forEach { it.deleteRecursively() }
    }

    private suspend fun openVault(): Pair<VaultSession, File> {
        val directory = File(Files.createTempDirectory("VaultFilesTest").toFile(), "vault")
        directories.add(directory.parentFile!!)
        val session = VaultSession(directory, 5, Argon2id.Parameters.WEAK)
        session.create(password)
        return session to directory
    }

    private fun sample(length: Int) = ByteArray(length) { (it % 253).toByte() }

    private fun VaultSession.add(name: String, contents: ByteArray, originalName: String = "$name.txt"): String =
        addFile(name, "", originalName, ByteArrayInputStream(contents))

    private fun VaultSession.export(id: String): ByteArray {
        val out = ByteArrayOutputStream()
        assertEquals(exportFile(id, out), out.size().toLong())
        return out.toByteArray()
    }

    private fun vaultKey(session: VaultSession): ByteArray =
        VaultSession::class.java.getDeclaredField("key").apply { isAccessible = true }.get(session) as ByteArray

    /** The JSON sealed in an entry file, decrypted by hand. */
    private fun payload(session: VaultSession, directory: File, id: String): String {
        val raw = File(directory, "$id.enc").readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(vaultKey(session), "AES"), GCMParameterSpec(128, raw.copyOfRange(4, 16)))
        cipher.updateAAD(id.toByteArray())
        return cipher.doFinal(raw, 16, raw.size - 16).toString(Charsets.UTF_8)
    }

    /** Seal [json] as entry [id], the way some other version of the app
     * might have written it. */
    private fun writePayload(session: VaultSession, directory: File, id: String, json: String) {
        val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(vaultKey(session), "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(id.toByteArray())
        File(directory, "$id.enc").writeBytes("LTV1".toByteArray() + nonce + cipher.doFinal(json.toByteArray()))
    }

    // Kinds

    /** Every entry already in a user's vault was written before `kind`
     * existed. They must keep opening, as passwords. */
    @Test
    fun anEntryWrittenBeforeKindsExistedStillOpensAsAPassword() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val id = session.save(null, "github", "gh", "placeholder")
        writePayload(session, directory, id, """{"name":"github","shortcut":"gh","secret":"hunter2"}""")

        session.lock()
        session.unlock(password)
        assertEquals(VaultEntryKind.PASSWORD, session.entries.single().kind)
        assertEquals("hunter2", session.secret(id))
    }

    /** A kind from a newer desktop is an entry this version cannot read: it
     * is left out, as the desktop leaves it out, and the unlock goes on. */
    @Test
    fun anEntryOfAKindThisVersionDoesNotKnowIsSkippedNotFatal() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val strange = session.save(null, "future", "", "x")
        session.save(null, "bank", "", "1234")
        writePayload(session, directory, strange, """{"name":"future","shortcut":"","secret":"","kind":"passkey"}""")

        session.lock()
        session.unlock(password)
        assertEquals(listOf("bank"), session.entries.map { it.name })
        assertTrue(File(directory, "$strange.enc").exists(), "and it is not touched")
    }

    /** Entries that were already there must seal to exactly what the desktop
     * seals, so nothing about them changes when they cross over. */
    @Test
    fun aPasswordEntryCarriesNoFileFieldAndMatchesTheDesktopShape() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val id = session.save(null, "github", "gh", "hunter2")
        assertEquals("""{"name":"github","shortcut":"gh","secret":"hunter2","kind":"password"}""", payload(session, directory, id))
        val bare = session.save(null, "bank", "", "1")
        assertEquals("""{"name":"bank","shortcut":"","secret":"1","kind":"password"}""", payload(session, directory, bare))
    }

    @Test
    fun anAuthenticatorEntryKeepsItsKindAcrossALockAndAnEdit() = runBlocking<Unit> {
        val (session, _) = openVault()
        val id = session.save(null, "github code", "ghc", "JBSWY3DPEHPK3PXP", VaultEntryKind.TOTP)

        session.lock()
        session.unlock(password)
        assertEquals(VaultEntryKind.TOTP, session.entries.single().kind)
        assertEquals(VaultEntryKind.TOTP, session.draft(id).kind)
        assertEquals("JBSWY3DPEHPK3PXP", session.secret(id))

        // An edit sheet that knows nothing of kinds keeps it an authenticator.
        session.save(id, "github 2fa", "ghc", "JBSWY3DPEHPK3PXP")
        assertEquals(VaultEntryKind.TOTP, session.entries.single().kind)
        // ...unless it says otherwise.
        session.save(id, "github 2fa", "ghc", "JBSWY3DPEHPK3PXP", VaultEntryKind.PASSWORD)
        assertEquals(VaultEntryKind.PASSWORD, session.entries.single().kind)
    }

    @Test
    fun anAuthenticatorEntryGivesTheCodeForNowAndItsCountdown() = runBlocking<Unit> {
        val (session, _) = openVault()
        val rfc = "otpauth://totp/x?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&digits=8"
        val id = session.save(null, "rfc", "", rfc, VaultEntryKind.TOTP)

        val code = session.totpCode(id, nowMillis = 59_000L)
        assertEquals("94287082", code.code)
        assertEquals(1, code.secondsRemaining)
        assertEquals(30, session.totpCode(id, nowMillis = 1_111_111_110_500L).secondsRemaining)
        assertFalse("94287082" in code.toString(), "the code stays out of log lines")

        val password = session.save(null, "github", "", "hunter2")
        assertFailsWith<VaultError.WrongKind> { session.totpCode(password, 0) }
        val broken = session.save(null, "broken", "", "not base32!", VaultEntryKind.TOTP)
        assertFailsWith<Totp.TotpError.BadSecret> { session.totpCode(broken, 0) }
    }

    // Files

    @Test
    fun aFileComesBackOutExactlyAfterALock() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val contents = sample(200_000)
        val id = session.addFile("printer manual", " PM ", "manual.pdf", ByteArrayInputStream(contents))

        session.lock()
        session.unlock(password)
        val entry = session.entries.single()
        assertEquals(VaultEntryKind.FILE, entry.kind)
        assertEquals("pm", entry.shortcut)
        assertEquals("manual.pdf", session.originalName(id))
        assertContentEquals(contents, session.export(id))
        assertTrue(File(directory, "$id.blob").exists())
        assertEquals(
            listOf("$id.blob", "$id.enc", "vault.meta"),
            directory.list()!!.sorted(),
            "no temporary file left behind",
        )
    }

    @Test
    fun emptyAndExactChunkFilesComeBackOut() = runBlocking<Unit> {
        val (session, _) = openVault()
        for (length in listOf(0, 65536, 131072, 65537)) {
            val contents = sample(length)
            val id = session.add("f$length", contents)
            assertContentEquals(contents, session.export(id), "length $length")
        }
    }

    @Test
    fun theFilePayloadHasTheDesktopsShape() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val id = session.addFile("passport", "", "scan.pdf", ByteArrayInputStream(sample(1234)))
        val json = payload(session, directory, id)
        val prefix = """{"name":"passport","shortcut":"","secret":"","kind":"file","file":{"name":"scan.pdf","size":1234,"key":""""
        assertTrue(json.startsWith(prefix), json)
        assertTrue(json.endsWith("\"}}"), json)
    }

    @Test
    fun theOriginalNameIsABareNameNeverAPath() = runBlocking<Unit> {
        val (session, _) = openVault()
        assertEquals("a.txt", session.originalName(session.add("a", sample(1), "C:\\Users\\me\\a.txt")))
        assertEquals("b.txt", session.originalName(session.add("b", sample(1), "/sdcard/b.txt")))
        assertEquals("vault item", session.originalName(session.add("c", sample(1), "")))
    }

    @Test
    fun neitherTheNameNorTheContentsOfAFileAreReadableOnDisk() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val id = session.addFile("passport", "", "passport-scan.pdf", ByteArrayInputStream("%PDF-1.7 passport number X123".toByteArray()))
        val entry = File(directory, "$id.enc").readBytes().toString(Charsets.ISO_8859_1)
        val blob = File(directory, "$id.blob").readBytes().toString(Charsets.ISO_8859_1)
        for (plaintext in listOf("passport", "%PDF", "X123")) {
            assertFalse(entry.contains(plaintext), "$plaintext is readable in the entry file")
            assertFalse(blob.contains(plaintext), "$plaintext is readable in the blob file")
        }
    }

    @Test
    fun aDamagedOrMissingBlobIsRefused() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val id = session.add("a", ByteArray(100_000) { 1 })
        val blob = File(directory, "$id.blob")
        val raw = blob.readBytes()
        raw[raw.size - 1] = (raw[raw.size - 1].toInt() xor 1).toByte()
        blob.writeBytes(raw)
        assertFailsWith<VaultError.Damaged> { session.export(id) }

        blob.delete()
        assertFailsWith<VaultError.Damaged> { session.export(id) }
    }

    /** Each blob has its own key, held only by its own entry, so one entry's
     * blob moved onto another's name opens for neither. */
    @Test
    fun blobsCannotBeSwappedBetweenEntries() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val a = session.add("a", "aaa".toByteArray())
        val b = session.add("b", "bbb".toByteArray())
        File(directory, "$b.blob").copyTo(File(directory, "$a.blob"), overwrite = true)
        assertFailsWith<VaultError.Damaged> { session.export(a) }
    }

    @Test
    fun deletingAFileEntryTakesItsBlobWithIt() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val id = session.add("a", "aaa".toByteArray())
        assertTrue(File(directory, "$id.blob").exists())
        session.delete(id)
        assertFalse(File(directory, "$id.blob").exists())
        assertFalse(File(directory, "$id.enc").exists())

        // An entry whose blob is already gone still deletes.
        val other = session.add("b", "bbb".toByteArray())
        File(directory, "$other.blob").delete()
        session.delete(other)
        assertTrue(session.entries.isEmpty())
    }

    /** `save` rewrites the whole payload; on a file entry that would throw
     * away the only copy of the blob's key. Renaming is the way to edit one. */
    @Test
    fun aFileEntryIsRenamedRatherThanSavedOver() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val id = session.add("a", "aaa".toByteArray())
        val before = payload(session, directory, id)
        assertFailsWith<VaultError.WrongKind> { session.save(id, "a", "", "text") }
        assertFailsWith<VaultError.WrongKind> { session.save(id, "a", "", "text", VaultEntryKind.PASSWORD) }
        assertFailsWith<VaultError.WrongKind> { session.save(null, "x", "", "", VaultEntryKind.FILE) }
        assertFailsWith<VaultError.WrongKind> { session.save(null, "x", "", "", VaultEntryKind.FOLDER) }
        assertEquals(before, payload(session, directory, id), "a refused save changes nothing")

        session.rename(id, "Renamed", "RN")
        session.lock()
        session.unlock(password)
        assertEquals("Renamed", session.entries.single().name)
        assertEquals("rn", session.entries.single().shortcut)
        assertEquals(VaultEntryKind.FILE, session.entries.single().kind)
        assertContentEquals("aaa".toByteArray(), session.export(id))
        assertEquals("a.txt", session.originalName(id))
    }

    /** A file entry this session's list has never seen (added by another
     * session on the same folder since the unlock) is still not saved over:
     * the entry file itself is asked. */
    @Test
    fun aFileEntryOffTheListIsStillNotSavedOver() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val other = VaultSession(directory, 5, Argon2id.Parameters.WEAK)
        other.unlock(password)
        val id = other.add("a", "aaa".toByteArray())
        assertTrue(session.entries.isEmpty())
        assertFailsWith<VaultError.WrongKind> { session.save(id, "a", "", "text") }
        assertContentEquals("aaa".toByteArray(), other.export(id))
    }

    @Test
    fun passwordAndFileOperationsDoNotMix() = runBlocking<Unit> {
        val (session, _) = openVault()
        val password = session.save(null, "github", "", "hunter2")
        val file = session.add("a", "aaa".toByteArray())
        assertFailsWith<VaultError.WrongKind> { session.export(password) }
        assertFailsWith<VaultError.WrongKind> { session.originalName(password) }
        assertFailsWith<VaultError.WrongKind> { session.totpCode(file, 0) }
        assertFailsWith<VaultError.Locked> {
            session.lock()
            session.add("b", "b".toByteArray())
        }
    }

    @Test
    fun aFileOverTheLimitIsRefusedBeforeItIsRead() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val untouchable = object : InputStream() {
            override fun read(): Int = throw AssertionError("nothing should be read")
        }
        assertFailsWith<VaultError.TooLarge> {
            session.addFile("iso", "", "huge.iso", untouchable, length = 200L * 1024 * 1024 + 1)
        }
        assertTrue(session.entries.isEmpty())
        assertEquals(listOf("vault.meta"), directory.list()!!.toList(), "only vault.meta")
    }

    /** A source that fails partway (a picker URI whose file vanished, say)
     * leaves neither a blob nor an entry nor a temporary file behind. */
    @Test
    fun aFailedReadLeavesNothingBehind() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val failing = object : InputStream() {
            var given = 0
            override fun read(): Int = throw IOException("gone")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (given > 100_000) {
                    throw IOException("gone")
                }
                given += len
                return len
            }
        }
        assertFailsWith<VaultError.Io> { session.addFile("a", "", "a.bin", failing) }
        assertTrue(session.entries.isEmpty())
        assertEquals(listOf("vault.meta"), directory.list()!!.toList())
    }
}
