package com.oriolgomez.launchtype.crypto

/**
 * Turns the master password into key material with Argon2id at the given
 * cost. Two implementations exist: the reference C code through JNI, which
 * is what runs on a device, and the pure Kotlin port, which runs where
 * there is no native library (the JVM test suite) and as a fallback.
 *
 * Returns null only for parameters Argon2 does not define.
 */
fun interface KeyStretcher {
    fun stretch(password: ByteArray, salt: ByteArray, parameters: Argon2id.Parameters, length: Int): ByteArray?
}

/** The pure Kotlin Argon2id, verified against the RFC 9106 vector. */
object KotlinArgon2 : KeyStretcher {
    override fun stretch(password: ByteArray, salt: ByteArray, parameters: Argon2id.Parameters, length: Int): ByteArray? =
        Argon2id.hash(password, salt, parameters, length)
}
