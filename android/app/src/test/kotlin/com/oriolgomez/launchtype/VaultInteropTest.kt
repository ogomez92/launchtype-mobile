package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.crypto.Argon2id
import com.oriolgomez.launchtype.vault.VaultError
import com.oriolgomez.launchtype.vault.VaultSession
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The point of the whole vault: a folder written by the desktop app opens
 * here with the same master password.
 *
 * The fixture below is a real vault produced by `launchtype-core`'s own
 * `VaultSession` (at its test-only Argon2 cost, so the suite stays fast).
 * If the format ever drifts on either side, this is what fails.
 */
class VaultInteropTest {
    private val password = "correct horse battery"

    private val meta =
        "ewogICJ2ZXJzaW9uIjogMSwKICAia2RmIjogImFyZ29uMmlkIiwKICAibV9jb3N0IjogOCwKICAidF9jb3N0Ijog" +
            "MSwKICAicF9jb3N0IjogMSwKICAic2FsdCI6ICJ5aXBXK1c2R3Q1RHV6NmpMakNZSWVRPT0iLAogICJ3cmFwcGVk" +
            "X2tleSI6ICIvaFU4UW1CNFBKNUFOSG81eUI0cVJUOWNuT1Y3V3MxT2pPeHVuUUkyOUtVajZZNk5tdlBlWndnNGxk" +
            "VDF2WnAzSkxNa0sxSk4wSzhQc3k1SyIKfQ=="

    /** id to file contents, as the desktop app wrote them. */
    private val entries = listOf(
        "2feb3621-f822-4549-bf86-7b06924885e1" to
            ("TFRWMdy0oqU5BUb7vbydgIIWfh/P2aA+0sYvbVbYMXZHnxwdoVJv598hsikuj7YRE4/RhCsvx05JkFON/SqT" +
                "U/mOtAeJIRmPzWdhX3ygosH0nxWZ"),
        "0385904c-3225-4dcd-8abc-f5be54ad81a1" to
            ("TFRWMaCFDunKjQoNl6QzP5/KOT/ZK8dbwUji8VFOXnNJJtAzDrPdRCksMvcxnBFd9y2j7E7uz3viHaMBlm9R" +
                "wPj7CAVip563sRRCvPyWWMOY7VoK8Z8iWoySvn0diXI="),
        "f8e26416-1ebe-494c-81c0-1bb09fc9620d" to
            ("TFRWMWqpNwT9Ra/Ntx/07Ipg1ryF7j3aPJwLyc5j+nYGDEPpGqoRYh4a950fUY2WTtbE3gAX+Y56zA+hfJ9+" +
                "hyfRmMcRBbia7L2t3sXwhEEPvHikXTHVHLpjBPeAVUMmhLp7"),
    )

    /** Write the desktop vault out to a temp folder, exactly as copying the
     * folder off a Windows machine would. */
    private fun desktopVault(): File {
        val directory = Files.createTempDirectory("DesktopVault").toFile()
        File(directory, "vault.meta").writeBytes(Base64.getDecoder().decode(meta))
        for ((id, contents) in entries) {
            File(directory, "$id.enc").writeBytes(Base64.getDecoder().decode(contents))
        }
        return directory
    }

    @Test
    fun aVaultFromTheDesktopAppOpensWithTheSamePassword() = runBlocking<Unit> {
        val directory = desktopVault()
        try {
            val session = VaultSession(directory, lockAfterMinutes = 5)
            assertFalse(session.isNew, "the desktop's vault.meta is what makes it not new")

            session.unlock(password)
            assertEquals(listOf("bank", "github", "Ñandú café"), session.entries.map { it.name })
            assertEquals(listOf("", "gh", "ñ"), session.entries.map { it.shortcut })

            assertEquals("hunter2", session.secret(entries[0].first))
            assertEquals("1234-5678\nsecond line", session.secret(entries[1].first), "multi-line secrets survive the crossing")
            assertEquals("contraseña ✅", session.secret(entries[2].first), "and so does anything outside ASCII")
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun theWrongPasswordDoesNotOpenTheDesktopVault() = runBlocking<Unit> {
        val directory = desktopVault()
        try {
            val session = VaultSession(directory, lockAfterMinutes = 5)
            assertFailsWith<VaultError.WrongPassword> { session.unlock("correct horse batteryy") }
            assertFalse(session.isUnlocked)
        } finally {
            directory.deleteRecursively()
        }
    }

    /** Editing an imported entry has to keep it openable by the app it came
     * from, which means resealing it with the same vault key rather than a
     * new one. */
    @Test
    fun anImportedVaultCanBeAddedToAndEdited() = runBlocking<Unit> {
        val directory = desktopVault()
        try {
            val session = VaultSession(directory, lockAfterMinutes = 5)
            session.unlock(password)
            val added = session.save(id = null, name = "phone pin", shortcut = "pin", secret = "4821")
            session.save(id = entries[0].first, name = "github", shortcut = "gh", secret = "hunter3")

            session.lock()
            session.unlock(password)
            assertEquals(4, session.entries.size)
            assertEquals("4821", session.secret(added))
            assertEquals("hunter3", session.secret(entries[0].first))
            assertEquals("contraseña ✅", session.secret(entries[2].first), "the entries that were not touched still open")
        } finally {
            directory.deleteRecursively()
        }
    }

    /** What a vault written here looks like on disk: the shape the desktop
     * app parses. A vault that only this app can read would pass every other
     * test in the suite. */
    @Test
    fun aVaultWrittenHereHasTheFormatTheDesktopAppReads() = runBlocking<Unit> {
        val directory = Files.createTempDirectory("VaultFormat").toFile()
        try {
            val session = VaultSession(directory, lockAfterMinutes = 5, kdf = Argon2id.Parameters.WEAK)
            session.create(password)
            val id = session.save(id = null, name = "github", shortcut = "gh", secret = "hunter2")

            val json = Json.parseToJsonElement(File(directory, "vault.meta").readText()).jsonObject
            assertEquals(1, json["version"]!!.jsonPrimitive.int)
            assertEquals("argon2id", json["kdf"]!!.jsonPrimitive.content)
            assertEquals(8, json["m_cost"]!!.jsonPrimitive.int)
            assertEquals(1, json["t_cost"]!!.jsonPrimitive.int)
            assertEquals(1, json["p_cost"]!!.jsonPrimitive.int)
            val salt = Base64.getDecoder().decode(json["salt"]!!.jsonPrimitive.content)
            assertEquals(16, salt.size)
            val wrapped = Base64.getDecoder().decode(json["wrapped_key"]!!.jsonPrimitive.content)
            // 12-byte nonce, 32-byte key, 16-byte tag.
            assertEquals(60, wrapped.size)

            val entry = File(directory, "$id.enc").readBytes()
            assertEquals("LTV1", entry.copyOfRange(0, 4).toString(Charsets.UTF_8))
            assertTrue(entry.size > 4 + 12 + 16)
        } finally {
            directory.deleteRecursively()
        }
    }
}
