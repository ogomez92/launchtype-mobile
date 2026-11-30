import Foundation

/// The hash inside a TOTP's HMAC. SHA-1 is the default and, in practice,
/// almost always the answer; the other two exist because an `otpauth://` link
/// can ask for them.
enum TotpAlgorithm: Equatable, Sendable {
    case sha1
    case sha256
    case sha512

    /// Read the name an `otpauth://` link gives, with or without its hyphen
    /// and in any case.
    static func parse(_ name: String) throws(TotpError) -> TotpAlgorithm {
        switch name.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() {
        case "SHA1", "SHA-1": return .sha1
        case "SHA256", "SHA-256": return .sha256
        case "SHA512", "SHA-512": return .sha512
        default: throw .badAlgorithm
        }
    }
}
