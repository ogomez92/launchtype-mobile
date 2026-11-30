import CryptoKit
import Foundation

/// The encryption and MAC keys a stretched export password expands into.
///
/// Bitwarden does not use the 32 bytes its KDF produces directly. It runs them
/// through HKDF-SHA256 — the expand step only, with no extract — once with the
/// info `"enc"` and once with `"mac"`, and seals with the two results.
struct BitwardenExportKeys {
    /// The AES-256 key.
    var encryption: [UInt8]
    /// The HMAC-SHA256 key. A `SymmetricKey` wipes itself when it goes away.
    var mac: SymmetricKey

    /// Expand the 32 bytes that came out of the KDF.
    init(stretching derived: [UInt8]) {
        let key = SymmetricKey(data: derived)
        let encryptionKey = HKDF<SHA256>.expand(
            pseudoRandomKey: key,
            info: Data("enc".utf8),
            outputByteCount: 32
        )
        encryption = encryptionKey.withUnsafeBytes { Array($0) }
        mac = HKDF<SHA256>.expand(
            pseudoRandomKey: key,
            info: Data("mac".utf8),
            outputByteCount: 32
        )
    }

    /// Overwrite the encryption key once the export has been opened.
    mutating func wipe() {
        Zeroize.wipe(&encryption)
    }
}
