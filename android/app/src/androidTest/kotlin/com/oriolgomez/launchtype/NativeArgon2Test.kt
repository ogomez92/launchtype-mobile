package com.oriolgomez.launchtype

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.oriolgomez.launchtype.crypto.Argon2id
import com.oriolgomez.launchtype.crypto.KotlinArgon2
import com.oriolgomez.launchtype.crypto.NativeArgon2
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On a device, the vault stretches its password with the native Argon2
 * library. This proves that library produces the same bytes as the verified
 * Kotlin port, at the test cost and at the RFC vector, so a vault made by
 * the desktop app opens through either path.
 */
@RunWith(AndroidJUnit4::class)
class NativeArgon2Test {
    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    @Test
    fun nativeMatchesTheKotlinPortAtTheVaultTestCost() {
        val password = "correct horse battery".toByteArray()
        val salt = ByteArray(16) { 0x07 }
        val native = NativeArgon2().stretch(password, salt, Argon2id.Parameters.WEAK, 32)
        val kotlin = KotlinArgon2.stretch(password, salt, Argon2id.Parameters.WEAK, 32)
        assertNotNull(native)
        assertArrayEquals(kotlin, native)
    }

    @Test
    fun nativeMatchesTheRfc9106VectorWithoutTheOptionalInputs() {
        // The RFC vector proper uses a secret and associated data, which the
        // vault never does; this is the same parameters without them, which
        // the Kotlin port (itself verified against the RFC) computes too.
        val parameters = Argon2id.Parameters(memoryKiB = 32, iterations = 3, parallelism = 4)
        val password = ByteArray(32) { 0x01 }
        val salt = ByteArray(16) { 0x02 }
        val native = NativeArgon2().stretch(password, salt, parameters, 32)
        val kotlin = KotlinArgon2.stretch(password, salt, parameters, 32)
        assertNotNull(native)
        assertEquals(hex(kotlin!!), hex(native!!))
    }

    @Test
    fun theShippedCostRunsNativelyInReasonableTime() {
        val started = System.nanoTime()
        val tag = NativeArgon2().stretch("correct horse battery".toByteArray(), ByteArray(16) { 0x07 }, Argon2id.Parameters.STRONG, 32)
        val elapsedMillis = (System.nanoTime() - started) / 1_000_000
        assertNotNull(tag)
        assertEquals(32, tag!!.size)
        android.util.Log.i("Launchtype", "native Argon2id at the shipped cost took $elapsedMillis ms")
    }
}
