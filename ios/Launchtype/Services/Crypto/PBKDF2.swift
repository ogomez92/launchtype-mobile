import CommonCrypto
import Foundation

/// PBKDF2 (RFC 8018), the older of the two ways Bitwarden stretches a
/// password, and still the default for its password-protected exports.
///
/// The vault's own key comes from ``Argon2id``; this exists only to open files
/// that were sealed by something else. The work is CommonCrypto's, which is
/// part of the system and a good deal faster than a loop written here.
enum PBKDF2 {
    /// Derive `length` bytes from `password` and `salt` with HMAC-SHA256.
    ///
    /// Runs for as long as `iterations` says — around a second at Bitwarden's
    /// default of 600,000 — so it belongs off the main actor.
    ///
    /// Returns nil for parameters PBKDF2 does not define: no iterations or no
    /// output.
    static func sha256(password: [UInt8], salt: [UInt8], iterations: UInt32, length: Int) -> [UInt8]? {
        guard iterations >= 1, length >= 1 else {
            return nil
        }
        var derived = [UInt8](repeating: 0, count: length)
        let status = derived.withUnsafeMutableBytes { derivedBytes -> Int32 in
            password.withUnsafeBytes { passwordBytes -> Int32 in
                salt.withUnsafeBytes { saltBytes -> Int32 in
                    CCKeyDerivationPBKDF(
                        CCPBKDFAlgorithm(kCCPBKDF2),
                        passwordBytes.bindMemory(to: CChar.self).baseAddress,
                        passwordBytes.count,
                        saltBytes.bindMemory(to: UInt8.self).baseAddress,
                        saltBytes.count,
                        CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256),
                        iterations,
                        derivedBytes.bindMemory(to: UInt8.self).baseAddress,
                        length
                    )
                }
            }
        }
        guard status == Int32(kCCSuccess) else {
            Zeroize.wipe(&derived)
            return nil
        }
        return derived
    }
}
