package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.crypto.Argon2id
import com.oriolgomez.launchtype.vault.VaultError
import com.oriolgomez.launchtype.vault.VaultSession
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The vault, exercised through its own API. Every test runs at a throwaway
 * Argon2 cost; the shipped one takes seconds per unlock, and the suite
 * would spend minutes stretching passwords.
 */
class VaultSessionTest {
    private val password = "correct horse battery"
    private val directories = ArrayList<File>()

    @After
    fun cleanUp() {
        directories.forEach { it.deleteRecursively() }
    }

    /** A temp folder and a session pointed at it. */
    private fun makeVault(lockAfterMinutes: Int = 5): Pair<VaultSession, File> {
        val directory = File(Files.createTempDirectory("VaultTest").toFile(), "vault")
        directories.add(directory.parentFile!!)
        return VaultSession(directory, lockAfterMinutes, Argon2id.Parameters.WEAK) to directory
    }

    private suspend fun openVault(): Pair<VaultSession, File> {
        val made = makeVault()
        made.first.create(password)
        return made
    }

    @Test
    fun aMissingFolderReadsAsAVaultThatHasNotBeenSetUp() = runBlocking<Unit> {
        val (session, _) = makeVault()
        assertTrue(session.isNew)
        assertFalse(session.isUnlocked)
        assertEquals(0, session.orphanCount)

        session.create(password)
        assertFalse(session.isNew)
        assertTrue(session.isUnlocked)
    }

    @Test
    fun entriesRoundTripThroughALockAndAFreshUnlock() = runBlocking<Unit> {
        val (session, _) = openVault()
        val id = session.save(id = null, name = "github", shortcut = "gh", secret = "hunter2")
        session.save(id = null, name = "bank", shortcut = "", secret = "1234-5678")

        session.lock()
        assertTrue(session.entries.isEmpty(), "locking drops the entry list")
        assertFailsWith<VaultError.Locked> { session.secret(id) }

        session.unlock(password)
        assertEquals(listOf("bank", "github"), session.entries.map { it.name }, "sorted by name")
        assertEquals("hunter2", session.secret(id))
        assertEquals("gh", session.entries[1].shortcut)
    }

    @Test
    fun theWrongPasswordIsRejectedAndChangesNothing() = runBlocking<Unit> {
        val (session, _) = openVault()
        session.save(id = null, name = "github", shortcut = "gh", secret = "hunter2")
        session.lock()

        assertFailsWith<VaultError.WrongPassword> { session.unlock("not it at all") }
        assertFalse(session.isUnlocked)
        session.unlock(password)
        assertEquals(1, session.entries.size)
    }

    @Test
    fun nothingReadableIsLeftOnDisk() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val id = session.save(id = null, name = "github", shortcut = "gh", secret = "hunter2")

        val raw = File(directory, "$id.enc").readBytes()
        assertEquals("LTV1", raw.copyOfRange(0, 4).toString(Charsets.UTF_8))
        val haystack = raw.toString(Charsets.ISO_8859_1)
        for (plaintext in listOf("github", "gh", "hunter2")) {
            assertFalse(haystack.contains(plaintext), "$plaintext is readable in the entry file")
        }
        // The file name gives nothing away either.
        UUID.fromString(id)
    }

    @Test
    fun aTamperedEntryIsRefusedRatherThanTrusted() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val id = session.save(id = null, name = "github", shortcut = "gh", secret = "hunter2")
        val file = File(directory, "$id.enc")

        val raw = file.readBytes()
        raw[raw.size - 1] = (raw[raw.size - 1].toInt() xor 0x01).toByte()
        file.writeBytes(raw)
        assertFailsWith<VaultError.Damaged> { session.secret(id) }

        // ...and so is an entry file moved onto another entry's name: the id
        // is authenticated alongside the ciphertext.
        val other = session.save(id = null, name = "bank", shortcut = "", secret = "1234")
        file.writeBytes(File(directory, "$other.enc").readBytes())
        assertFailsWith<VaultError.Damaged> { session.secret(id) }
    }

    @Test
    fun savingOverAnEntryReplacesItInsteadOfAddingASecond() = runBlocking<Unit> {
        val (session, _) = openVault()
        val id = session.save(id = null, name = "github", shortcut = "gh", secret = "hunter2")
        val same = session.save(id = id, name = "github work", shortcut = "gh", secret = "hunter3")

        assertEquals(id, same)
        assertEquals(1, session.entries.size)
        assertEquals("github work", session.entries[0].name)
        assertEquals("hunter3", session.secret(id))
    }

    @Test
    fun editingReadsBackEverythingTheSheetNeeds() = runBlocking<Unit> {
        val (session, _) = openVault()
        val id = session.save(id = null, name = "  recovery codes  ", shortcut = " RC ", secret = "one\ntwo\nthree")

        val draft = session.draft(id)
        assertEquals(id, draft.id)
        assertEquals("recovery codes", draft.name, "the name is trimmed on the way in")
        assertEquals("rc", draft.shortcut, "shortcuts are lowercased, like every other mode")
        assertEquals("one\ntwo\nthree", draft.secret, "a multi-line secret survives intact")
    }

    @Test
    fun deletingTakesTheFileWithIt() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val id = session.save(id = null, name = "github", shortcut = "gh", secret = "hunter2")
        val file = File(directory, "$id.enc")

        session.delete(id)
        assertFalse(file.exists())
        assertTrue(session.entries.isEmpty())
        assertFailsWith<VaultError.NoSuchEntry> { session.delete(id) }
    }

    @Test
    fun changingTheMasterPasswordLeavesTheEntriesAlone() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val id = session.save(id = null, name = "github", shortcut = "gh", secret = "hunter2")
        val before = File(directory, "$id.enc").readBytes()

        assertFailsWith<VaultError.WrongPassword> { session.changePassword("wrong", "a new long password") }
        session.changePassword(password, "a new long password")

        val after = File(directory, "$id.enc").readBytes()
        assertTrue(before.contentEquals(after), "entry files are not rewritten")

        session.lock()
        assertFailsWith<VaultError.WrongPassword> { session.unlock(password) }
        session.unlock("a new long password")
        assertEquals("hunter2", session.secret(id))
    }

    /** A second create would write a `vault.meta` holding a different vault
     * key, and every entry written under the first one would stop opening. */
    @Test
    fun aVaultIsNeverCreatedOnTopOfAnExistingOne() = runBlocking<Unit> {
        val (session, _) = openVault()
        val id = session.save(id = null, name = "github", shortcut = "gh", secret = "hunter2")

        assertFailsWith<VaultError.AlreadyExists> { session.create("a different password") }
        session.lock()
        session.unlock(password)
        assertEquals("hunter2", session.secret(id))
    }

    @Test
    fun shortMasterPasswordsAreRefused() = runBlocking<Unit> {
        val (session, _) = makeVault()
        assertFailsWith<VaultError.PasswordTooShort> { session.create("short") }
        assertTrue(session.isNew)

        session.create(password)
        assertFailsWith<VaultError.PasswordTooShort> { session.changePassword(password, "tiny") }
    }

    @Test
    fun theVaultLocksItselfOnceTheIdleTimeHasPassed() = runBlocking<Unit> {
        val (session, _) = makeVault()
        val start = 1_800_000_000_000L
        session.create(password, now = start)
        session.save(id = null, name = "github", shortcut = "gh", secret = "hunter2")

        assertFalse(session.expire(start + 4 * 60_000L))
        assertTrue(session.isUnlocked)

        // Using it pushes the deadline out.
        session.touch(start + 4 * 60_000L)
        assertFalse(session.expire(start + 8 * 60_000L))

        assertTrue(session.expire(start + 10 * 60_000L))
        assertFalse(session.isUnlocked)
        assertTrue(session.entries.isEmpty())
        assertFalse(session.expire(start + 3_600_000L), "already locked")
    }

    /** A zero timeout means "lock after each copy", which the UI does itself.
     * The idle sweep must still close an abandoned vault rather than reading
     * zero as "never". */
    @Test
    fun aZeroTimeoutStillExpiresAfterAMinute() = runBlocking<Unit> {
        val (session, _) = makeVault(lockAfterMinutes = 0)
        val start = 1_800_000_000_000L
        session.create(password, now = start)

        assertTrue(session.locksOnUse)
        assertFalse(session.expire(start + 30_000L))
        assertTrue(session.expire(start + 61_000L))
    }

    @Test
    fun entryFilesWithoutAKeyFileAreCountedRatherThanStrandedSilently() = runBlocking<Unit> {
        val (session, directory) = openVault()
        session.save(id = null, name = "github", shortcut = "gh", secret = "hunter2")
        assertTrue(File(directory, "vault.meta").delete())

        val fresh = VaultSession(directory, lockAfterMinutes = 5, kdf = Argon2id.Parameters.WEAK)
        assertTrue(fresh.isNew)
        assertEquals(1, fresh.orphanCount)
    }

    @Test
    fun oneDamagedEntryDoesNotTakeTheOthersDown() = runBlocking<Unit> {
        val (session, directory) = openVault()
        val broken = session.save(id = null, name = "github", shortcut = "gh", secret = "hunter2")
        session.save(id = null, name = "bank", shortcut = "", secret = "1234")
        File(directory, "$broken.enc").writeBytes(
            "LTV1 not a vault file at all, but long enough to look like one".toByteArray(),
        )

        session.lock()
        session.unlock(password)
        assertEquals(1, session.entries.size)
        assertEquals("bank", session.entries[0].name)
    }
}
