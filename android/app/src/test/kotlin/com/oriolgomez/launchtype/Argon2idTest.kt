package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.crypto.Argon2id
import com.oriolgomez.launchtype.crypto.Blake2b
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The vault's key derivation, checked against the published vectors rather
 * than against itself: an Argon2id that is subtly wrong would still round
 * trip perfectly here and open nothing that came from the desktop app.
 */
class Argon2idTest {
    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    /** RFC 9106, section 5.3: the Argon2id test vector, secret and
     * associated data included. */
    @Test
    fun matchesTheRfc9106TestVector() {
        val tag = Argon2id.hash(
            password = ByteArray(32) { 0x01 },
            salt = ByteArray(16) { 0x02 },
            parameters = Argon2id.Parameters(memoryKiB = 32, iterations = 3, parallelism = 4),
            length = 32,
            secret = ByteArray(8) { 0x03 },
            associatedData = ByteArray(12) { 0x04 },
        )
        assertNotNull(tag)
        assertEquals("0d640df58d78766c08c037a34a8b53c9d01ef0452d75b65eb52520e96b01e659", hex(tag))
    }

    /** RFC 7693 appendix A: BLAKE2b-512 of "abc". */
    @Test
    fun blake2bMatchesItsOwnVector() {
        val digest = Blake2b.hash(64, "abc".toByteArray())
        assertEquals(
            "ba80a53f981c4d0d6a2797b69f12f6e94c212f14685ac4b74b12bb6fdbffa2d1" +
                "7d87c5392aab792dc252d5de4533cc9518d38aa8dbf1925ab92386edd4009923",
            hex(digest),
        )
    }

    /** The empty-input vector, which catches an off-by-one in the block
     * padding that "abc" is too short to expose. */
    @Test
    fun blake2bHashesEmptyInput() {
        val digest = Blake2b.hash(64, ByteArray(0))
        assertEquals(
            "786a02f742015903c6c6fd852552d272912f4740e15847618a86e217f71f5419" +
                "d25e1031afee585313896444934eb04b903a685b1448b755d56f701afe9be2ce",
            hex(digest),
        )
    }

    /** More than one block of input, to prove the counter and the last-block
     * flag are handled where it matters: 300 bytes of "a", which is two full
     * blocks and a part. */
    @Test
    fun blake2bHashesMoreThanOneBlock() {
        val digest = Blake2b.hash(64, ByteArray(300) { 0x61 })
        assertEquals(
            "a2ff3040eda405b929c2fc2fd93e8add6ac3bb5369b679bae170ac6956863ca0" +
                "06285f132a868000fc3fae5bc696e5d17fe3fddfb4a342876c40451184742986",
            hex(digest),
        )

        // Feeding the same bytes in three pieces must give the same answer:
        // Argon2 always builds its inputs out of several updates.
        val hasher = Blake2b(64)
        hasher.update(ByteArray(128) { 0x61 })
        hasher.update(ByteArray(1) { 0x61 })
        hasher.update(ByteArray(171) { 0x61 })
        assertEquals(hex(digest), hex(hasher.finalize()))
    }

    @Test
    fun costParametersArgonDoesNotDefineAreRefused() {
        // Less memory than the lane count needs.
        assertNull(
            Argon2id.hash(
                password = "x".toByteArray(),
                salt = ByteArray(16),
                parameters = Argon2id.Parameters(memoryKiB = 8, iterations = 1, parallelism = 4),
                length = 32,
            ),
        )
        // No passes at all.
        assertNull(
            Argon2id.hash(
                password = "x".toByteArray(),
                salt = ByteArray(16),
                parameters = Argon2id.Parameters(memoryKiB = 64, iterations = 0, parallelism = 1),
                length = 32,
            ),
        )
    }

    /** Every other test here runs at a throwaway cost, so this is the only
     * one that proves the cost the app actually ships with is accepted and
     * comes back in a reasonable time. It allocates 256 MiB, which is the
     * point. Skipped unless LAUNCHTYPE_SLOW=1 is in the environment. */
    @Test
    fun theShippedCostWorks() {
        assumeTrue(System.getenv("LAUNCHTYPE_SLOW") == "1")
        val started = System.nanoTime()
        val tag = Argon2id.hash(
            password = "correct horse battery".toByteArray(),
            salt = ByteArray(16) { 0x07 },
            parameters = Argon2id.Parameters.STRONG,
            length = 32,
        )
        val elapsedMillis = (System.nanoTime() - started) / 1_000_000
        println("Argon2id at the shipped cost took $elapsedMillis ms")
        assertNotNull(tag)
        assertEquals(32, tag.size)
        assertTrue(elapsedMillis < 30_000, "took $elapsedMillis ms")
    }
}
