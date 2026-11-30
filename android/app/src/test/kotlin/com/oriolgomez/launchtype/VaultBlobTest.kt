package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.vault.VaultBlob
import com.oriolgomez.launchtype.vault.VaultBlobReader
import com.oriolgomez.launchtype.vault.VaultBlobWriter
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The `<uuid>.blob` stream, ported from the desktop's `vault_blob.rs` tests,
 * plus blobs the desktop itself wrote (see [VaultInteropTest] for whole
 * vaults). */
class VaultBlobTest {
    private val key = ByteArray(32) { 7 }
    private val aad = "5f1d0c55-0000-4000-8000-000000000000".toByteArray()
    private val chunk = VaultBlob.CHUNK
    private val header = VaultBlob.HEADER_LENGTH
    private val frame = VaultBlob.FRAME

    private fun sample(length: Int) = ByteArray(length) { ((it.toLong() * 31) % 251).toByte() }

    private fun seal(plain: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val writer = VaultBlobWriter(out, key, aad)
        writer.write(plain)
        writer.finish()
        return out.toByteArray()
    }

    private fun open(sealed: ByteArray, key: ByteArray = this.key, aad: ByteArray = this.aad): ByteArray =
        VaultBlobReader(ByteArrayInputStream(sealed), key, aad).use { it.readBytes() }

    /** The sizes around a chunk boundary are where a STREAM implementation
     * goes wrong: an exact multiple must still end on a chunk marked last. */
    @Test
    fun everySizeRoundTripsIncludingTheChunkEdges() {
        for (length in listOf(0, 1, chunk - 1, chunk, chunk + 1, 2 * chunk, 3 * chunk + 17)) {
            val plain = sample(length)
            val sealed = seal(plain)
            assertContentEquals(plain, open(sealed), "length $length")
        }
    }

    /** The exact on-disk sizes the desktop writes: no trailing empty chunk
     * after an exact multiple, and a lone tag for an empty file. */
    @Test
    fun theLayoutIsTheDesktopsByteForByte() {
        assertEquals(header + 16, seal(ByteArray(0)).size)
        assertEquals(header + chunk + 16, seal(sample(chunk)).size)
        assertEquals(header + 2 * frame, seal(sample(2 * chunk)).size)
        assertEquals(header + frame + 1 + 16, seal(sample(chunk + 1)).size)
        assertEquals("LTB1", seal(ByteArray(0)).copyOfRange(0, 4).toString(Charsets.US_ASCII))
    }

    @Test
    fun writingInDribsAndDrabsGivesTheSameContents() {
        val plain = sample(2 * chunk + 5)
        val out = ByteArrayOutputStream()
        val writer = VaultBlobWriter(out, key, aad)
        var offset = 0
        var step = 1
        while (offset < plain.size) {
            val take = minOf(step, plain.size - offset)
            writer.write(plain, offset, take)
            offset += take
            step = step * 3 + 1
        }
        writer.write(ByteArray(0))
        writer.finish()
        assertEquals(plain.size.toLong(), writer.bytesWritten)
        assertContentEquals(plain, open(out.toByteArray()))
    }

    @Test
    fun nothingOfThePlaintextIsVisible() {
        val plain = "%PDF-1.7 a very private manual".repeat(100).toByteArray()
        val sealed = seal(plain).toString(Charsets.ISO_8859_1)
        assertFalse(sealed.contains("%PDF-1.7"))
    }

    @Test
    fun aFlippedBitAnywhereIsRefused() {
        val sealed = seal(sample(2 * chunk + 5))
        for (at in listOf(VaultBlob.MAGIC.size + 2, 20, chunk, sealed.size - 1)) {
            val bad = sealed.copyOf()
            bad[at] = (bad[at].toInt() xor 1).toByte()
            assertFailsWith<VaultBlob.DamagedException>("byte $at") { open(bad) }
        }
    }

    /** Cutting whole chunks off the end would go unnoticed if chunks were
     * sealed independently. Here the new last chunk was never sealed as last. */
    @Test
    fun aBlobCutShortOnAChunkBoundaryIsRefused() {
        val sealed = seal(sample(3 * chunk + 10))
        for (frames in 1..3) {
            assertFailsWith<VaultBlob.DamagedException> { open(sealed.copyOf(header + frames * frame)) }
        }
        assertFailsWith<VaultBlob.DamagedException> { open(sealed.copyOf(header)) }
        // And anywhere else.
        assertFailsWith<VaultBlob.DamagedException> { open(sealed.copyOf(sealed.size - 1)) }
        assertFailsWith<VaultBlob.DamagedException> { open(sealed.copyOf(header + 5)) }
    }

    /** An exact-multiple blob cut back to its first chunk: that chunk was
     * sealed as "not last", so it must not read as a whole file. */
    @Test
    fun anExactMultipleCutToItsFirstChunkIsRefused() {
        val sealed = seal(sample(2 * chunk))
        assertFailsWith<VaultBlob.DamagedException> { open(sealed.copyOf(header + frame)) }
    }

    @Test
    fun chunksCannotBeSwappedAround() {
        val sealed = seal(sample(3 * chunk))
        val swapped = sealed.copyOfRange(0, header) +
            sealed.copyOfRange(header + frame, header + 2 * frame) +
            sealed.copyOfRange(header, header + frame) +
            sealed.copyOfRange(header + 2 * frame, sealed.size)
        assertFailsWith<VaultBlob.DamagedException> { open(swapped) }
    }

    @Test
    fun aTrailingExtraChunkIsRefused() {
        val sealed = seal(sample(chunk + 3))
        assertFailsWith<VaultBlob.DamagedException> { open(sealed + ByteArray(20)) }
    }

    @Test
    fun theWrongKeyOrEntryIdDoesNotOpenIt() {
        val sealed = seal("hello".toByteArray())
        assertFailsWith<VaultBlob.DamagedException> { open(sealed, key = ByteArray(32) { 8 }) }
        assertFailsWith<VaultBlob.DamagedException> { open(sealed, aad = "another entry".toByteArray()) }
        assertFailsWith<VaultBlob.DamagedException> { open("LTB0 nope".toByteArray()) }
        assertFailsWith<VaultBlob.DamagedException> { open(ByteArray(0)) }
    }

    @Test
    fun twoSealsOfTheSameContentsDiffer() {
        val plain = sample(100)
        assertFalse(seal(plain).contentEquals(seal(plain)), "a fresh nonce prefix every time")
    }

    @Test
    fun moreThanTheLimitIsRefused() {
        val writer = VaultBlobWriter(OutputStream.nullOutputStream(), key, aad)
        val piece = ByteArray(chunk)
        repeat((VaultBlob.MAX_BYTES / chunk).toInt()) { writer.write(piece) }
        assertEquals(VaultBlob.MAX_BYTES, writer.bytesWritten)
        assertFailsWith<VaultBlob.TooLargeException> { writer.write(1) }
    }

    @Test
    fun theImportCheckLooksAtTheMagicAndTheLength() {
        assertTrue(VaultBlob.looksLikeBlob(seal(ByteArray(0))))
        assertTrue(VaultBlob.looksLikeBlob(seal(sample(5)).copyOf(VaultBlob.MIN_LENGTH)))
        assertFalse(VaultBlob.looksLikeBlob(seal(ByteArray(0)).copyOf(VaultBlob.MIN_LENGTH - 1)))
        assertFalse(VaultBlob.looksLikeBlob("LTV1".toByteArray() + ByteArray(40)))
    }

    /** Blobs `launchtype-core`'s own `BlobWriter` wrote under this test's key
     * and associated data, around the chunk edges. */
    @Test
    fun blobsTheDesktopWroteOpenHere() {
        for (length in listOf(0, 1, chunk, 2 * chunk)) {
            val sealed = javaClass.getResourceAsStream("/desktop-blobs/$length.blob")!!.use { it.readBytes() }
            assertContentEquals(sample(length), open(sealed), "length $length")
        }
    }
}
