package com.oriolgomez.launchtype.storage

import com.oriolgomez.launchtype.vault.VaultFile
import java.io.File

/**
 * Where the app's data lives. Everything the desktop app kept next to its
 * executable lives in one `Documents` folder here, inside the app's private
 * storage (encrypted at rest by the device), and travels in and out through
 * the backup zip and the vault folder import.
 */
class AppDirectories(
    val documents: File,
    /** Scratch space for zips on their way in or out. */
    val cache: File,
) {
    val snippets: File get() = File(documents, "snippets")

    /** The encrypted vault, portable in exactly the way the desktop app's is:
     * copy the folder over and the same master password opens it. */
    val vault: File get() = File(documents, VaultFile.DIRECTORY_NAME)

    val sounds: File get() = File(documents, "sounds")
}
