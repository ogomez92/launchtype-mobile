package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.model.AppSettings
import com.oriolgomez.launchtype.model.Mode
import com.oriolgomez.launchtype.storage.DataArchive
import com.oriolgomez.launchtype.vault.VaultFile
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The vault's edges outside the crypto: the mode trigger, the settings it
 * reads, and the checks a vault file has to pass before it is written into
 * Documents.
 */
class VaultModeTest {
    @Test
    fun asteriskSwitchesToVaultMode() {
        assertEquals(Mode.VAULT, Mode.forTrigger('*'))
        assertEquals('*', Mode.VAULT.triggerChar)
        // Every mode still owns its own character.
        assertEquals(Mode.entries.size, Mode.entries.map { it.triggerChar }.toSet().size)
    }

    @Test
    fun aSettingsFileFromBeforeTheVaultGetsTheVaultDefaults() {
        val settings = AppSettings.decode("""{"enable_sounds": true}""")
        assertEquals(AppSettings.DEFAULT_VAULT_LOCK_MINUTES, settings.vaultLockMinutes)
        assertEquals(AppSettings.DEFAULT_VAULT_CLIPBOARD_SECONDS, settings.vaultClipboardSeconds)
    }

    @Test
    fun theDesktopSettingsForTheVaultAreRead() {
        val settings = AppSettings.decode("""{"vault_lock_minutes": 0, "vault_clipboard_seconds": 90}""")
        assertEquals(0, settings.vaultLockMinutes, "0 means lock after every copy, not 'unset'")
        assertEquals(90, settings.vaultClipboardSeconds)
    }

    @Test
    fun theSeedSettingsFileIsReadAsTheDesktopWroteIt() {
        val settings = AppSettings.decode(
            """{"enable_sounds": true, "start_minimized": true, "command_sort_by_uses": true,
               "language": "system", "commands_file": "commands.json", "ssh_port": 22}""",
        )
        assertTrue(settings.enableSounds)
        assertTrue(settings.commandSortByUses)
        assertEquals("commands.json", settings.commandsFile)
        assertEquals("es", settings.emojiLanguage("es"))
        assertEquals("en", settings.emojiLanguage("de"))
    }

    @Test
    fun onlyRealEntryFilesAreRecognized() {
        val magic = "LTV1".toByteArray()
        val nonce = ByteArray(12)
        val ciphertextAndTag = ByteArray(17)
        assertTrue(VaultFile.looksLikeEntry(magic + nonce + ciphertextAndTag))

        // Right magic, but too short to hold a nonce, a tag and any content.
        assertFalse(VaultFile.looksLikeEntry(magic + nonce))
        assertFalse(VaultFile.looksLikeEntry(magic))
        // Something else entirely.
        assertFalse(VaultFile.looksLikeEntry(ByteArray(200) { 0x41 }))
        assertFalse(VaultFile.looksLikeEntry(ByteArray(0)))
    }

    /** A zip of the vault folder on its own must not have `vault/` stripped
     * as if it were a wrapper folder: that would scatter the entries into
     * Documents and leave the vault unopenable. */
    @Test
    fun aVaultFolderAtTheZipRootIsNotTreatedAsAWrapper() {
        val normalized = DataArchive.normalized(
            listOf("vault/vault.meta", "vault/2feb3621-f822-4549-bf86-7b06924885e1.enc"),
        )
        assertEquals(listOf("vault/vault.meta", "vault/2feb3621-f822-4549-bf86-7b06924885e1.enc"), normalized)
    }

    @Test
    fun aWholeBackupKeepsItsVaultFolder() {
        val normalized = DataArchive.normalized(
            listOf(
                "Launchtype/commands.json",
                "Launchtype/vault/vault.meta",
                "Launchtype/vault/2feb3621-f822-4549-bf86-7b06924885e1.enc",
            ),
        )
        assertEquals(
            listOf("commands.json", "vault/vault.meta", "vault/2feb3621-f822-4549-bf86-7b06924885e1.enc"),
            normalized,
        )
    }
}
