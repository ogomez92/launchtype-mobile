package com.oriolgomez.launchtype.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What kind of thing an entry holds, which decides what activating it does:
 * copy the stored text, copy the six digits derived from it, or save a copy
 * of a document or folder somewhere.
 *
 * Stored inside the sealed entry as the desktop app spells it (lowercase).
 * An entry written before kinds existed has none and reads as a password; a
 * kind this version does not know (one a newer desktop added) makes the
 * entry unreadable, and it is left out of the list rather than failing the
 * unlock, exactly as the desktop app treats it.
 */
@Serializable
enum class VaultEntryKind {
    @SerialName("password") PASSWORD,

    /** The secret is an `otpauth://` URI, a `steam://` seed or a bare base32
     * seed; see [com.oriolgomez.launchtype.vault.Totp]. */
    @SerialName("totp") TOTP,

    /** A document, kept in the entry's `<uuid>.blob`. */
    @SerialName("file") FILE,

    /** A folder, kept in the entry's `<uuid>.blob` as a zip of it. */
    @SerialName("folder") FOLDER,
    ;

    /** Whether the entry's contents are a blob rather than its secret text. */
    val holdsFile: Boolean get() = this == FILE || this == FOLDER
}

/**
 * One entry of the encrypted vault as the results list knows it.
 *
 * Deliberately has no secret: rows are rebuilt on every keystroke and read
 * out by the screen reader, so the secret is decrypted only when a row is
 * actually activated, one at a time.
 */
data class VaultEntry(
    /** The uuid naming the entry's `.enc` file. */
    val id: String,
    val name: String,
    /** Optional lowercase shortcut; an exact match jumps straight to the entry. */
    val shortcut: String,
    val kind: VaultEntryKind = VaultEntryKind.PASSWORD,
) {
    /** The row label, in the same shape as a command row, saying what the
     * entry is when activating it does something other than copy a password. */
    val label: String
        get() {
            val base = if (shortcut.isEmpty()) name else "$name ($shortcut)"
            return when (kind) {
                VaultEntryKind.PASSWORD -> base
                VaultEntryKind.TOTP -> "$base, authenticator"
                VaultEntryKind.FILE -> "$base, file"
                VaultEntryKind.FOLDER -> "$base, folder"
            }
        }
}

/**
 * What the add/edit sheet reads and writes: an entry with its secret, which
 * only exists while that sheet is up.
 *
 * [id] is null for a new entry and the existing uuid when editing, so saving
 * replaces the entry rather than making a second one.
 */
data class VaultEntryDraft(
    val id: String? = null,
    val name: String = "",
    val shortcut: String = "",
    val secret: String = "",
    /** Only ever a password or an authenticator: file and folder entries are
     * renamed, never edited through the sheet. */
    val kind: VaultEntryKind = VaultEntryKind.PASSWORD,
)

/**
 * A vault row that does something rather than holding a secret.
 *
 * The locked vault shows exactly one of these, so there is always something
 * to activate and never a dead end; the rest sit at the bottom of an unlocked
 * vault's list, and only when nothing has been typed, so they never come
 * between the user and the entry they are looking for.
 */
enum class VaultAction(val id: String, val label: String) {
    CREATE("create", "Set up the vault: choose a master password"),
    UNLOCK("unlock", "Unlock the vault"),
    LOCK("lock", "Lock the vault now"),
    ADD("add", "The vault is empty. Activate this row to put a secret in it."),
    CHANGE_PASSWORD("changePassword", "Change the master password"),
}

/** A file or folder entry on its way out, and the name to offer for it. */
data class VaultSaveRequest(val entry: VaultEntry, val fileName: String)
