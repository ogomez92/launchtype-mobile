package com.oriolgomez.launchtype.crypto

/**
 * BLAKE2b (RFC 7693), unkeyed, with a variable digest length.
 *
 * The JDK has no BLAKE2, and Argon2 is defined entirely in terms of it, so
 * the vault has to bring its own. The desktop app derives its master key with
 * the same hash; every byte here exists to make a vault written on Windows
 * open on the phone, so this is a straight implementation of the spec with no
 * room for interpretation.
 */
class Blake2b(private val digestLength: Int) {
    private val h = IV.copyOf()
    private val buffer = ByteArray(BLOCK_LENGTH)
    private var bufferCount = 0

    /** Bytes absorbed so far, the `t` counter of the spec. A vault never
     * feeds it more than a few kilobytes, so the high half stays zero. */
    private var counter = 0L

    init {
        require(digestLength in 1..MAX_DIGEST_LENGTH) { "digest length out of range" }
        // Parameter block: digest length, no key, fanout 1, depth 1.
        h[0] = h[0] xor (0x0101_0000L xor digestLength.toLong())
    }

    fun update(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset) {
        var position = offset
        val end = offset + length
        while (position < end) {
            if (bufferCount == BLOCK_LENGTH) {
                // Never compress the final block here: finalization has to
                // flag it, so a full buffer waits until more input arrives.
                counter += BLOCK_LENGTH
                compress(last = false)
                bufferCount = 0
            }
            val take = minOf(BLOCK_LENGTH - bufferCount, end - position)
            System.arraycopy(bytes, position, buffer, bufferCount, take)
            bufferCount += take
            position += take
        }
    }

    /** The digest. Consumes the hasher: the state is wiped afterwards, since
     * what passed through it is password material. */
    fun finalize(): ByteArray {
        counter += bufferCount
        buffer.fill(0, bufferCount, BLOCK_LENGTH)
        compress(last = true)

        val digest = ByteArray(digestLength)
        for (index in 0 until digestLength) {
            digest[index] = (h[index / 8] ushr (8 * (index % 8))).toByte()
        }
        h.fill(0)
        buffer.fill(0)
        return digest
    }

    private fun compress(last: Boolean) {
        val m = LongArray(16)
        for (word in 0 until 16) {
            var value = 0L
            for (byte in 0 until 8) {
                value = value or ((buffer[word * 8 + byte].toLong() and 0xFF) shl (8 * byte))
            }
            m[word] = value
        }

        val v = LongArray(16)
        for (index in 0 until 8) {
            v[index] = h[index]
            v[index + 8] = IV[index]
        }
        v[12] = v[12] xor counter
        // v[13] ^= high half of the counter, which is always zero here.
        if (last) {
            v[14] = v[14].inv()
        }

        for (round in 0 until 12) {
            val s = SIGMA[round % 10]
            mix(v, 0, 4, 8, 12, m[s[0]], m[s[1]])
            mix(v, 1, 5, 9, 13, m[s[2]], m[s[3]])
            mix(v, 2, 6, 10, 14, m[s[4]], m[s[5]])
            mix(v, 3, 7, 11, 15, m[s[6]], m[s[7]])
            mix(v, 0, 5, 10, 15, m[s[8]], m[s[9]])
            mix(v, 1, 6, 11, 12, m[s[10]], m[s[11]])
            mix(v, 2, 7, 8, 13, m[s[12]], m[s[13]])
            mix(v, 3, 4, 9, 14, m[s[14]], m[s[15]])
        }

        for (index in 0 until 8) {
            h[index] = h[index] xor v[index] xor v[index + 8]
        }
        m.fill(0)
        v.fill(0)
    }

    companion object {
        /** The largest digest BLAKE2b produces. Argon2's `H'` chains hashes
         * of this size when it needs more. */
        const val MAX_DIGEST_LENGTH = 64

        private const val BLOCK_LENGTH = 128

        /** The SHA-512 initialization vector, which BLAKE2b reuses. */
        private val IV = longArrayOf(
            0x6a09e667f3bcc908uL.toLong(), 0xbb67ae8584caa73buL.toLong(),
            0x3c6ef372fe94f82buL.toLong(), 0xa54ff53a5f1d36f1uL.toLong(),
            0x510e527fade682d1uL.toLong(), 0x9b05688c2b3e6c1fuL.toLong(),
            0x1f83d9abfb41bd6buL.toLong(), 0x5be0cd19137e2179uL.toLong(),
        )

        /** The message-word permutation, one row per round. Rounds 10 and 11
         * reuse rows 0 and 1, which is why there are ten here and twelve
         * rounds above. */
        private val SIGMA = arrayOf(
            intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
            intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
            intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4),
            intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
            intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13),
            intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
            intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11),
            intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
            intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5),
            intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0),
        )

        /** The `G` mixing function of RFC 7693. */
        private fun mix(v: LongArray, a: Int, b: Int, c: Int, d: Int, x: Long, y: Long) {
            v[a] = v[a] + v[b] + x
            v[d] = (v[d] xor v[a]).rotateRight(32)
            v[c] = v[c] + v[d]
            v[b] = (v[b] xor v[c]).rotateRight(24)
            v[a] = v[a] + v[b] + y
            v[d] = (v[d] xor v[a]).rotateRight(16)
            v[c] = v[c] + v[d]
            v[b] = (v[b] xor v[c]).rotateRight(63)
        }

        /** One-shot hash of the concatenation of [parts], which is how Argon2
         * always uses it. */
        fun hash(digestLength: Int, vararg parts: ByteArray): ByteArray {
            val hasher = Blake2b(digestLength)
            for (part in parts) {
                hasher.update(part)
            }
            return hasher.finalize()
        }
    }
}
