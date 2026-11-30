package com.oriolgomez.launchtype.crypto

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.LongBuffer

/**
 * Argon2id (RFC 9106), the memory-hard function that turns the vault's
 * master password into a key.
 *
 * This is the one piece of the vault that has no platform implementation to
 * lean on: the JDK stops at PBKDF2, and the desktop app stretches its password
 * with Argon2id, so opening a vault copied from Windows means computing the
 * same function here. It is a direct port of the reference implementation,
 * sequential across lanes (the sync-point structure makes the result
 * identical however the lanes are scheduled).
 *
 * Cost is deliberately high, 256 MiB and four passes for a vault made by
 * either app, because the memory is what makes guessing the master password
 * expensive on the hardware someone would bring to it. That memory lives in a
 * direct buffer outside the Java heap, so a phone whose heap limit is below
 * 256 MiB can still open its vault; one call still runs for seconds, so it
 * belongs on a background dispatcher.
 */
object Argon2id {
    /** The cost parameters, which every vault records so that raising them
     * later never orphans an existing vault. */
    data class Parameters(
        /** Memory cost in KiB. */
        val memoryKiB: Int,
        /** Number of passes over that memory. */
        val iterations: Int,
        /** Number of lanes. */
        val parallelism: Int,
    ) {
        companion object {
            /** What both apps write: 256 MiB over 4 passes, an order of
             * magnitude past OWASP's floor for Argon2id. */
            val STRONG = Parameters(memoryKiB = 256 * 1024, iterations = 4, parallelism = 1)

            /** The cheapest parameters Argon2 accepts. Test use only; a vault
             * made with these is not protected in any meaningful sense. */
            val WEAK = Parameters(memoryKiB = 8, iterations = 1, parallelism = 1)
        }
    }

    private const val VERSION = 0x13

    /** Argon2id. Argon2d is 0 and Argon2i is 1; the type is hashed into `H0`,
     * so this constant is part of the format. */
    private const val TYPE = 2
    private const val SYNC_POINTS = 4
    private const val WORDS_PER_BLOCK = 128
    private const val BLOCK_BYTES = 1024
    private const val ADDRESSES_PER_BLOCK = 128

    private val EMPTY = ByteArray(0)

    /**
     * Derive [length] bytes from [password] and [salt].
     *
     * [secret] and [associatedData] are the two optional inputs of RFC 9106.
     * Neither app uses them (a vault passes only a password and a salt), but
     * they are part of the hashed header either way, and supporting them is
     * what lets the official test vectors run against this code.
     *
     * Returns null only for parameters Argon2 does not define: too little
     * memory for the lane count, no passes, a tag shorter than 4 bytes.
     * For the vault that means a `vault.meta` that has been damaged or
     * hand-edited.
     */
    fun hash(
        password: ByteArray,
        salt: ByteArray,
        parameters: Parameters,
        length: Int,
        secret: ByteArray = EMPTY,
        associatedData: ByteArray = EMPTY,
    ): ByteArray? {
        val lanes = parameters.parallelism
        val passes = parameters.iterations
        if (lanes < 1 || passes < 1 || length < 4 || salt.size < 8) {
            return null
        }
        if (parameters.memoryKiB.toLong() < 8L * lanes) {
            return null
        }

        // Memory is rounded down to a whole number of segments per lane.
        val memoryBlocks = (parameters.memoryKiB / (SYNC_POINTS * lanes)) * (SYNC_POINTS * lanes)
        val laneLength = memoryBlocks / lanes
        val segmentLength = laneLength / SYNC_POINTS

        val h0 = initialHash(password, salt, parameters, length, secret, associatedData)
        val memory = BlockMemory(memoryBlocks)
        try {
            fillFirstBlocks(memory, h0, lanes, laneLength)
            fillMemory(memory, passes, lanes, laneLength, segmentLength, memoryBlocks)

            // The tag is the hash of the last block of every lane, XORed together.
            val mixed = LongArray(WORDS_PER_BLOCK)
            val block = LongArray(WORDS_PER_BLOCK)
            for (lane in 0 until lanes) {
                memory.load(lane * laneLength + laneLength - 1, block)
                for (word in 0 until WORDS_PER_BLOCK) {
                    mixed[word] = mixed[word] xor block[word]
                }
            }
            val finalBytes = ByteArray(BLOCK_BYTES)
            for (word in 0 until WORDS_PER_BLOCK) {
                for (byte in 0 until 8) {
                    finalBytes[word * 8 + byte] = (mixed[word] ushr (8 * byte)).toByte()
                }
            }
            val tag = variableLengthHash(length, finalBytes)
            mixed.fill(0)
            block.fill(0)
            finalBytes.fill(0)
            return tag
        } finally {
            // The memory block is a function of the password; it is the
            // largest thing in this process that must not outlive the call.
            memory.wipe()
            h0.fill(0)
        }
    }

    // Initial state

    /** `H0`: everything the caller asked for, hashed into 64 bytes. Empty
     * secret and associated data still contribute their zero lengths. */
    private fun initialHash(
        password: ByteArray,
        salt: ByteArray,
        parameters: Parameters,
        length: Int,
        secret: ByteArray,
        associatedData: ByteArray,
    ): ByteArray {
        val hasher = Blake2b(Blake2b.MAX_DIGEST_LENGTH)
        hasher.update(littleEndian(parameters.parallelism))
        hasher.update(littleEndian(length))
        hasher.update(littleEndian(parameters.memoryKiB))
        hasher.update(littleEndian(parameters.iterations))
        hasher.update(littleEndian(VERSION))
        hasher.update(littleEndian(TYPE))
        hasher.update(littleEndian(password.size))
        hasher.update(password)
        hasher.update(littleEndian(salt.size))
        hasher.update(salt)
        hasher.update(littleEndian(secret.size))
        hasher.update(secret)
        hasher.update(littleEndian(associatedData.size))
        hasher.update(associatedData)
        return hasher.finalize()
    }

    /** The two blocks at the head of every lane, which the rest is built from. */
    private fun fillFirstBlocks(memory: BlockMemory, h0: ByteArray, lanes: Int, laneLength: Int) {
        val words = LongArray(WORDS_PER_BLOCK)
        for (lane in 0 until lanes) {
            for (column in 0 until 2) {
                val input = h0 + littleEndian(column) + littleEndian(lane)
                val block = variableLengthHash(BLOCK_BYTES, input)
                for (word in 0 until WORDS_PER_BLOCK) {
                    var value = 0L
                    for (byte in 0 until 8) {
                        value = value or ((block[word * 8 + byte].toLong() and 0xFF) shl (8 * byte))
                    }
                    words[word] = value
                }
                memory.store(lane * laneLength + column, words)
                block.fill(0)
                input.fill(0)
            }
        }
        words.fill(0)
    }

    // Filling

    private fun fillMemory(
        memory: BlockMemory,
        passes: Int,
        lanes: Int,
        laneLength: Int,
        segmentLength: Int,
        memoryBlocks: Int,
    ) {
        // Scratch for the compression function, allocated once: the inner loop
        // runs millions of times and must not touch the allocator.
        val blockR = LongArray(WORDS_PER_BLOCK)
        val blockTmp = LongArray(WORDS_PER_BLOCK)
        val addresses = LongArray(WORDS_PER_BLOCK)
        val addressInput = LongArray(WORDS_PER_BLOCK)
        val zeroBlock = LongArray(WORDS_PER_BLOCK)
        val reference = LongArray(WORDS_PER_BLOCK)
        var previous = LongArray(WORDS_PER_BLOCK)
        var current = LongArray(WORDS_PER_BLOCK)

        for (pass in 0 until passes) {
            for (slice in 0 until SYNC_POINTS) {
                // Argon2id addresses its first half data-independently (the
                // Argon2i half) and everything after it data-dependently.
                val dataIndependent = pass == 0 && slice < SYNC_POINTS / 2
                for (lane in 0 until lanes) {
                    var startIndex = 0
                    if (pass == 0 && slice == 0) {
                        // The first two blocks of a lane are already there.
                        startIndex = 2
                        if (dataIndependent) {
                            resetAddressInput(addressInput, pass, lane, slice, memoryBlocks, passes)
                            nextAddresses(addresses, addressInput, zeroBlock, blockR, blockTmp)
                        }
                    } else if (dataIndependent) {
                        resetAddressInput(addressInput, pass, lane, slice, memoryBlocks, passes)
                    }

                    var currentOffset = lane * laneLength + slice * segmentLength + startIndex
                    var previousOffset = if (currentOffset % laneLength == 0) {
                        currentOffset + laneLength - 1
                    } else {
                        currentOffset - 1
                    }
                    // After the first block of a segment, the previous block is
                    // always the one just written, so it is carried in memory
                    // rather than read back.
                    var previousLoaded = false

                    for (index in startIndex until segmentLength) {
                        if (currentOffset % laneLength == 1) {
                            previousOffset = currentOffset - 1
                        }
                        if (!previousLoaded) {
                            memory.load(previousOffset, previous)
                            previousLoaded = true
                        }

                        val pseudoRandom: Long
                        if (dataIndependent) {
                            if (index % ADDRESSES_PER_BLOCK == 0) {
                                nextAddresses(addresses, addressInput, zeroBlock, blockR, blockTmp)
                            }
                            pseudoRandom = addresses[index % ADDRESSES_PER_BLOCK]
                        } else {
                            pseudoRandom = previous[0]
                        }

                        // The first slice of the first pass has nothing in the
                        // other lanes to point at yet.
                        var referenceLane = ((pseudoRandom ushr 32) % lanes).toInt()
                        if (pass == 0 && slice == 0) {
                            referenceLane = lane
                        }
                        val referenceIndex = referencePosition(
                            pass = pass,
                            slice = slice,
                            index = index,
                            sameLane = referenceLane == lane,
                            random = pseudoRandom.toInt(),
                            laneLength = laneLength,
                            segmentLength = segmentLength,
                        )

                        memory.load(referenceLane * laneLength + referenceIndex, reference)
                        // Later passes XOR over what is already there rather
                        // than overwriting it (version 0x13).
                        val xoringExisting = pass != 0
                        if (xoringExisting) {
                            memory.load(currentOffset, current)
                        }
                        compress(previous, reference, current, xoringExisting, blockR, blockTmp)
                        memory.store(currentOffset, current)

                        val swap = previous
                        previous = current
                        current = swap
                        currentOffset += 1
                        previousOffset += 1
                    }
                }
            }
        }

        for (scratch in arrayOf(blockR, blockTmp, addresses, addressInput, reference, previous, current)) {
            scratch.fill(0)
        }
    }

    private fun resetAddressInput(
        input: LongArray,
        pass: Int,
        lane: Int,
        slice: Int,
        memoryBlocks: Int,
        passes: Int,
    ) {
        input.fill(0)
        input[0] = pass.toLong()
        input[1] = lane.toLong()
        input[2] = slice.toLong()
        input[3] = memoryBlocks.toLong()
        input[4] = passes.toLong()
        input[5] = TYPE.toLong()
    }

    /** Generate the next block of data-independent reference positions. */
    private fun nextAddresses(
        addresses: LongArray,
        input: LongArray,
        zero: LongArray,
        blockR: LongArray,
        blockTmp: LongArray,
    ) {
        input[6] += 1
        compress(zero, input, addresses, false, blockR, blockTmp)
        compress(zero, addresses, addresses, false, blockR, blockTmp)
    }

    /**
     * Map a random 32-bit value onto a block this one is allowed to refer to.
     *
     * The rules are what stop a block referring to itself, to a block that
     * does not exist yet, or to one another lane is writing this very moment.
     */
    private fun referencePosition(
        pass: Int,
        slice: Int,
        index: Int,
        sameLane: Boolean,
        random: Int,
        laneLength: Int,
        segmentLength: Int,
    ): Int {
        val areaSize: Int = if (pass == 0) {
            when {
                slice == 0 -> index - 1
                sameLane -> slice * segmentLength + index - 1
                else -> slice * segmentLength - (if (index == 0) 1 else 0)
            }
        } else if (sameLane) {
            laneLength - segmentLength + index - 1
        } else {
            laneLength - segmentLength - (if (index == 0) 1 else 0)
        }
        val referenceAreaSize = areaSize.toLong()

        // Square the random value and take the high half, twice: the result is
        // biased towards recent blocks, which is what the spec calls for.
        var relative = random.toLong() and 0xFFFF_FFFFL
        relative = (relative * relative) ushr 32
        relative = referenceAreaSize - 1 - ((referenceAreaSize * relative) ushr 32)

        var start = 0L
        if (pass != 0) {
            start = if (slice == SYNC_POINTS - 1) 0L else ((slice + 1) * segmentLength).toLong()
        }
        return ((start + relative) % laneLength).toInt()
    }

    // The compression function

    /** `G`: mix [previous] and [reference] into [destination], either
     * overwriting it or XORing over what is there. [reference] and
     * [destination] may be the same array. */
    private fun compress(
        previous: LongArray,
        reference: LongArray,
        destination: LongArray,
        xoringExisting: Boolean,
        blockR: LongArray,
        blockTmp: LongArray,
    ) {
        for (word in 0 until WORDS_PER_BLOCK) {
            val value = reference[word] xor previous[word]
            blockR[word] = value
            blockTmp[word] = if (xoringExisting) value xor destination[word] else value
        }

        // BLAKE2's round function over the columns of the block, then over its
        // rows: the two together diffuse every word into every other.
        for (i in 0 until 8) {
            mixRound(blockR, 16 * i, 2)
        }
        for (i in 0 until 8) {
            mixRound(blockR, 2 * i, 16)
        }

        for (word in 0 until WORDS_PER_BLOCK) {
            destination[word] = blockTmp[word] xor blockR[word]
        }
    }

    /** One BLAKE2 round over sixteen words of a block. The two orders the
     * block is walked in, columns and rows, differ only in [stride]: word
     * `j` of the round is at `base + (j / 2) * stride + (j % 2)`. */
    private fun mixRound(block: LongArray, base: Int, stride: Int) {
        val i0 = base
        val i1 = base + 1
        val i2 = base + stride
        val i3 = base + stride + 1
        val i4 = base + 2 * stride
        val i5 = base + 2 * stride + 1
        val i6 = base + 3 * stride
        val i7 = base + 3 * stride + 1
        val i8 = base + 4 * stride
        val i9 = base + 4 * stride + 1
        val i10 = base + 5 * stride
        val i11 = base + 5 * stride + 1
        val i12 = base + 6 * stride
        val i13 = base + 6 * stride + 1
        val i14 = base + 7 * stride
        val i15 = base + 7 * stride + 1

        var v0 = block[i0]
        var v1 = block[i1]
        var v2 = block[i2]
        var v3 = block[i3]
        var v4 = block[i4]
        var v5 = block[i5]
        var v6 = block[i6]
        var v7 = block[i7]
        var v8 = block[i8]
        var v9 = block[i9]
        var v10 = block[i10]
        var v11 = block[i11]
        var v12 = block[i12]
        var v13 = block[i13]
        var v14 = block[i14]
        var v15 = block[i15]

        // Each quarter round, written out: a = blaMka(a, b); d = rotr(d ^ a, 32);
        // c = blaMka(c, d); b = rotr(b ^ c, 24); a = blaMka(a, b);
        // d = rotr(d ^ a, 16); c = blaMka(c, d); b = rotr(b ^ c, 63).

        v0 = blaMka(v0, v4); v12 = (v12 xor v0).rotateRight(32); v8 = blaMka(v8, v12); v4 = (v4 xor v8).rotateRight(24)
        v0 = blaMka(v0, v4); v12 = (v12 xor v0).rotateRight(16); v8 = blaMka(v8, v12); v4 = (v4 xor v8).rotateRight(63)

        v1 = blaMka(v1, v5); v13 = (v13 xor v1).rotateRight(32); v9 = blaMka(v9, v13); v5 = (v5 xor v9).rotateRight(24)
        v1 = blaMka(v1, v5); v13 = (v13 xor v1).rotateRight(16); v9 = blaMka(v9, v13); v5 = (v5 xor v9).rotateRight(63)

        v2 = blaMka(v2, v6); v14 = (v14 xor v2).rotateRight(32); v10 = blaMka(v10, v14); v6 = (v6 xor v10).rotateRight(24)
        v2 = blaMka(v2, v6); v14 = (v14 xor v2).rotateRight(16); v10 = blaMka(v10, v14); v6 = (v6 xor v10).rotateRight(63)

        v3 = blaMka(v3, v7); v15 = (v15 xor v3).rotateRight(32); v11 = blaMka(v11, v15); v7 = (v7 xor v11).rotateRight(24)
        v3 = blaMka(v3, v7); v15 = (v15 xor v3).rotateRight(16); v11 = blaMka(v11, v15); v7 = (v7 xor v11).rotateRight(63)

        v0 = blaMka(v0, v5); v15 = (v15 xor v0).rotateRight(32); v10 = blaMka(v10, v15); v5 = (v5 xor v10).rotateRight(24)
        v0 = blaMka(v0, v5); v15 = (v15 xor v0).rotateRight(16); v10 = blaMka(v10, v15); v5 = (v5 xor v10).rotateRight(63)

        v1 = blaMka(v1, v6); v12 = (v12 xor v1).rotateRight(32); v11 = blaMka(v11, v12); v6 = (v6 xor v11).rotateRight(24)
        v1 = blaMka(v1, v6); v12 = (v12 xor v1).rotateRight(16); v11 = blaMka(v11, v12); v6 = (v6 xor v11).rotateRight(63)

        v2 = blaMka(v2, v7); v13 = (v13 xor v2).rotateRight(32); v8 = blaMka(v8, v13); v7 = (v7 xor v8).rotateRight(24)
        v2 = blaMka(v2, v7); v13 = (v13 xor v2).rotateRight(16); v8 = blaMka(v8, v13); v7 = (v7 xor v8).rotateRight(63)

        v3 = blaMka(v3, v4); v14 = (v14 xor v3).rotateRight(32); v9 = blaMka(v9, v14); v4 = (v4 xor v9).rotateRight(24)
        v3 = blaMka(v3, v4); v14 = (v14 xor v3).rotateRight(16); v9 = blaMka(v9, v14); v4 = (v4 xor v9).rotateRight(63)

        block[i0] = v0
        block[i1] = v1
        block[i2] = v2
        block[i3] = v3
        block[i4] = v4
        block[i5] = v5
        block[i6] = v6
        block[i7] = v7
        block[i8] = v8
        block[i9] = v9
        block[i10] = v10
        block[i11] = v11
        block[i12] = v12
        block[i13] = v13
        block[i14] = v14
        block[i15] = v15
    }

    /** Argon2's addition: BLAKE2's `a + b` with a multiplication of the low
     * halves folded in, so that the round cannot be shortcut with cheap
     * bitwise hardware. */
    @Suppress("NOTHING_TO_INLINE")
    private inline fun blaMka(x: Long, y: Long): Long {
        val product = (x and 0xFFFF_FFFFL) * (y and 0xFFFF_FFFFL)
        return x + y + (product shl 1)
    }

    // Variable-length hashing

    /** `H'`: BLAKE2b when 64 bytes are enough, and a chain of 64-byte hashes
     * contributing 32 bytes each when they are not (which is how the
     * 1024-byte blocks are produced). */
    private fun variableLengthHash(length: Int, input: ByteArray): ByteArray {
        val prefix = littleEndian(length)
        if (length <= Blake2b.MAX_DIGEST_LENGTH) {
            return Blake2b.hash(length, prefix, input)
        }

        val output = ByteArray(length)
        var written = 0
        var block = Blake2b.hash(Blake2b.MAX_DIGEST_LENGTH, prefix, input)
        System.arraycopy(block, 0, output, written, 32)
        written += 32
        var remaining = length - 32
        while (remaining > Blake2b.MAX_DIGEST_LENGTH) {
            val next = Blake2b.hash(Blake2b.MAX_DIGEST_LENGTH, block)
            block.fill(0)
            block = next
            System.arraycopy(block, 0, output, written, 32)
            written += 32
            remaining -= 32
        }
        val last = Blake2b.hash(remaining, block)
        block.fill(0)
        System.arraycopy(last, 0, output, written, remaining)
        last.fill(0)
        return output
    }

    private fun littleEndian(value: Int): ByteArray = byteArrayOf(
        value.toByte(),
        (value ushr 8).toByte(),
        (value ushr 16).toByte(),
        (value ushr 24).toByte(),
    )

    /**
     * The block array, kept outside the Java heap. A 256 MiB `LongArray`
     * would be refused on a phone whose per-app heap limit is smaller than
     * that; a direct buffer is only bounded by the device's memory.
     */
    private class BlockMemory(private val blocks: Int) {
        private val buffer: LongBuffer = ByteBuffer
            .allocateDirect(blocks * BLOCK_BYTES)
            .order(ByteOrder.nativeOrder())
            .asLongBuffer()

        fun load(index: Int, into: LongArray) {
            buffer.position(index * WORDS_PER_BLOCK)
            buffer.get(into, 0, WORDS_PER_BLOCK)
        }

        fun store(index: Int, from: LongArray) {
            buffer.position(index * WORDS_PER_BLOCK)
            buffer.put(from, 0, WORDS_PER_BLOCK)
        }

        fun wipe() {
            val zero = LongArray(WORDS_PER_BLOCK)
            for (index in 0 until blocks) {
                store(index, zero)
            }
        }
    }
}
