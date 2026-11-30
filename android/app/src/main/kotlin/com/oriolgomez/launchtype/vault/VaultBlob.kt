package com.oriolgomez.launchtype.vault

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The contents of a file or folder kept in the vault: `vault/<uuid>.blob`,
 * byte for byte the desktop app's `vault_blob` format.
 *
 * An entry file has to stay small (every one of them is decrypted on unlock
 * just to read its name), so a document's bytes live next to it in a blob of
 * their own, sealed under a random key that exists nowhere but inside that
 * entry's sealed payload.
 *
 * ## Format
 *
 * `LTB1`, a 7-byte random nonce prefix, then the contents cut into 64 KiB
 * chunks, each sealed with AES-256-GCM and followed by its tag. The nonce of
 * a chunk is the prefix, its big-endian counter and a flag byte that is 1 on
 * the last chunk only (the STREAM construction), and the entry's uuid is the
 * associated data of every chunk. So:
 *
 * - chunks cannot be reordered, dropped, or taken from another blob;
 * - cutting a blob short is caught, because whatever chunk ends up last was
 *   not sealed as the last one;
 * - memory stays at one chunk however big the file is.
 *
 * The last chunk is the one holding the final bytes, full or not; only an
 * empty file ends in an empty chunk (a lone tag). A file that is an exact
 * multiple of 64 KiB therefore ends on a full chunk flagged last, not on an
 * extra empty one, and the reader must accept exactly that.
 */
object VaultBlob {
    /** First four bytes of every blob. */
    val MAGIC: ByteArray = "LTB1".toByteArray(Charsets.US_ASCII)
    const val PREFIX_LENGTH = 7
    const val TAG_LENGTH = 16
    const val HEADER_LENGTH = 4 + PREFIX_LENGTH

    /** Plaintext bytes per chunk. */
    const val CHUNK = 64 * 1024

    /** One sealed chunk on disk: the ciphertext and its tag. */
    const val FRAME = CHUNK + TAG_LENGTH

    /** The smallest blob there is: the header and an empty file's lone tag. */
    const val MIN_LENGTH = HEADER_LENGTH + TAG_LENGTH

    /** The most a blob may hold, as on the desktop. A vault is a folder that
     * gets copied and synced around; this stops a stray disk image from
     * landing in it by accident. */
    const val MAX_BYTES: Long = 200L * 1024 * 1024

    /** A blob that is not one, or has been altered. An [IOException] so it
     * travels through stream copies; the session turns it back into
     * [VaultError.Damaged]. */
    class DamagedException : IOException("damaged vault blob")

    /** More than [MAX_BYTES] written; the session reports [VaultError.TooLarge]. */
    class TooLargeException : IOException("too large for the vault")

    /** Whether [head] (a whole blob, or at least its first [MIN_LENGTH] bytes)
     * starts like a blob. Without the key nothing more can be checked. */
    fun looksLikeBlob(head: ByteArray): Boolean {
        if (head.size < MIN_LENGTH) {
            return false
        }
        return MAGIC.indices.all { head[it] == MAGIC[it] }
    }

    internal fun chunkNonce(prefix: ByteArray, counter: Long, last: Boolean): ByteArray {
        val nonce = ByteArray(12)
        prefix.copyInto(nonce, 0, 0, PREFIX_LENGTH)
        nonce[7] = (counter ushr 24).toByte()
        nonce[8] = (counter ushr 16).toByte()
        nonce[9] = (counter ushr 8).toByte()
        nonce[10] = counter.toByte()
        nonce[11] = if (last) 1 else 0
        return nonce
    }

    /** The counter is a u32 on the desktop; one past it would wrap, and a
     * wrapped counter would reuse a nonce. */
    internal const val MAX_COUNTER = 0xFFFF_FFFFL

    internal fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, aad: ByteArray): Cipher {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_LENGTH * 8, nonce))
        cipher.updateAAD(aad)
        return cipher
    }

    internal val random = SecureRandom()
}

/**
 * Encrypts everything written to it into [inner]. Nothing is complete until
 * [finish] seals the last chunk: a writer closed without it leaves a blob
 * that will never open, which is the point, because a half-written file must
 * not pass for a whole one. [close] therefore does not finish; it only closes
 * [inner].
 */
class VaultBlobWriter(
    private val inner: OutputStream,
    private val key: ByteArray,
    private val aad: ByteArray,
) : OutputStream() {
    private val prefix = ByteArray(VaultBlob.PREFIX_LENGTH).also { VaultBlob.random.nextBytes(it) }
    private var counter = 0L

    /** Plaintext waiting to be sealed. Allocated once and wiped after every
     * chunk, so the clear text of the file is never more than one chunk. */
    private val chunk = ByteArray(VaultBlob.CHUNK)
    private var filled = 0
    private var finished = false

    /** Plaintext bytes written so far. */
    var bytesWritten: Long = 0
        private set

    init {
        require(key.size == 32) { "AES-256 takes a 32-byte key" }
        inner.write(VaultBlob.MAGIC)
        inner.write(prefix)
    }

    override fun write(b: Int) {
        write(byteArrayOf(b.toByte()), 0, 1)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        check(!finished) { "the blob is already finished" }
        if (bytesWritten + len > VaultBlob.MAX_BYTES) {
            throw VaultBlob.TooLargeException()
        }
        var offset = off
        var rest = len
        while (rest > 0) {
            // A full chunk is only sealed once more data turns up, because
            // until then it might be the last one.
            if (filled == VaultBlob.CHUNK) {
                sealChunk(last = false)
            }
            val take = minOf(VaultBlob.CHUNK - filled, rest)
            b.copyInto(chunk, filled, offset, offset + take)
            filled += take
            offset += take
            rest -= take
        }
        bytesWritten += len
    }

    /** Does not seal anything: a partial chunk sealed here would have to be
     * the last. */
    override fun flush() {}

    /** Seal the last chunk (empty only if nothing was written at all) and
     * flush [inner]. [inner] is left open. */
    fun finish() {
        check(!finished) { "the blob is already finished" }
        sealChunk(last = true)
        finished = true
        inner.flush()
    }

    override fun close() {
        chunk.fill(0)
        inner.close()
    }

    private fun sealChunk(last: Boolean) {
        val nonce = VaultBlob.chunkNonce(prefix, counter, last)
        val sealed = try {
            VaultBlob.cipher(Cipher.ENCRYPT_MODE, key, nonce, aad).doFinal(chunk, 0, filled)
        } catch (error: GeneralSecurityException) {
            throw IOException("the vault blob could not be sealed", error)
        }
        inner.write(sealed)
        chunk.fill(0, 0, filled)
        filled = 0
        if (counter == VaultBlob.MAX_COUNTER) {
            throw VaultBlob.TooLargeException()
        }
        counter += 1
    }
}

/**
 * Decrypts a blob as it is read. Every byte it hands out comes from a chunk
 * whose tag has already checked out, and it reports the end only after the
 * chunk sealed as the last one, so a truncated blob is an error
 * ([VaultBlob.DamagedException]) rather than a short file.
 *
 * The header is read and checked on construction.
 */
class VaultBlobReader(
    private val inner: InputStream,
    private val key: ByteArray,
    private val aad: ByteArray,
) : InputStream() {
    private val prefix = ByteArray(VaultBlob.PREFIX_LENGTH)
    private var counter = 0L

    /** The frame being read: one byte longer than a frame, to look past its
     * end and so know whether it is the last. */
    private val frame = ByteArray(VaultBlob.FRAME + 1)

    /** The current chunk's plaintext, and how much of it has been handed out. */
    private var plain = ByteArray(0)
    private var position = 0

    /** The byte read past the end of the previous frame, proving it was not
     * the last; -1 when there is none. */
    private var carry = -1
    private var done = false

    init {
        val header = ByteArray(VaultBlob.HEADER_LENGTH)
        if (readFull(header, 0, header.size) < header.size) {
            throw VaultBlob.DamagedException()
        }
        if (VaultBlob.MAGIC.indices.any { header[it] != VaultBlob.MAGIC[it] }) {
            throw VaultBlob.DamagedException()
        }
        header.copyInto(prefix, 0, VaultBlob.MAGIC.size, VaultBlob.HEADER_LENGTH)
    }

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) == -1) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) {
            return 0
        }
        while (true) {
            if (position < plain.size) {
                val count = minOf(plain.size - position, len)
                plain.copyInto(b, off, position, position + count)
                position += count
                return count
            }
            if (done) {
                return -1
            }
            nextFrame()
        }
    }

    override fun close() {
        plain.fill(0)
        frame.fill(0)
        inner.close()
    }

    private fun nextFrame() {
        plain.fill(0)
        plain = ByteArray(0)
        position = 0
        var length = 0
        if (carry >= 0) {
            frame[0] = carry.toByte()
            length = 1
            carry = -1
        }
        length += readFull(frame, length, frame.size - length)

        val last = length <= VaultBlob.FRAME
        if (!last) {
            carry = frame[VaultBlob.FRAME].toInt() and 0xFF
            length = VaultBlob.FRAME
        }
        if (length < VaultBlob.TAG_LENGTH) {
            throw VaultBlob.DamagedException()
        }
        val nonce = VaultBlob.chunkNonce(prefix, counter, last)
        plain = try {
            VaultBlob.cipher(Cipher.DECRYPT_MODE, key, nonce, aad).doFinal(frame, 0, length)
        } catch (error: GeneralSecurityException) {
            // AEADBadTagException and every other refusal alike: a blob
            // that does not open is damaged, whatever the cipher calls it.
            throw VaultBlob.DamagedException()
        }
        if (counter == VaultBlob.MAX_COUNTER) {
            throw VaultBlob.DamagedException()
        }
        counter += 1
        done = last
    }

    /** `read` until [length] bytes are in or the stream runs dry. */
    private fun readFull(buffer: ByteArray, offset: Int, length: Int): Int {
        var filled = 0
        while (filled < length) {
            val count = inner.read(buffer, offset + filled, length - filled)
            if (count < 0) {
                break
            }
            filled += count
        }
        return filled
    }
}
