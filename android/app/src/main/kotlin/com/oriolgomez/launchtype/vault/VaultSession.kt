package com.oriolgomez.launchtype.vault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oriolgomez.launchtype.crypto.Argon2id
import com.oriolgomez.launchtype.crypto.KeyStretcher
import com.oriolgomez.launchtype.crypto.KotlinArgon2
import com.oriolgomez.launchtype.model.VaultEntry
import com.oriolgomez.launchtype.model.VaultEntryDraft
import com.oriolgomez.launchtype.model.VaultEntryKind
import com.oriolgomez.launchtype.storage.AtomicFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The encrypted vault behind `*` mode: passwords and other secrets living in
 * `Documents/vault` as AES-256-GCM `.enc` files that only exist in the clear
 * inside this process, for as long as the vault is unlocked.
 *
 * ## How it is keyed
 *
 * Two keys, not one. `vault/vault.meta` holds a random 32-byte *vault key*
 * wrapped with a *master key* that Argon2id stretches out of the master
 * password; the entries are sealed with the vault key. The indirection buys
 * two things: changing the master password rewrites one small file instead of
 * re-encrypting every entry, and the password itself is never the thing an
 * entry file was encrypted with.
 *
 * ## What an attacker with the folder learns
 *
 * Only how many entries there are and roughly how long each one is. An entry
 * file is named after a random uuid and holds nothing but a nonce and
 * ciphertext; the entry's *name* and shortcut are inside the sealed payload
 * along with the secret, because "amazon" or "work vpn" sitting in a file
 * name gives away most of what a password list is worth. The uuid is
 * authenticated as associated data, so entry files cannot be swapped around.
 *
 * ## Files and folders
 *
 * An entry can also hold a document, or a whole folder of them (as a zip).
 * The entry file stays as small as any other (it carries the original name,
 * the size, and a random key made for that one file) and the contents go in
 * `<uuid>.blob` next to it, sealed under that key; see [VaultBlob]. The only
 * way back out is [exportFile] to a place the user chose.
 *
 * The format is the desktop app's, exactly: a `vault` folder copied off a
 * Windows install opens here with the same master password, and one made here
 * opens there.
 */
class VaultSession(
    private val directory: File,
    /** Minutes of inactivity before the key is dropped; 0 additionally means
     * "lock the moment a secret has been copied" (see [locksOnUse]). */
    var lockAfterMinutes: Int,
    private val kdf: Argon2id.Parameters = Argon2id.Parameters.STRONG,
    /** What computes Argon2id: the native library on a device, the Kotlin
     * port in tests. Both give the same bytes for the same inputs. */
    private val stretcher: KeyStretcher = KotlinArgon2,
) {
    /** Entry names and shortcuts, sorted by name; empty while locked. */
    var entries: List<VaultEntry> by mutableStateOf(emptyList())
        private set

    var isUnlocked: Boolean by mutableStateOf(false)
        private set

    /** The vault key, in memory only, only while unlocked, and zeroed the
     * moment the vault locks. */
    private var key: ByteArray? = null
    private var lastUsed: Long? = null

    // State

    /** True when there is no vault yet, so the next visit asks for a master
     * password to create one. */
    val isNew: Boolean get() = !metaFile.exists()

    /** Whether the vault re-locks as soon as a secret has been copied. */
    val locksOnUse: Boolean get() = lockAfterMinutes == 0

    /** Encrypted entries sitting in the folder without the `vault.meta` that
     * holds the key to them. Normally zero; anything else means the key file
     * was lost or the folder was half-copied, and creating a fresh vault
     * would strand them, so the app says so before it does. */
    val orphanCount: Int get() = entryIds().size

    /** Drop the key and the entry list. Idempotent. */
    fun lock() {
        key?.fill(0)
        key = null
        isUnlocked = false
        entries = emptyList()
        lastUsed = null
    }

    /** Push the idle deadline out; called after every successful use. */
    fun touch(now: Long = System.currentTimeMillis()) {
        if (key != null) {
            lastUsed = now
        }
    }

    /**
     * Lock if the vault has gone untouched for the configured time. Returns
     * whether it locked, so the caller can react.
     *
     * A zero timeout means "lock after each copy", which the copy path does
     * itself; here it is read as one minute, so a vault unlocked and then
     * abandoned without copying anything still does not stay open.
     */
    fun expire(now: Long = System.currentTimeMillis()): Boolean {
        val last = lastUsed ?: return false
        val idle = maxOf(lockAfterMinutes, 1) * 60_000L
        if (now - last < idle) {
            return false
        }
        lock()
        return true
    }

    // Opening and closing

    /** Create the vault and unlock it. Fails if one is already there. */
    suspend fun create(password: String, now: Long = System.currentTimeMillis()) {
        if (!isNew) {
            throw VaultError.AlreadyExists()
        }
        if (password.length < MINIMUM_PASSWORD_LENGTH) {
            throw VaultError.PasswordTooShort()
        }
        makeDirectory()
        val vaultKey = ByteArray(VaultFile.KEY_LENGTH).also { random.nextBytes(it) }
        writeMeta(password, vaultKey)
        key = vaultKey
        isUnlocked = true
        entries = readEntries()
        lastUsed = now
    }

    /** Unwrap the vault key with [password] and read the entry list in. */
    suspend fun unlock(password: String, now: Long = System.currentTimeMillis()) {
        val vaultKey = unwrapKey(password)
        key?.fill(0)
        key = vaultKey
        isUnlocked = true
        entries = readEntries()
        lastUsed = now
    }

    /** Re-wrap the vault key under a new master password. The entries are not
     * touched: they were never encrypted with the password to begin with. */
    suspend fun changePassword(current: String, new: String) {
        if (new.length < MINIMUM_PASSWORD_LENGTH) {
            throw VaultError.PasswordTooShort()
        }
        val vaultKey = unwrapKey(current)
        try {
            writeMeta(new, vaultKey)
        } finally {
            vaultKey.fill(0)
        }
    }

    // Entries

    /** Decrypt one entry's secret. Reads the file each time rather than
     * holding secrets in the session, so an unlocked vault only ever has the
     * one being used in memory. */
    fun secret(id: String): String = readEntry(id).secret

    /** The stored name, shortcut, secret and kind, for the edit sheet. */
    fun draft(id: String): VaultEntryDraft {
        val data = readEntry(id)
        return VaultEntryDraft(id = id, name = data.name, shortcut = data.shortcut, secret = data.secret, kind = data.kind)
    }

    /**
     * Add (`id` = null) or overwrite a password or authenticator entry, and
     * return its id. Every write reseals with a fresh nonce.
     *
     * A null [kind] keeps the kind the entry already has (a password for a
     * new one), so an edit sheet that knows nothing of kinds cannot quietly
     * turn an authenticator into a password.
     *
     * Refuses with [VaultError.WrongKind] to save over a file or folder entry,
     * or to make one: this rewrites the whole payload, and on a file entry
     * that would throw away the only copy of its blob's key. Those come in
     * through [addFile] and are edited with [rename].
     */
    fun save(id: String?, name: String, shortcut: String, secret: String, kind: VaultEntryKind? = null): String {
        if (key == null) {
            throw VaultError.Locked()
        }
        val existing = id?.let { storedKind(it) }
        if (kind?.holdsFile == true || existing?.holdsFile == true) {
            throw VaultError.WrongKind()
        }
        val entryId = id ?: UUID.randomUUID().toString()
        val data = VaultFile.EntryData(
            name = name.trim(),
            shortcut = shortcut.trim().lowercase(),
            secret = secret,
            kind = kind ?: existing ?: VaultEntryKind.PASSWORD,
        )
        writeEntry(entryId, data)
        return entryId
    }

    /** Change an entry's name and shortcut and nothing else: how a file or
     * folder entry is edited, since there is no secret text to show. Every
     * other field, the blob's key above all, is carried over as it was. */
    fun rename(id: String, name: String, shortcut: String) {
        val data = readEntry(id)
        writeEntry(id, data.copy(name = name.trim(), shortcut = shortcut.trim().lowercase()))
    }

    /**
     * Delete an entry's file, and its blob if it has one. Unrecoverable,
     * which is why the UI asks first.
     *
     * The entry goes first: interrupted in between, what is left is a blob no
     * key will ever open again, rather than an entry whose contents are gone.
     * A blob that will not delete is left behind, as the desktop leaves it:
     * the entry is already gone, and failing now would report a deletion
     * that did happen as one that did not.
     */
    fun delete(id: String) {
        if (entries.none { it.id == id }) {
            throw VaultError.NoSuchEntry()
        }
        val file = entryFile(id)
        if (!file.delete() && file.exists()) {
            throw VaultError.Io("${file.name} could not be deleted.")
        }
        entries = entries.filterNot { it.id == id }
        blobFile(id).delete()
    }

    // Files

    /**
     * Put a copy of what [input] holds in the vault as a file entry, and
     * return its id. [originalName] is the document's own name (a display
     * name from the system picker), offered back when it is saved out again.
     *
     * [length], when the caller knows it, lets a file over the 200 MiB limit
     * be refused before a byte of it is read; without it the limit is
     * enforced as the bytes go by. Either way it is [VaultError.TooLarge].
     *
     * The blob is written first, under a temporary name and renamed into
     * place once it is complete, and the entry that holds its key second: so
     * the entry never exists without its blob, and a failure leaves nothing
     * behind. [input] is read to the end but not closed.
     */
    fun addFile(name: String, shortcut: String, originalName: String, input: InputStream, length: Long? = null): String {
        if (key == null) {
            throw VaultError.Locked()
        }
        if (length != null && length > VaultBlob.MAX_BYTES) {
            throw VaultError.TooLarge()
        }
        makeDirectory()
        val entryId = UUID.randomUUID().toString()
        val fileKey = ByteArray(VaultFile.KEY_LENGTH).also { random.nextBytes(it) }
        try {
            var size = 0L
            blobOperation("The file could not be added to the vault.") {
                AtomicFiles.write(blobFile(entryId)) { stream ->
                    val blob = VaultBlobWriter(stream, fileKey, entryId.toByteArray(Charsets.UTF_8))
                    input.copyTo(blob, VaultBlob.CHUNK)
                    blob.finish()
                    size = blob.bytesWritten
                }
            }
            val data = VaultFile.EntryData(
                name = name.trim(),
                shortcut = shortcut.trim().lowercase(),
                secret = "",
                kind = VaultEntryKind.FILE,
                file = VaultFile.StoredFile(
                    name = displayName(originalName),
                    size = size,
                    key = Base64.getEncoder().encodeToString(fileKey),
                ),
            )
            try {
                writeEntry(entryId, data)
            } catch (error: VaultError) {
                blobFile(entryId).delete()
                throw error
            }
            return entryId
        } finally {
            fileKey.fill(0)
        }
    }

    /**
     * Decrypt a file or folder entry's contents into [output] (which is
     * flushed but not closed), and return how many bytes that was. For a
     * folder those bytes are the zip of it, to be saved as a `.zip`.
     *
     * Only bytes whose chunk has already been authenticated ever reach
     * [output], but a blob damaged halfway through still throws
     * [VaultError.Damaged] after the first part has been written: the caller
     * must then delete whatever it was writing to rather than keep half a
     * document. A missing blob is [VaultError.Damaged] too.
     */
    fun exportFile(id: String, output: OutputStream): Long {
        val data = readEntry(id)
        if (!data.kind.holdsFile) {
            throw VaultError.WrongKind()
        }
        val fileKey = blobKey(data)
        try {
            return blobOperation("The file could not be read out of the vault.") {
                val stream = try {
                    FileInputStream(blobFile(id))
                } catch (error: FileNotFoundException) {
                    // An entry whose blob is missing is as broken as one
                    // whose blob is altered, and is reported the same way.
                    throw VaultBlob.DamagedException()
                }
                VaultBlobReader(stream, fileKey, id.toByteArray(Charsets.UTF_8)).use { blob ->
                    val count = blob.copyTo(output, VaultBlob.CHUNK)
                    output.flush()
                    count
                }
            }
        } finally {
            fileKey.fill(0)
        }
    }

    /** The name a file or folder entry had when it was added: what the save
     * dialog offers (a folder's without the `.zip` its export needs).
     * Reduced to a bare name, never a path. */
    fun originalName(id: String): String {
        val data = readEntry(id)
        if (!data.kind.holdsFile) {
            throw VaultError.WrongKind()
        }
        val file = data.file ?: throw VaultError.Damaged()
        return displayName(file.name)
    }

    // Authenticator codes

    /**
     * The current code of an authenticator entry, and the seconds it has
     * left. [VaultError.WrongKind] for any other kind of entry; a stored seed
     * that will not parse throws [Totp.TotpError], whose message says why.
     */
    fun totpCode(id: String, nowMillis: Long = System.currentTimeMillis()): TotpCode {
        val data = readEntry(id)
        if (data.kind != VaultEntryKind.TOTP) {
            throw VaultError.WrongKind()
        }
        val seconds = Math.floorDiv(nowMillis, 1000L)
        Totp.parse(data.secret).use { totp ->
            return TotpCode(code = totp.codeAt(seconds), secondsRemaining = totp.secondsRemaining(seconds))
        }
    }

    // Keys

    /** Derive the master key from [password] and unwrap the vault key with it. */
    private suspend fun unwrapKey(password: String): ByteArray {
        val raw = try {
            metaFile.readBytes()
        } catch (error: IOException) {
            throw VaultError.Io(error.message ?: "vault.meta could not be read.")
        }
        val meta = try {
            json.decodeFromString(VaultFile.Meta.serializer(), raw.toString(Charsets.UTF_8))
        } catch (error: Exception) {
            throw VaultError.Damaged()
        }
        val salt = decodeBase64(meta.salt) ?: throw VaultError.Damaged()
        val wrapped = decodeBase64(meta.wrappedKey) ?: throw VaultError.Damaged()
        // The vault's own recorded cost, not this session's: raising the cost
        // must never orphan a vault made under the old one.
        val master = deriveMasterKey(password, salt, meta.parameters)
        try {
            val plain = open(wrapped, master, VaultFile.META_ASSOCIATED_DATA) { VaultError.WrongPassword() }
            if (plain.size != VaultFile.KEY_LENGTH) {
                plain.fill(0)
                throw VaultError.Damaged()
            }
            return plain
        } finally {
            master.fill(0)
        }
    }

    /** Wrap [vaultKey] under a master key freshly derived from [password] (new
     * salt every time) and write `vault.meta`. */
    private suspend fun writeMeta(password: String, vaultKey: ByteArray) {
        val salt = ByteArray(VaultFile.SALT_LENGTH).also { random.nextBytes(it) }
        val master = deriveMasterKey(password, salt, kdf)
        val wrapped = try {
            seal(vaultKey, master, VaultFile.META_ASSOCIATED_DATA)
        } finally {
            master.fill(0)
        }
        val meta = VaultFile.Meta.of(kdf, salt, wrapped)
        // Indented, with the base64 left alone, so the file reads like the
        // desktop app's. The desktop parses the keys, not their order.
        val text = prettyJson.encodeToString(VaultFile.Meta.serializer(), meta)
        makeDirectory()
        write(text.toByteArray(Charsets.UTF_8), metaFile)
    }

    /** Stretch the master password. Argon2id at the shipped cost allocates
     * 256 MiB and runs for seconds, so it happens off the main thread. */
    private suspend fun deriveMasterKey(password: String, salt: ByteArray, parameters: Argon2id.Parameters): ByteArray {
        val passwordBytes = password.toByteArray(Charsets.UTF_8)
        val derived = withContext(Dispatchers.Default) {
            try {
                stretcher.stretch(passwordBytes, salt, parameters, VaultFile.KEY_LENGTH)
            } finally {
                passwordBytes.fill(0)
            }
        }
        // Only reachable from cost parameters Argon2 does not define, which
        // means a `vault.meta` that has been damaged or edited.
        return derived ?: throw VaultError.Damaged()
    }

    // Sealing

    /** Seal [plaintext], returning `nonce || ciphertext || tag`, the layout
     * the desktop app's `aes-gcm` crate writes. */
    private fun seal(plaintext: ByteArray, key: ByteArray, aad: ByteArray): ByteArray {
        val nonce = ByteArray(VaultFile.NONCE_LENGTH).also { random.nextBytes(it) }
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(VaultFile.TAG_LENGTH * 8, nonce))
            cipher.updateAAD(aad)
            return nonce + cipher.doFinal(plaintext)
        } catch (error: GeneralSecurityException) {
            throw VaultError.Damaged()
        }
    }

    /** The inverse of [seal]. A failed tag check is reported as whatever
     * [onTagFailure] makes, because the same AEAD failure means "you typed
     * the wrong password" when unwrapping the vault key and "this file has
     * been altered" for an entry. */
    private fun open(sealed: ByteArray, key: ByteArray, aad: ByteArray, onTagFailure: () -> VaultError): ByteArray {
        if (sealed.size < VaultFile.NONCE_LENGTH + VaultFile.TAG_LENGTH) {
            throw VaultError.Damaged()
        }
        val nonce = sealed.copyOfRange(0, VaultFile.NONCE_LENGTH)
        val body = sealed.copyOfRange(VaultFile.NONCE_LENGTH, sealed.size)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(VaultFile.TAG_LENGTH * 8, nonce))
            cipher.updateAAD(aad)
            return cipher.doFinal(body)
        } catch (error: AEADBadTagException) {
            throw onTagFailure()
        } catch (error: GeneralSecurityException) {
            throw VaultError.Damaged()
        }
    }

    // Files

    private val metaFile: File get() = File(directory, VaultFile.META_NAME)

    private fun entryFile(id: String): File = File(directory, "$id.${VaultFile.ENTRY_EXTENSION}")

    private fun blobFile(id: String): File = File(directory, "$id.${VaultFile.BLOB_EXTENSION}")

    /** Seal [data] into the entry file for [id] and update the list to match.
     * Every write reseals with a fresh nonce. */
    private fun writeEntry(id: String, data: VaultFile.EntryData) {
        val key = this.key ?: throw VaultError.Locked()
        val plaintext = json.encodeToString(VaultFile.EntryData.serializer(), data).toByteArray(Charsets.UTF_8)
        val sealed = try {
            seal(plaintext, key, id.toByteArray(Charsets.UTF_8))
        } finally {
            plaintext.fill(0)
        }
        makeDirectory()
        write(VaultFile.MAGIC + sealed, entryFile(id))

        val entry = VaultEntry(id = id, name = data.name, shortcut = data.shortcut, kind = data.kind)
        val updated = entries.toMutableList()
        val existing = updated.indexOfFirst { it.id == id }
        if (existing >= 0) {
            updated[existing] = entry
        } else {
            updated.add(entry)
        }
        entries = sorted(updated)
    }

    /** The kind of the entry already stored under [id], or null when there is
     * none that opens. The list answers for every entry the unlock could
     * read; the file itself is asked only about one that is not on it. */
    private fun storedKind(id: String): VaultEntryKind? {
        entries.firstOrNull { it.id == id }?.let { return it.kind }
        return try {
            readEntry(id).kind
        } catch (error: VaultError.NoSuchEntry) {
            null
        } catch (error: VaultError.Damaged) {
            null
        }
    }

    /** The blob key out of a file or folder entry's payload. */
    private fun blobKey(data: VaultFile.EntryData): ByteArray {
        val file = data.file ?: throw VaultError.Damaged()
        val key = decodeBase64(file.key) ?: throw VaultError.Damaged()
        if (key.size != VaultFile.KEY_LENGTH) {
            key.fill(0)
            throw VaultError.Damaged()
        }
        return key
    }

    /** Run a blob read or write, turning the stream errors [VaultBlob]
     * raises (IOExceptions, so they pass through stream copies) back into
     * the vault's own. */
    private inline fun <T> blobOperation(failure: String, block: () -> T): T = try {
        block()
    } catch (error: VaultBlob.DamagedException) {
        throw VaultError.Damaged()
    } catch (error: VaultBlob.TooLargeException) {
        throw VaultError.TooLarge()
    } catch (error: IOException) {
        throw VaultError.Io(error.message ?: failure)
    }

    /** The uuids of every `.enc` file in the vault folder. */
    private fun entryIds(): List<String> {
        val files = directory.listFiles() ?: return emptyList()
        return files
            .filter { it.isFile && !it.name.startsWith(".") && it.extension == VaultFile.ENTRY_EXTENSION }
            .map { it.nameWithoutExtension }
            .sorted()
    }

    private fun readEntry(id: String): VaultFile.EntryData {
        val key = this.key ?: throw VaultError.Locked()
        val file = entryFile(id)
        val raw = try {
            file.readBytes()
        } catch (error: IOException) {
            if (!file.exists()) {
                throw VaultError.NoSuchEntry()
            }
            throw VaultError.Io(error.message ?: "${file.name} could not be read.")
        }
        if (!VaultFile.looksLikeEntry(raw)) {
            throw VaultError.Damaged()
        }
        // The uuid is authenticated, so an entry file renamed onto another
        // entry's name fails here rather than impersonating it.
        val plain = open(
            raw.copyOfRange(VaultFile.MAGIC.size, raw.size),
            key,
            id.toByteArray(Charsets.UTF_8),
        ) { VaultError.Damaged() }
        try {
            return json.decodeFromString(VaultFile.EntryData.serializer(), plain.toString(Charsets.UTF_8))
        } catch (error: Exception) {
            throw VaultError.Damaged()
        } finally {
            plain.fill(0)
        }
    }

    /** Decrypt every entry in the folder for its name and shortcut. A file
     * that will not open is skipped rather than failing the unlock: one
     * damaged entry must not take the rest of the vault down with it. */
    private fun readEntries(): List<VaultEntry> {
        val found = entryIds().mapNotNull { id ->
            val data = try {
                readEntry(id)
            } catch (error: VaultError) {
                return@mapNotNull null
            }
            VaultEntry(id = id, name = data.name, shortcut = data.shortcut, kind = data.kind)
        }
        return sorted(found)
    }

    private fun makeDirectory() {
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw VaultError.Io("The vault folder could not be created.")
        }
    }

    private fun write(data: ByteArray, file: File) {
        try {
            AtomicFiles.write(file, data)
        } catch (error: IOException) {
            throw VaultError.Io(error.message ?: "${file.name} could not be written.")
        }
    }

    companion object {
        /** Master passwords shorter than this are refused outright. Everything
         * in the vault is only ever as strong as this one string. */
        const val MINIMUM_PASSWORD_LENGTH = 8

        private val random = SecureRandom()
        private val json = Json { ignoreUnknownKeys = true }
        private val prettyJson = Json { prettyPrint = true }

        private fun decodeBase64(text: String): ByteArray? = try {
            Base64.getDecoder().decode(text)
        } catch (error: IllegalArgumentException) {
            null
        }

        /** The last part of a path, or a stand-in for a name that has none.
         * Both separators count: the name may have come from Windows. */
        internal fun displayName(name: String): String {
            val last = name.substringAfterLast('/').substringAfterLast('\\')
            return if (last.isEmpty() || last == "." || last == "..") "vault item" else last
        }

        /** By name, case-insensitively, with the id breaking ties so the list
         * order is stable across unlocks. */
        private fun sorted(entries: List<VaultEntry>): List<VaultEntry> =
            entries.sortedWith(compareBy({ it.name.lowercase() }, { it.id }))
    }
}
