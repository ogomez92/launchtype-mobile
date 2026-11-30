package com.oriolgomez.launchtype.vault

import com.oriolgomez.launchtype.crypto.Argon2id
import com.oriolgomez.launchtype.model.VaultEntryKind
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Base64

/**
 * The on-disk shapes of the vault, which are the desktop app's and must stay
 * byte-compatible with it: a vault folder copied from Windows has to open
 * here, and one made here has to open there.
 */
object VaultFile {
    /** The vault folder, inside Documents. */
    const val DIRECTORY_NAME = "vault"

    /** Holds the wrapped vault key. Its absence is what "the vault has not
     * been set up yet" means. */
    const val META_NAME = "vault.meta"

    const val ENTRY_EXTENSION = "enc"

    /** The sealed contents of a file or folder entry, `<uuid>.blob`. A
     * different extension from [ENTRY_EXTENSION], so nothing that lists
     * entries ever mistakes one for an entry. */
    const val BLOB_EXTENSION = "blob"

    /** First four bytes of every entry file, so a truncated or unrelated file
     * is rejected before anything is fed to the cipher. */
    val MAGIC: ByteArray = "LTV1".toByteArray(Charsets.UTF_8)

    /** Associated data for the wrapped vault key: it is not an entry, so it
     * must not be interchangeable with one. */
    val META_ASSOCIATED_DATA: ByteArray = "launchtype-vault-key".toByteArray(Charsets.UTF_8)

    const val KEY_LENGTH = 32
    const val SALT_LENGTH = 16
    const val NONCE_LENGTH = 12
    const val TAG_LENGTH = 16

    /** `vault/vault.meta`. Field names and order are the desktop app's. */
    @Serializable
    data class Meta(
        val version: Int,
        val kdf: String,
        @SerialName("m_cost") val mCost: Int,
        @SerialName("t_cost") val tCost: Int,
        @SerialName("p_cost") val pCost: Int,
        /** Argon2id salt, base64. */
        val salt: String,
        /** nonce + sealed vault key, base64. */
        @SerialName("wrapped_key") val wrappedKey: String,
    ) {
        val parameters: Argon2id.Parameters
            get() = Argon2id.Parameters(memoryKiB = mCost, iterations = tCost, parallelism = pCost)

        companion object {
            fun of(parameters: Argon2id.Parameters, salt: ByteArray, wrappedKey: ByteArray) = Meta(
                version = 1,
                kdf = "argon2id",
                mCost = parameters.memoryKiB,
                tCost = parameters.iterations,
                pCost = parameters.parallelism,
                salt = Base64.getEncoder().encodeToString(salt),
                wrappedKey = Base64.getEncoder().encodeToString(wrappedKey),
            )
        }
    }

    /**
     * The sealed payload of an entry file.
     *
     * Encoded field for field as the desktop app's serde writes it, `kind`
     * always and `file` only when there is one, so a password entry sealed
     * here is the same JSON the desktop would have sealed. Every field the
     * desktop knows has to be here, too: a field this class lacked would be
     * dropped the first time the entry was re-saved, and for `file` that
     * means throwing away the only copy of the blob's key.
     */
    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    data class EntryData(
        val name: String,
        /** The desktop app defaults a missing shortcut rather than failing. */
        @EncodeDefault val shortcut: String = "",
        val secret: String,
        /** Absent in vaults written before authenticator entries existed. */
        @EncodeDefault val kind: VaultEntryKind = VaultEntryKind.PASSWORD,
        /** Only on file and folder entries; left out of every other entry. */
        val file: StoredFile? = null,
    )

    /** What a file or folder entry knows about its blob. */
    @Serializable
    data class StoredFile(
        /** The file's or folder's name when it was added, offered back as the
         * name to save it under. */
        val name: String,
        /** Plaintext bytes in the blob (the zip's, for a folder). */
        val size: Long,
        /** The blob's own AES-256 key, base64. It lives only here, inside the
         * sealed entry, so the blob opens only through its entry. */
        val key: String,
    )

    /** Whether [data] could be a vault entry file at all: the check the zip
     * importer runs before writing one into Documents. */
    fun looksLikeEntry(data: ByteArray): Boolean {
        // Magic, a 12-byte nonce and a 16-byte tag, so anything this short
        // cannot be an entry whatever it claims.
        if (data.size <= MAGIC.size + NONCE_LENGTH + TAG_LENGTH) {
            return false
        }
        for (index in MAGIC.indices) {
            if (data[index] != MAGIC[index]) {
                return false
            }
        }
        return true
    }

    /** Whether [data] starts like a `<uuid>.blob`: the check the importers run
     * before copying one in. Only the magic and the minimum length can be
     * checked without the entry that holds the blob's key. */
    fun looksLikeBlob(data: ByteArray): Boolean = VaultBlob.looksLikeBlob(data)
}
