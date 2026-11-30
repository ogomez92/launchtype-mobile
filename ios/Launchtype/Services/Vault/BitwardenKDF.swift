import CryptoKit
import Foundation

/// How a password-protected export says its password was stretched.
enum BitwardenKDF: Equatable, Sendable {
    case pbkdf2(iterations: UInt32)
    /// Memory in MiB, as Bitwarden stores it.
    case argon2id(iterations: UInt32, memoryMiB: UInt32, parallelism: UInt32)

    /// Whether the settings are inside the ranges Bitwarden lets an account
    /// choose. Anything outside them did not come from Bitwarden, and a file
    /// asking for a terabyte of Argon2 memory or a billion PBKDF2 rounds
    /// should be refused, not obeyed.
    var isWithinBitwardenLimits: Bool {
        switch self {
        case .pbkdf2(let iterations):
            (1...2_000_000).contains(iterations)
        case .argon2id(let iterations, let memoryMiB, let parallelism):
            (1...10).contains(iterations) && (1...1024).contains(memoryMiB) && (1...16).contains(parallelism)
        }
    }

    /// The password stretched into 32 bytes, or nil for settings the
    /// underlying function does not accept.
    ///
    /// The salt is the *base64 text* in the file, used as it is, not decoded;
    /// for Argon2id it is hashed through SHA-256 first. Runs for as long as
    /// the settings say — around a second at Bitwarden's defaults — so it
    /// belongs off the main actor. The caller owns the result and should wipe
    /// it.
    func derive(password: String, salt: String) -> [UInt8]? {
        var passwordBytes = Array(password.utf8)
        defer {
            Zeroize.wipe(&passwordBytes)
        }
        switch self {
        case .pbkdf2(let iterations):
            return PBKDF2.sha256(
                password: passwordBytes,
                salt: Array(salt.utf8),
                iterations: iterations,
                length: 32
            )
        case .argon2id(let iterations, let memoryMiB, let parallelism):
            let (memoryKiB, overflowed) = memoryMiB.multipliedReportingOverflow(by: 1024)
            guard !overflowed else {
                return nil
            }
            return Argon2id.hash(
                password: passwordBytes,
                salt: Array(SHA256.hash(data: Data(salt.utf8))),
                parameters: Argon2id.Parameters(
                    memoryKiB: memoryKiB,
                    iterations: iterations,
                    parallelism: parallelism
                ),
                length: 32
            )
        }
    }
}
