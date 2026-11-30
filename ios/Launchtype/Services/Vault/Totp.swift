import CryptoKit
import Foundation

/// Time-based one-time passwords (RFC 6238), for the vault entries that hold a
/// second factor rather than a password.
///
/// # Why the vault generates the code itself
///
/// What a site actually wants is the six digits, not the seed they come from,
/// so an entry that copied its seed would leave the user to find another app
/// to finish the job. Generating here keeps the seed where it already is —
/// sealed in the vault, decrypted for the moment it takes to run the HMAC —
/// and means the codes keep working with no network and no second program
/// installed.
///
/// # What a seed looks like coming in
///
/// Bitwarden hands over either a bare base32 seed or a whole `otpauth://` URI,
/// and the URI may override the digit count, the step length and the hash.
/// Both are accepted by ``parse(_:)``, because which one an entry holds
/// depends on how it was typed into Bitwarden years ago and the user should
/// not have to care.
///
/// Bitwarden also has a third form of its own, `steam://` followed by the
/// seed, for Steam Guard. Steam runs the same HMAC on the same 30-second steps
/// but spells the result as five letters and digits rather than six digits, so
/// the only thing that changes is the last step.
///
/// The decoded seed is held in a `SymmetricKey`, which wipes its bytes when it
/// goes away: a `Totp` is built for a single copy and dropped straight after,
/// so the seed does not outlive the tap that asked for it.
struct Totp: Sendable {
    /// The default step in seconds, and what every issuer worth the name uses.
    static let defaultPeriod = 30
    static let defaultDigits = 6

    /// Steam Guard codes are always this long, whatever else the seed says.
    static let steamDigits = 5
    /// The alphabet Steam spells its codes in: digits and capitals with the
    /// ones that are easy to misread (0, 1, A, E, I, L, O, S, U, Z) left out.
    static let steamCharacters: [Character] = Array("23456789BCDFGHJKMNPQRTVWXY")

    /// Digit counts outside this range are refused rather than silently
    /// clamped: RFC 4226 only defines the truncation for 6 to 8, and a "code"
    /// of 20 digits is a sign the URI was mangled, not a preference to honour.
    static let supportedDigits = 6...8

    private let secret: SymmetricKey
    /// How many characters a code has.
    let digits: Int
    /// The length of one step in seconds: how long each code lasts.
    let period: Int
    let algorithm: TotpAlgorithm
    /// A Steam Guard seed, whose codes are spelled with ``steamCharacters``.
    let isSteam: Bool

    /// Build one from an already decoded seed. ``parse(_:)`` is the way in for
    /// anything a user or an export supplied; this skips its checks, so the
    /// caller must pass a seed that is not empty and a period above zero.
    init(secret: [UInt8], digits: Int, period: Int, algorithm: TotpAlgorithm, isSteam: Bool = false) {
        self.secret = SymmetricKey(data: secret)
        self.digits = digits
        self.period = max(period, 1)
        self.algorithm = algorithm
        self.isSteam = isSteam
    }

    /// Accept a bare base32 seed (`"JBSWY3DPEHPK3PXP"`, spaces and lowercase
    /// and all), a full `otpauth://totp/...` URI, or Bitwarden's `steam://`
    /// form.
    static func parse(_ input: String) throws(TotpError) -> Totp {
        let input = input.trimmingCharacters(in: .whitespacesAndNewlines)
        if input.isEmpty {
            throw .empty
        }
        if remainder(of: input, afterScheme: "otpauth:") != nil {
            return try parseURI(input)
        }
        if let seed = remainder(of: input, afterScheme: "steam://") {
            return try fromParts(
                secret: seed,
                digits: defaultDigits,
                period: defaultPeriod,
                algorithm: .sha1,
                isSteam: true
            )
        }
        return try fromParts(secret: input, digits: defaultDigits, period: defaultPeriod, algorithm: .sha1)
    }

    /// What follows `scheme` in `input`, or nil if `input` does not start with
    /// it. The scheme is matched whatever its case, and must be plain ASCII.
    static func remainder(of input: String, afterScheme scheme: String) -> String? {
        let head = input.utf8.prefix(scheme.utf8.count)
        guard head.count == scheme.utf8.count else {
            return nil
        }
        let matches = zip(head, scheme.utf8).allSatisfy { asciiLowercased($0) == asciiLowercased($1) }
        guard matches else {
            return nil
        }
        // The prefix was all ASCII, so what is left is still whole characters.
        return String(decoding: input.utf8.dropFirst(scheme.utf8.count), as: UTF8.self)
    }

    private static func asciiLowercased(_ byte: UInt8) -> UInt8 {
        (0x41...0x5a).contains(byte) ? byte + 0x20 : byte
    }

    private static func parseURI(_ uri: String) throws(TotpError) -> Totp {
        // Only the query matters: the label before it names the account, which
        // the vault entry already has a better version of.
        var query = Substring()
        if let mark = uri.firstIndex(of: "?") {
            query = uri[uri.index(after: mark)...]
        }
        var secret: String?
        var digits = defaultDigits
        var period = defaultPeriod
        var algorithm = TotpAlgorithm.sha1

        for pair in query.split(separator: "&") {
            var key = pair
            var rawValue = Substring()
            if let equals = pair.firstIndex(of: "=") {
                key = pair[..<equals]
                rawValue = pair[pair.index(after: equals)...]
            }
            let value = percentDecode(String(rawValue))
            switch key.lowercased() {
            case "secret":
                secret = value
            case "digits":
                guard let parsed = UInt32(value) else {
                    throw .badDigits
                }
                digits = Int(parsed)
            case "period":
                guard let parsed = Int(value), parsed >= 0 else {
                    throw .badPeriod
                }
                period = parsed
            case "algorithm":
                algorithm = try TotpAlgorithm.parse(value)
            default:
                // `issuer`, `counter` and anything an issuer invented are not
                // ours to object to; an unknown parameter is not a broken URI.
                break
            }
        }

        guard let secret else {
            throw .noSecret
        }
        return try fromParts(secret: secret, digits: digits, period: period, algorithm: algorithm)
    }

    private static func fromParts(
        secret: String,
        digits: Int,
        period: Int,
        algorithm: TotpAlgorithm,
        isSteam: Bool = false
    ) throws(TotpError) -> Totp {
        guard supportedDigits.contains(digits) else {
            throw .badDigits
        }
        guard period > 0 else {
            throw .badPeriod
        }
        guard var decoded = Base32.decode(secret) else {
            throw .badSecret
        }
        defer {
            Zeroize.wipe(&decoded)
        }
        if decoded.isEmpty {
            throw .empty
        }
        return Totp(
            secret: decoded,
            digits: isSteam ? steamDigits : digits,
            period: period,
            algorithm: algorithm,
            isSteam: isSteam
        )
    }

    /// The code for the step containing `unixSeconds`, zero-padded to the
    /// configured width.
    ///
    /// Times before the epoch have no step number to speak of; they can only
    /// come from a clock set absurdly wrong, and are treated as step zero
    /// rather than trapping on the way to a code nobody can use anyway.
    func code(at unixSeconds: Int64) -> String {
        let step = UInt64(max(unixSeconds, 0)) / UInt64(period)
        let counter = withUnsafeBytes(of: step.bigEndian) { Array($0) }
        var digest: [UInt8]
        switch algorithm {
        case .sha1: digest = Array(HMAC<Insecure.SHA1>.authenticationCode(for: counter, using: secret))
        case .sha256: digest = Array(HMAC<SHA256>.authenticationCode(for: counter, using: secret))
        case .sha512: digest = Array(HMAC<SHA512>.authenticationCode(for: counter, using: secret))
        }
        defer {
            Zeroize.wipe(&digest)
        }
        return isSteam ? Self.steamCode(digest) : Self.truncate(digest, digits: digits)
    }

    /// The code for the step containing `date`.
    func code(at date: Date) -> String {
        code(at: Self.unixSeconds(date))
    }

    /// How much of the current step is left, in seconds. Always 1...period, so
    /// "0 seconds left" never gets announced for a code that still works.
    func secondsRemaining(at unixSeconds: Int64) -> Int {
        let elapsed = UInt64(max(unixSeconds, 0)) % UInt64(period)
        return period - Int(elapsed)
    }

    /// How much of the step containing `date` is left, in seconds.
    func secondsRemaining(at date: Date) -> Int {
        secondsRemaining(at: Self.unixSeconds(date))
    }

    /// Whole seconds since the epoch, rounded down the way a clock reads.
    private static func unixSeconds(_ date: Date) -> Int64 {
        let seconds = date.timeIntervalSince1970.rounded(.down)
        // A date too far out to be a real clock reading; `Int64(exactly:)`
        // refuses it rather than trapping.
        return Int64(exactly: seconds) ?? 0
    }

    /// RFC 4226 dynamic truncation, written out in decimal and padded: a code
    /// that lands under 100000 must still read as six digits, or the user
    /// types five and the site rejects it.
    private static func truncate(_ digest: [UInt8], digits: Int) -> String {
        var modulus: UInt32 = 1
        for _ in 0..<digits {
            modulus *= 10
        }
        let text = String(dynamicTruncation(digest) % modulus)
        return String(repeating: "0", count: max(digits - text.count, 0)) + text
    }

    /// The low nibble of the last byte picks where to read the four bytes that
    /// become the code.
    private static func dynamicTruncation(_ digest: [UInt8]) -> UInt32 {
        guard let last = digest.last else {
            return 0
        }
        let offset = Int(last & 0x0f)
        guard offset + 3 < digest.count else {
            return 0
        }
        return UInt32(digest[offset] & 0x7f) << 24
            | UInt32(digest[offset + 1]) << 16
            | UInt32(digest[offset + 2]) << 8
            | UInt32(digest[offset + 3])
    }

    /// The same 31 bits ``truncate(_:digits:)`` reads, written out least
    /// significant first in Steam's alphabet instead of in decimal.
    private static func steamCode(_ digest: [UInt8]) -> String {
        var value = dynamicTruncation(digest)
        let base = UInt32(steamCharacters.count)
        var code = ""
        for _ in 0..<steamDigits {
            code.append(steamCharacters[Int(value % base)])
            value /= base
        }
        return code
    }

    /// The little of URI escaping that turns up in an `otpauth://` query.
    /// Anything that is not a well-formed `%XX` is left alone, which is what a
    /// user who put a literal `%` in an issuer name would want.
    private static func percentDecode(_ input: String) -> String {
        let bytes = Array(input.utf8)
        var output: [UInt8] = []
        output.reserveCapacity(bytes.count)
        var index = 0
        while index < bytes.count {
            let byte = bytes[index]
            if byte == UInt8(ascii: "%"), index + 2 < bytes.count,
                let decoded = UInt8(String(decoding: bytes[(index + 1)...(index + 2)], as: UTF8.self), radix: 16) {
                output.append(decoded)
                index += 3
            } else if byte == UInt8(ascii: "+") {
                output.append(UInt8(ascii: " "))
                index += 1
            } else {
                output.append(byte)
                index += 1
            }
        }
        return String(decoding: output, as: UTF8.self)
    }
}

/// Deliberately hand-written: the default description would walk the stored
/// properties, and the seed is the one thing this type exists to keep hold of.
extension Totp: CustomStringConvertible, CustomDebugStringConvertible {
    var description: String {
        "Totp(secret: <redacted>, digits: \(digits), period: \(period), algorithm: \(algorithm), isSteam: \(isSteam))"
    }

    var debugDescription: String {
        description
    }
}
