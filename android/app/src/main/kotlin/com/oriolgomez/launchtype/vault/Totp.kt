package com.oriolgomez.launchtype.vault

import java.io.ByteArrayOutputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Time-based one-time passwords (RFC 6238), for the vault entries that hold a
 * second factor rather than a password. A port of the desktop app's `totp.rs`.
 *
 * ## Why the vault generates the code itself
 *
 * What a site actually wants is the six digits, not the seed they come from,
 * so an entry that copied its seed would leave the user to find another app
 * to finish the job. Generating here keeps the seed where it already is,
 * sealed in the vault and decrypted for the moment it takes to run the HMAC,
 * and means the codes keep working with no network and no second app.
 *
 * ## What a seed looks like coming in
 *
 * Bitwarden hands over either a bare base32 seed or a whole `otpauth://`
 * URI, and the URI may override the digit count, the step length and the
 * hash. Both are accepted by [parse]. Bitwarden also has `steam://` followed
 * by the seed, for Steam Guard: the same HMAC on the same 30-second steps,
 * spelled as five letters and digits rather than six digits.
 *
 * A `Totp` is built for a single copy and dropped straight after; [close]
 * wipes the decoded seed.
 */
class Totp private constructor(
    private val secret: ByteArray,
    val digits: Int,
    /** The step, in seconds. */
    val period: Long,
    val algorithm: Algorithm,
    /** A Steam Guard seed, whose codes are spelled with [STEAM_CHARS]. */
    val steam: Boolean,
) : AutoCloseable {
    /** The hash inside the HMAC. SHA-1 is the default and, in practice, almost
     * always the answer; the other two exist because the URI can ask. */
    enum class Algorithm(val macName: String) {
        SHA1("HmacSHA1"),
        SHA256("HmacSHA256"),
        SHA512("HmacSHA512"),
    }

    /** Why a stored seed cannot produce codes. Messages are the desktop's. */
    sealed class TotpError(message: String) : Exception(message) {
        class Empty : TotpError("The authenticator secret is empty.")
        class BadSecret : TotpError("The authenticator secret is not valid base32.")
        class NoSecret : TotpError("That otpauth link has no secret in it.")
        class BadDigits : TotpError("That authenticator code length is not supported.")
        class BadPeriod : TotpError("That authenticator time step is not supported.")
        class BadAlgorithm : TotpError("That authenticator hash algorithm is not supported.")
    }

    /**
     * The code for the step containing [unixSeconds], zero-padded to the full
     * width. Times before the epoch can only come from a clock set absurdly
     * wrong, and are treated as step zero.
     */
    fun codeAt(unixSeconds: Long): String {
        val step = maxOf(unixSeconds, 0L) / period
        val counter = ByteArray(8) { index -> (step ushr (56 - 8 * index)).toByte() }
        val mac = Mac.getInstance(algorithm.macName)
        mac.init(SecretKeySpec(secret, algorithm.macName))
        val digest = mac.doFinal(counter)
        try {
            return if (steam) steamCode(digest) else truncate(digest, digits)
        } finally {
            digest.fill(0)
        }
    }

    /** How much of the current step is left, in seconds. Always 1..period,
     * so "0 seconds left" is never announced for a code that still works. */
    fun secondsRemaining(unixSeconds: Long): Int = (period - maxOf(unixSeconds, 0L) % period).toInt()

    override fun close() {
        secret.fill(0)
    }

    /** Deliberately not the default: that would put the seed in any log line
     * that ever printed a `Totp`. */
    override fun toString(): String = "Totp(digits=$digits, period=$period, algorithm=$algorithm, steam=$steam)"

    companion object {
        private const val DEFAULT_PERIOD = 30L
        private const val DEFAULT_DIGITS = 6

        /** Steam Guard codes are always this long, whatever the seed says. */
        private const val STEAM_DIGITS = 5

        /** The alphabet Steam spells its codes in: digits and capitals with
         * the easily misread ones (0, 1, A, E, I, L, O, S, U, Z) left out. */
        const val STEAM_CHARS = "23456789BCDFGHJKMNPQRTVWXY"

        /** Refused rather than clamped outside this range: RFC 4226 only
         * defines the truncation for 6 to 8, and a "code" of 20 digits is a
         * sign the URI was mangled, not a preference to honour. */
        private const val MIN_DIGITS = 6
        private const val MAX_DIGITS = 8

        /** Accept a bare base32 seed (spaces, lowercase and all), a full
         * `otpauth://totp/...` URI, or Bitwarden's `steam://` form. */
        fun parse(input: String): Totp {
            val text = input.trim()
            if (text.isEmpty()) {
                throw TotpError.Empty()
            }
            return when {
                text.startsWith("otpauth:", ignoreCase = true) -> parseUri(text)
                text.startsWith("steam://", ignoreCase = true) ->
                    fromParts(text.substring(8), DEFAULT_DIGITS, DEFAULT_PERIOD, Algorithm.SHA1, steam = true)
                else -> fromParts(text, DEFAULT_DIGITS, DEFAULT_PERIOD, Algorithm.SHA1, steam = false)
            }
        }

        private fun parseUri(uri: String): Totp {
            // Only the query matters: the label names the account, which the
            // vault entry already has a better version of.
            val query = uri.substringAfter('?', "")
            var secret: String? = null
            var digits = DEFAULT_DIGITS
            var period = DEFAULT_PERIOD
            var algorithm = Algorithm.SHA1
            for (pair in query.split('&').filter { it.isNotEmpty() }) {
                val key = pair.substringBefore('=')
                val value = percentDecode(pair.substringAfter('=', ""))
                when (key.lowercase()) {
                    "secret" -> secret = value
                    "digits" -> digits = parseUnsigned(value)?.takeIf { it <= Int.MAX_VALUE }?.toInt()
                        ?: throw TotpError.BadDigits()
                    "period" -> period = parseUnsigned(value) ?: throw TotpError.BadPeriod()
                    "algorithm" -> algorithm = parseAlgorithm(value)
                    // `issuer`, `counter` and anything an issuer invented are
                    // not ours to object to.
                    else -> {}
                }
            }
            return fromParts(secret ?: throw TotpError.NoSecret(), digits, period, algorithm, steam = false)
        }

        /** Rust's `str::parse::<u32/u64>`: plain digits, an optional `+`, no
         * spaces, no sign. */
        private fun parseUnsigned(value: String): Long? {
            val digitsOnly = value.removePrefix("+")
            if (digitsOnly.isEmpty() || !digitsOnly.all { it in '0'..'9' }) {
                return null
            }
            return digitsOnly.toLongOrNull()
        }

        private fun parseAlgorithm(name: String): Algorithm = when (name.trim().uppercase()) {
            "SHA1", "SHA-1" -> Algorithm.SHA1
            "SHA256", "SHA-256" -> Algorithm.SHA256
            "SHA512", "SHA-512" -> Algorithm.SHA512
            else -> throw TotpError.BadAlgorithm()
        }

        private fun fromParts(secret: String, digits: Int, period: Long, algorithm: Algorithm, steam: Boolean): Totp {
            if (digits !in MIN_DIGITS..MAX_DIGITS) {
                throw TotpError.BadDigits()
            }
            if (period <= 0) {
                throw TotpError.BadPeriod()
            }
            val decoded = decodeBase32(secret)
            if (decoded.isEmpty()) {
                throw TotpError.Empty()
            }
            return Totp(decoded, if (steam) STEAM_DIGITS else digits, period, algorithm, steam)
        }

        /** RFC 4226 dynamic truncation: the low nibble of the last byte picks
         * where to read the four bytes that become the code. */
        private fun dynamicTruncation(digest: ByteArray): Int {
            val offset = digest[digest.size - 1].toInt() and 0x0f
            return ((digest[offset].toInt() and 0x7f) shl 24) or
                ((digest[offset + 1].toInt() and 0xff) shl 16) or
                ((digest[offset + 2].toInt() and 0xff) shl 8) or
                (digest[offset + 3].toInt() and 0xff)
        }

        private fun truncate(digest: ByteArray, digits: Int): String {
            var modulus = 1
            repeat(digits) { modulus *= 10 }
            return (dynamicTruncation(digest) % modulus).toString().padStart(digits, '0')
        }

        /** The same 31 bits [truncate] reads, written out least significant
         * first in Steam's alphabet instead of in decimal. */
        private fun steamCode(digest: ByteArray): String {
            var value = dynamicTruncation(digest)
            val base = STEAM_CHARS.length
            val code = StringBuilder()
            repeat(STEAM_DIGITS) {
                code.append(STEAM_CHARS[value % base])
                value /= base
            }
            return code.toString()
        }

        /** Decode RFC 4648 base32, forgiving what people paste: lowercase,
         * the spaces authenticator apps add for readability, dashes, and `=`
         * padding. */
        internal fun decodeBase32(input: String): ByteArray {
            val out = ByteArrayOutputStream(input.length * 5 / 8 + 1)
            var buffer = 0
            var bits = 0
            for (c in input) {
                if (c == '=' || c.isWhitespace() || c == '-') {
                    continue
                }
                val value = when (c) {
                    in 'A'..'Z' -> c - 'A'
                    in 'a'..'z' -> c - 'a'
                    in '2'..'7' -> c - '2' + 26
                    else -> throw TotpError.BadSecret()
                }
                buffer = (buffer shl 5) or value
                bits += 5
                if (bits >= 8) {
                    bits -= 8
                    out.write(buffer ushr bits)
                }
                // Only the low `bits` bits are still needed; keeping the int
                // small stops it overflowing on a long seed.
                buffer = buffer and ((1 shl bits) - 1)
            }
            return out.toByteArray()
        }

        /** The little of URI escaping that turns up in an `otpauth://` query.
         * Anything that is not a well-formed `%XX` is left alone. */
        internal fun percentDecode(input: String): String {
            if (!input.contains('%')) {
                return input.replace('+', ' ')
            }
            val bytes = input.toByteArray(Charsets.UTF_8)
            val out = ByteArrayOutputStream(bytes.size)
            var index = 0
            while (index < bytes.size) {
                val byte = bytes[index]
                if (byte == '%'.code.toByte() && index + 2 < bytes.size) {
                    // Rust's `u8::from_str_radix`, which the desktop uses
                    // here, also takes a leading `+` ("%+F" is 0x0F).
                    val first = bytes[index + 1].toInt()
                    val high = if (first == '+'.code) 0 else Character.digit(first, 16)
                    val low = Character.digit(bytes[index + 2].toInt(), 16)
                    if (high >= 0 && low >= 0) {
                        out.write(high * 16 + low)
                        index += 3
                    } else {
                        out.write(byte.toInt())
                        index += 1
                    }
                } else if (byte == '+'.code.toByte()) {
                    out.write(' '.code)
                    index += 1
                } else {
                    out.write(byte.toInt())
                    index += 1
                }
            }
            return out.toByteArray().toString(Charsets.UTF_8)
        }
    }
}

/** What activating an authenticator entry copies and says: the code for now,
 * and how many seconds it has left, because a screen reader user cannot see
 * the countdown ring an authenticator app would draw. */
data class TotpCode(val code: String, val secondsRemaining: Int) {
    override fun toString(): String = "TotpCode(code=<redacted>, secondsRemaining=$secondsRemaining)"
}
