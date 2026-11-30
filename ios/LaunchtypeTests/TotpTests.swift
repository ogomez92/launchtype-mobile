import Foundation
import Testing
@testable import Launchtype

/// Authenticator codes, checked against the RFC's vectors and against codes
/// worked out by other implementations: a TOTP that is subtly wrong still
/// produces six plausible digits, and only the site would ever say otherwise.
struct TotpTests {
    /// The RFC 6238 test vectors, whose seed is the ASCII
    /// "12345678901234567890" base32-encoded. Getting these right is the whole
    /// contract.
    private static let rfcSeed = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
    private static let seed = "JBSWY3DPEHPK3PXP"

    private func code(_ seed: String, at time: Int64) throws -> String {
        try Totp.parse(seed).code(at: time)
    }

    private func parseError(_ input: String) -> TotpError? {
        do {
            _ = try Totp.parse(input)
            return nil
        } catch {
            return error
        }
    }

    @Test func rfc6238SHA1Vectors() throws {
        let secret = try #require(Base32.decode(Self.rfcSeed))
        let totp = Totp(secret: secret, digits: 8, period: 30, algorithm: .sha1)
        #expect(totp.code(at: 59) == "94287082")
        #expect(totp.code(at: 1_111_111_109) == "07081804")
        #expect(totp.code(at: 1_111_111_111) == "14050471")
        #expect(totp.code(at: 1_234_567_890) == "89005924")
        #expect(totp.code(at: 2_000_000_000) == "69279037")
    }

    @Test func aBareBase32SeedDefaultsToSixSHA1DigitsEveryThirtySeconds() throws {
        let totp = try Totp.parse(Self.seed)
        #expect(totp.digits == 6)
        #expect(totp.period == 30)
        #expect(totp.algorithm == .sha1)
        #expect(totp.code(at: 0).count == 6)
    }

    /// The same seed three ways; an authenticator app displays the spaced
    /// form, so that is what gets pasted into Bitwarden.
    @Test func aSeedPastedWithTheSpacesAndLowercaseAnAppShowedStillWorks() throws {
        let plain = try code("JBSWY3DPEHPK3PXP", at: 1_111_111_109)
        #expect(try code("jbswy3dp ehpk3pxp", at: 1_111_111_109) == plain)
        #expect(try code("JBSW Y3DP EHPK 3PXP", at: 1_111_111_109) == plain)
        #expect(try code("JBSWY3DPEHPK3PXP====", at: 1_111_111_109) == plain)
    }

    @Test func anOtpauthURIOverridesTheDefaultsItNames() throws {
        let totp = try Totp.parse(
            "otpauth://totp/GitHub:oriol?secret=JBSWY3DPEHPK3PXP&digits=8&period=60&algorithm=SHA256"
        )
        #expect(totp.digits == 8)
        #expect(totp.period == 60)
        #expect(totp.algorithm == .sha256)
        #expect(totp.code(at: 0).count == 8)
    }

    @Test func anOtpauthURIWithOnlyASecretIsTheSameAsTheBareSeed() throws {
        let bare = try code("JBSWY3DPEHPK3PXP", at: 1_234_567_890)
        let uri = try code("otpauth://totp/Amazon?secret=JBSWY3DPEHPK3PXP&issuer=Amazon", at: 1_234_567_890)
        #expect(uri == bare)
    }

    @Test func theSchemeIsMatchedWhateverItsCase() {
        #expect(parseError("OTPAUTH://TOTP/x?secret=JBSWY3DPEHPK3PXP") == nil)
    }

    @Test func aPercentEscapedLabelDoesNotConfuseTheQuery() throws {
        let totp = try Totp.parse(
            "otpauth://totp/Work%20VPN:oriol%40example.com?issuer=Work%20VPN&secret=JBSWY3DPEHPK3PXP"
        )
        #expect(totp.code(at: 59).count == 6)
    }

    /// A truncation that lands under 100000 must still read as six digits, or
    /// the user types five and the site rejects it.
    @Test func theCodeIsPaddedToTheFullWidth() throws {
        let secret = try #require(Base32.decode(Self.seed))
        let totp = Totp(secret: secret, digits: 6, period: 30, algorithm: .sha1)
        for step in 0..<500 {
            #expect(totp.code(at: Int64(step) * 30).count == 6)
        }
    }

    @Test func theCountdownRunsFromTheFullPeriodDownToOne() throws {
        let totp = try Totp.parse(Self.seed)
        #expect(totp.secondsRemaining(at: 0) == 30)
        #expect(totp.secondsRemaining(at: 1) == 29)
        #expect(totp.secondsRemaining(at: 29) == 1)
        // A new step, so the countdown starts over rather than reaching zero.
        #expect(totp.secondsRemaining(at: 30) == 30)
    }

    @Test func theCodeOnlyChangesWhenTheStepDoes() throws {
        let totp = try Totp.parse(Self.seed)
        // The step runs [1111111110, 1111111140): 1111111110 is exactly
        // 37037037 * 30.
        let inside = totp.code(at: 1_111_111_110)
        #expect(totp.code(at: 1_111_111_139) == inside)
        #expect(totp.code(at: 1_111_111_140) != inside)
    }

    @Test func rubbishIsRefusedRatherThanProducingACodeThatNeverWorks() {
        #expect(parseError("") == .empty)
        #expect(parseError("   ") == .empty)
        #expect(parseError("not base32!") == .badSecret)
        #expect(parseError("otpauth://totp/x?issuer=x") == .noSecret)
        #expect(parseError("otpauth://totp/x?secret=JBSWY3DPEHPK3PXP&digits=20") == .badDigits)
        #expect(parseError("otpauth://totp/x?secret=JBSWY3DPEHPK3PXP&period=0") == .badPeriod)
        #expect(parseError("otpauth://totp/x?secret=JBSWY3DPEHPK3PXP&algorithm=MD5") == .badAlgorithm)
    }

    @Test func aClockSetBeforeTheEpochGivesACodeInsteadOfATrap() throws {
        let totp = try Totp.parse(Self.seed)
        #expect(totp.code(at: -1) == totp.code(at: 0))
        #expect(totp.secondsRemaining(at: -1) == 30)
    }

    /// Codes for the cases the RFC does not cover — the other hashes, other
    /// digit counts and a non-default period — computed independently with
    /// Python's stdlib `hmac`/`hashlib` rather than by this code, so the test
    /// can actually disagree with the implementation it is checking.
    @Test func theOtherAlgorithmsAndPeriodsMatchAnIndependentImplementation() throws {
        let cases: [(uri: String, at: Int64, expected: String)] = [
            ("otpauth://x?secret=JBSWY3DPEHPK3PXP", 0, "282760"),
            ("otpauth://x?secret=JBSWY3DPEHPK3PXP", 1_234_567_890, "742275"),
            ("otpauth://x?secret=JBSWY3DPEHPK3PXP", 1_767_225_600, "260025"),
            (
                "otpauth://x?secret=JBSWY3DPEHPK3PXP&digits=8&period=60&algorithm=SHA256",
                1_234_567_890,
                "45806924"
            ),
            ("otpauth://x?secret=JBSWY3DPEHPK3PXP&algorithm=SHA512", 1_234_567_890, "136418"),
            // An odd-length seed, so the base32 padding path is exercised too.
            ("otpauth://x?secret=MZXW6YTBOI======", 1_600_000_000, "687398")
        ]
        for testCase in cases {
            let totp = try Totp.parse(testCase.uri)
            #expect(totp.code(at: testCase.at) == testCase.expected, "\(testCase.uri) at \(testCase.at)")
        }
    }

    /// The vector Bitwarden's own SDK tests its Steam codes against, at
    /// 2023-01-01T00:00:00Z.
    @Test func aSteamSeedGivesTheCodeBitwardenGives() throws {
        let time: Int64 = 1_672_531_200
        #expect(try code("steam://HXDMVJECJJWSRB3HWIZR4IFUGFTMXBOZ", at: time) == "7W6CJ")
        #expect(try code("StEam://HXDMVJECJJWSRB3HWIZR4IFUGFTMXBOZ", at: time) == "7W6CJ")
        #expect(try Totp.parse("steam://HXDMVJECJJWSRB3HWIZR4IFUGFTMXBOZ").digits == 5)
    }

    @Test func aSteamCodeOnlyUsesLettersSteamSpellsWith() throws {
        let totp = try Totp.parse("steam://JBSWY3DPEHPK3PXP")
        for step in 0..<200 {
            let code = totp.code(at: Int64(step) * 30)
            #expect(code.count == 5)
            #expect(code.allSatisfy { Totp.steamCharacters.contains($0) }, "\(code)")
        }
    }

    @Test func aSteamLinkWithNothingAfterItIsRefused() {
        #expect(parseError("steam://") == .empty)
    }

    @Test func base32DecodesTheKnownAnswer() {
        #expect(Base32.decode(Self.rfcSeed) == Array("12345678901234567890".utf8))
        #expect(Base32.decode("MZXW6===") == Array("foo".utf8))
    }

    /// A `Date` is read as whole seconds, rounded down the way a clock shows
    /// it, so the code and the countdown agree with the integer forms.
    @Test func aDateGivesTheSameCodeAndCountdownAsItsWholeSeconds() throws {
        let totp = try Totp.parse(Self.seed)
        let date = Date(timeIntervalSince1970: 1_234_567_890.75)
        #expect(totp.code(at: date) == "742275")
        #expect(totp.secondsRemaining(at: date) == totp.secondsRemaining(at: 1_234_567_890))
    }

    /// The seed is the one thing a `Totp` must not leak into a log line.
    @Test func describingATotpDoesNotPrintItsSeed() throws {
        let totp = try Totp.parse(Self.seed)
        #expect(String(describing: totp).contains("<redacted>"))
        #expect(String(reflecting: totp).contains("<redacted>"))
    }
}
