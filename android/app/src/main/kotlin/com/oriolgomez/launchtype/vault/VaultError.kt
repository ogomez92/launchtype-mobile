package com.oriolgomez.launchtype.vault

/** Everything that can go wrong with the vault, in the desktop app's terms. */
sealed class VaultError(message: String) : Exception(message) {
    /** The master key did not unwrap the vault key: the password is wrong (or
     * `vault.meta` belongs to a different vault). */
    class WrongPassword : VaultError("That is not the master password.")

    /** A file is not a vault file, or has been altered since it was written. */
    class Damaged : VaultError("That vault file is damaged, or is not a vault file.")

    /** An operation that needs the key was attempted while locked. */
    class Locked : VaultError("The vault is locked.")

    class NoSuchEntry : VaultError("That entry is no longer in the vault.")

    /** Creating a vault where one already exists. Refused rather than obliged:
     * a second `vault.meta` would hold a different vault key, and every entry
     * written under the first one would become unopenable. */
    class AlreadyExists : VaultError("There is already a vault in that folder.")

    class PasswordTooShort : VaultError(
        "The master password must be at least ${VaultSession.MINIMUM_PASSWORD_LENGTH} characters long.",
    )

    /** A file or folder over [VaultBlob.MAX_BYTES] (200 MiB). */
    class TooLarge : VaultError("That is too large to keep in the vault: the limit is 200 MB.")

    /** Asking a password entry for a file, or the other way round; and
     * saving over a file or folder entry, which would drop the only copy of
     * its blob's key. */
    class WrongKind : VaultError("That entry does not hold that kind of thing.")

    class Io(message: String) : VaultError(message)
}
