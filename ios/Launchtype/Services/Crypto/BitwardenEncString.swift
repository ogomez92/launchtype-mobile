import CryptoKit
import Foundation

/// Bitwarden's "EncString": one sealed value written out as text.
///
/// Only type 2 is read, which is the only type a password-protected export
/// holds: `2.<iv>|<ciphertext>|<mac>`, each part base64. The value is
/// AES-256-CBC with PKCS#7 padding, and the MAC is HMAC-SHA256 over the IV
/// followed by the ciphertext.
enum BitwardenEncString {
    /// Open `encString` with `keys`.
    ///
    /// The MAC is checked before anything is decrypted, which is what makes a
    /// wrong password come out as a clean refusal rather than as garbage.
    /// Every failure is the same nil — the caller only needs to know it did
    /// not open. The caller owns the returned bytes and should wipe them.
    static func decrypt(_ encString: String, keys: BitwardenExportKeys) -> [UInt8]? {
        let trimmed = encString.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.hasPrefix("2.") else {
            return nil
        }
        let parts = trimmed.dropFirst(2).split(separator: "|", omittingEmptySubsequences: false)
        guard parts.count == 3 else {
            return nil
        }
        guard
            let iv = Data(base64Encoded: String(parts[0])),
            let data = Data(base64Encoded: String(parts[1])),
            let mac = Data(base64Encoded: String(parts[2]))
        else {
            return nil
        }
        guard iv.count == AESCBC.blockSize, mac.count == SHA256.byteCount else {
            return nil
        }
        guard HMAC<SHA256>.isValidAuthenticationCode(mac, authenticating: iv + data, using: keys.mac) else {
            return nil
        }
        return AESCBC.decrypt([UInt8](data), key: keys.encryption, iv: [UInt8](iv))
    }
}
