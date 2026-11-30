package com.oriolgomez.launchtype.crypto

import android.util.Log
import com.lambdapioneer.argon2kt.Argon2Kt
import com.lambdapioneer.argon2kt.Argon2Mode
import com.lambdapioneer.argon2kt.Argon2Version

/**
 * Argon2id through the reference C implementation (argon2kt's JNI shim),
 * which stretches the vault's master password at the shipped cost in about
 * the time the desktop and iOS apps take. The same parameters go in and the
 * same bytes come out as from [KotlinArgon2]; if the native library cannot
 * be loaded on some device, the Kotlin port takes over so the vault still
 * opens, just more slowly.
 */
class NativeArgon2 : KeyStretcher {
    private val native: Argon2Kt? by lazy {
        try {
            Argon2Kt()
        } catch (error: Throwable) {
            Log.w(TAG, "native Argon2 unavailable, using the Kotlin implementation", error)
            null
        }
    }

    override fun stretch(password: ByteArray, salt: ByteArray, parameters: Argon2id.Parameters, length: Int): ByteArray? {
        // The same refusals as the Kotlin port, so a damaged vault.meta is
        // reported rather than handed to native code.
        if (parameters.parallelism < 1 || parameters.iterations < 1 || length < 4 || salt.size < 8 ||
            parameters.memoryKiB.toLong() < 8L * parameters.parallelism
        ) {
            return null
        }
        val argon2 = native ?: return KotlinArgon2.stretch(password, salt, parameters, length)
        return try {
            val result = argon2.hash(
                mode = Argon2Mode.ARGON2_ID,
                password = password,
                salt = salt,
                tCostInIterations = parameters.iterations,
                mCostInKibibyte = parameters.memoryKiB,
                parallelism = parameters.parallelism,
                hashLengthInBytes = length,
                version = Argon2Version.V13,
            )
            result.rawHashAsByteArray()
        } catch (error: Throwable) {
            Log.w(TAG, "native Argon2 failed, using the Kotlin implementation", error)
            KotlinArgon2.stretch(password, salt, parameters, length)
        }
    }

    private companion object {
        const val TAG = "Launchtype"
    }
}
