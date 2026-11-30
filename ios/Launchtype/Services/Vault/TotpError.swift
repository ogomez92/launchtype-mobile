import Foundation

/// Why an authenticator seed could not be read, with wording that says what
/// the seed should have looked like.
enum TotpError: Error, LocalizedError, Equatable, Sendable {
    /// Nothing was given, or what was given decodes to no bytes at all.
    case empty
    /// The seed has a character base32 has no place for.
    case badSecret
    /// An `otpauth://` link with no `secret` parameter in it.
    case noSecret
    /// A digit count other than 6, 7 or 8.
    case badDigits
    /// A time step of zero, or one that is not a number.
    case badPeriod
    /// A hash other than SHA-1, SHA-256 or SHA-512.
    case badAlgorithm

    var errorDescription: String? {
        switch self {
        case .empty:
            "There is no authenticator seed here to read."
        case .badSecret:
            "That is not a valid authenticator seed. It should be the letters and digits the site showed "
                + "next to its QR code, or the whole otpauth:// link."
        case .noSecret:
            "That otpauth link does not contain a secret."
        case .badDigits:
            "That authenticator code length is not supported; it must be 6, 7 or 8 digits."
        case .badPeriod:
            "That authenticator time step is not supported."
        case .badAlgorithm:
            "That authenticator hash algorithm is not supported; only SHA-1, SHA-256 and SHA-512 work."
        }
    }
}
