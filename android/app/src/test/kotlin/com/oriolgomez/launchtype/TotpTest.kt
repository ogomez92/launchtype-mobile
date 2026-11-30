package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.vault.Totp
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The desktop app's `totp.rs` tests, ported, plus the RFC 6238 vectors for
 * the two hashes the desktop suite only checks against Python. */
class TotpTest {
    /** The RFC 6238 seeds: ASCII "12345678901234567890" (SHA-1), and the
     * 32- and 64-byte versions of the same digits for SHA-256 and SHA-512,
     * base32-encoded. */
    private val rfcSha1 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
    private val rfcSha256 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZA===="
    private val rfcSha512 =
        "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZDGNA="

    private fun code(seed: String, at: Long): String = Totp.parse(seed).codeAt(at)

    @Test
    fun rfc6238Vectors() {
        val times = listOf(59L, 1111111109L, 1111111111L, 1234567890L, 2000000000L, 20000000000L)
        val expected = mapOf(
            "SHA1" to (rfcSha1 to listOf("94287082", "07081804", "14050471", "89005924", "69279037", "65353130")),
            "SHA256" to (rfcSha256 to listOf("46119246", "68084774", "67062674", "91819424", "90698825", "77737706")),
            "SHA512" to (rfcSha512 to listOf("90693936", "25091201", "99943326", "93441116", "38618901", "47863826")),
        )
        for ((algorithm, pair) in expected) {
            val (seed, codes) = pair
            val totp = Totp.parse("otpauth://totp/rfc?secret=$seed&digits=8&algorithm=$algorithm")
            for ((at, want) in times.zip(codes)) {
                assertEquals(want, totp.codeAt(at), "$algorithm at $at")
            }
        }
    }

    @Test
    fun aBareBase32SeedDefaultsToSixSha1DigitsEveryThirtySeconds() {
        val totp = Totp.parse("JBSWY3DPEHPK3PXP")
        assertEquals(6, totp.digits)
        assertEquals(30, totp.period)
        assertEquals(Totp.Algorithm.SHA1, totp.algorithm)
        assertEquals(6, totp.codeAt(0).length)
    }

    @Test
    fun aSeedPastedWithTheSpacesAndLowercaseAnAppShowedStillWorks() {
        val plain = code("JBSWY3DPEHPK3PXP", 1111111109)
        assertEquals(plain, code("jbswy3dp ehpk3pxp", 1111111109))
        assertEquals(plain, code("JBSW Y3DP EHPK 3PXP", 1111111109))
        assertEquals(plain, code("JBSWY3DPEHPK3PXP====", 1111111109))
    }

    @Test
    fun anOtpauthUriOverridesTheDefaultsItNames() {
        val totp = Totp.parse("otpauth://totp/GitHub:oriol?secret=JBSWY3DPEHPK3PXP&digits=8&period=60&algorithm=SHA256")
        assertEquals(8, totp.digits)
        assertEquals(60, totp.period)
        assertEquals(Totp.Algorithm.SHA256, totp.algorithm)
        assertEquals(8, totp.codeAt(0).length)
    }

    @Test
    fun anOtpauthUriWithOnlyASecretIsTheSameAsTheBareSeed() {
        assertEquals(
            code("JBSWY3DPEHPK3PXP", 1234567890),
            code("otpauth://totp/Amazon?secret=JBSWY3DPEHPK3PXP&issuer=Amazon", 1234567890),
        )
    }

    @Test
    fun theSchemeIsMatchedWhateverItsCase() {
        Totp.parse("OTPAUTH://TOTP/x?secret=JBSWY3DPEHPK3PXP")
    }

    @Test
    fun aPercentEscapedLabelDoesNotConfuseTheQuery() {
        val totp = Totp.parse("otpauth://totp/Work%20VPN:oriol%40example.com?issuer=Work%20VPN&secret=JBSWY3DPEHPK3PXP")
        assertEquals(6, totp.codeAt(59).length)
    }

    @Test
    fun aPercentEscapedSecretIsDecoded() {
        // %3D is "=", padding the decoder ignores.
        assertEquals(code("MZXW6YTBOI", 1600000000), code("otpauth://x?secret=MZXW6YTBOI%3D%3D", 1600000000))
    }

    @Test
    fun theCodeIsPaddedToTheFullWidth() {
        val totp = Totp.parse("JBSWY3DPEHPK3PXP")
        for (step in 0L until 500L) {
            assertEquals(6, totp.codeAt(step * 30).length)
        }
    }

    @Test
    fun theCountdownRunsFromTheFullPeriodDownToOne() {
        val totp = Totp.parse("JBSWY3DPEHPK3PXP")
        assertEquals(30, totp.secondsRemaining(0))
        assertEquals(29, totp.secondsRemaining(1))
        assertEquals(1, totp.secondsRemaining(29))
        assertEquals(30, totp.secondsRemaining(30))
    }

    @Test
    fun theCodeOnlyChangesWhenTheStepDoes() {
        val totp = Totp.parse("JBSWY3DPEHPK3PXP")
        val inside = totp.codeAt(1111111110)
        assertEquals(inside, totp.codeAt(1111111139))
        assertNotEquals(inside, totp.codeAt(1111111140))
    }

    @Test
    fun rubbishIsRefusedRatherThanProducingACodeThatNeverWorks() {
        assertFailsWith<Totp.TotpError.Empty> { Totp.parse("") }
        assertFailsWith<Totp.TotpError.Empty> { Totp.parse("   ") }
        assertFailsWith<Totp.TotpError.BadSecret> { Totp.parse("not base32!") }
        assertFailsWith<Totp.TotpError.NoSecret> { Totp.parse("otpauth://totp/x?issuer=x") }
        assertFailsWith<Totp.TotpError.BadDigits> { Totp.parse("otpauth://totp/x?secret=JBSWY3DPEHPK3PXP&digits=20") }
        assertFailsWith<Totp.TotpError.BadDigits> { Totp.parse("otpauth://totp/x?secret=JBSWY3DPEHPK3PXP&digits=six") }
        assertFailsWith<Totp.TotpError.BadPeriod> { Totp.parse("otpauth://totp/x?secret=JBSWY3DPEHPK3PXP&period=0") }
        assertFailsWith<Totp.TotpError.BadPeriod> { Totp.parse("otpauth://totp/x?secret=JBSWY3DPEHPK3PXP&period=-30") }
        assertFailsWith<Totp.TotpError.BadAlgorithm> { Totp.parse("otpauth://totp/x?secret=JBSWY3DPEHPK3PXP&algorithm=MD5") }
    }

    @Test
    fun aClockSetBeforeTheEpochGivesACodeInsteadOfACrash() {
        val totp = Totp.parse("JBSWY3DPEHPK3PXP")
        assertEquals(totp.codeAt(0), totp.codeAt(-1))
        assertEquals(30, totp.secondsRemaining(-1))
    }

    /** The desktop's independently computed (Python stdlib) vectors. */
    @Test
    fun theOtherAlgorithmsAndPeriodsMatchAnIndependentImplementation() {
        val cases = listOf(
            Triple("otpauth://x?secret=JBSWY3DPEHPK3PXP", 0L, "282760"),
            Triple("otpauth://x?secret=JBSWY3DPEHPK3PXP", 1234567890L, "742275"),
            Triple("otpauth://x?secret=JBSWY3DPEHPK3PXP", 1767225600L, "260025"),
            Triple("otpauth://x?secret=JBSWY3DPEHPK3PXP&digits=8&period=60&algorithm=SHA256", 1234567890L, "45806924"),
            Triple("otpauth://x?secret=JBSWY3DPEHPK3PXP&algorithm=SHA512", 1234567890L, "136418"),
            Triple("otpauth://x?secret=MZXW6YTBOI======", 1600000000L, "687398"),
        )
        for ((uri, at, expected) in cases) {
            assertEquals(expected, code(uri, at), "$uri at $at")
        }
    }

    /** The vector Bitwarden's own SDK tests its Steam codes against, at
     * 2023-01-01T00:00:00Z. */
    @Test
    fun aSteamSeedGivesTheCodeBitwardenGives() {
        val at = 1_672_531_200L
        assertEquals("7W6CJ", code("steam://HXDMVJECJJWSRB3HWIZR4IFUGFTMXBOZ", at))
        assertEquals("7W6CJ", code("StEam://HXDMVJECJJWSRB3HWIZR4IFUGFTMXBOZ", at))
        assertEquals(5, Totp.parse("steam://HXDMVJECJJWSRB3HWIZR4IFUGFTMXBOZ").digits)
    }

    @Test
    fun aSteamCodeOnlyUsesLettersSteamSpellsWith() {
        val totp = Totp.parse("steam://JBSWY3DPEHPK3PXP")
        for (step in 0L until 200L) {
            val code = totp.codeAt(step * 30)
            assertEquals(5, code.length)
            assertTrue(code.all { it in Totp.STEAM_CHARS }, code)
        }
    }

    @Test
    fun aSteamLinkWithNothingAfterItIsRefused() {
        assertFailsWith<Totp.TotpError.Empty> { Totp.parse("steam://") }
    }

    @Test
    fun base32DecodesTheKnownAnswer() {
        assertContentEquals("12345678901234567890".toByteArray(), Totp.decodeBase32(rfcSha1))
        assertContentEquals("foo".toByteArray(), Totp.decodeBase32("MZXW6==="))
    }

    @Test
    fun theSeedNeverShowsUpInALogLine() {
        assertTrue("JBSWY3DP" !in Totp.parse("JBSWY3DPEHPK3PXP").toString())
    }
}
