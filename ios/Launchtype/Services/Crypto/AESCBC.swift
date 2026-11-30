import CommonCrypto
import Foundation

/// AES in CBC mode with PKCS#7 padding, which is how Bitwarden seals the
/// values in an export.
///
/// Decryption only, and only for reading other programs' files: the vault's
/// own entries are sealed with an authenticated cipher instead. CBC on its own
/// proves nothing about who wrote the ciphertext, so a caller must have
/// checked a MAC over it first — ``BitwardenEncString`` does.
enum AESCBC {
    /// The AES block size, which is also the length of the IV.
    static let blockSize = kCCBlockSizeAES128

    /// Decrypt `ciphertext` and take the padding off.
    ///
    /// Returns nil for a key that is not an AES key, an IV that is not one
    /// block, ciphertext that is not a whole number of blocks, or padding that
    /// is not well formed.
    static func decrypt(_ ciphertext: [UInt8], key: [UInt8], iv: [UInt8]) -> [UInt8]? {
        let keySizes = [kCCKeySizeAES128, kCCKeySizeAES192, kCCKeySizeAES256]
        guard keySizes.contains(key.count), iv.count == blockSize else {
            return nil
        }
        guard !ciphertext.isEmpty, ciphertext.count.isMultiple(of: blockSize) else {
            return nil
        }

        // Decrypted without CommonCrypto's own padding option, and unpadded
        // below, so that every padding byte is checked rather than only the
        // last one.
        var plain = [UInt8](repeating: 0, count: ciphertext.count)
        var written = 0
        let status = plain.withUnsafeMutableBytes { plainBytes -> CCCryptorStatus in
            ciphertext.withUnsafeBytes { cipherBytes -> CCCryptorStatus in
                key.withUnsafeBytes { keyBytes -> CCCryptorStatus in
                    iv.withUnsafeBytes { ivBytes -> CCCryptorStatus in
                        CCCrypt(
                            CCOperation(kCCDecrypt),
                            CCAlgorithm(kCCAlgorithmAES),
                            CCOptions(0),
                            keyBytes.baseAddress,
                            keyBytes.count,
                            ivBytes.baseAddress,
                            cipherBytes.baseAddress,
                            cipherBytes.count,
                            plainBytes.baseAddress,
                            plainBytes.count,
                            &written
                        )
                    }
                }
            }
        }
        guard status == CCCryptorStatus(kCCSuccess), written == plain.count, let padding = plain.last else {
            Zeroize.wipe(&plain)
            return nil
        }

        let padLength = Int(padding)
        guard padLength >= 1, padLength <= blockSize, plain.suffix(padLength).allSatisfy({ $0 == padding }) else {
            Zeroize.wipe(&plain)
            return nil
        }
        // The padding bytes say nothing about the plaintext, so dropping them
        // without wiping leaves nothing behind worth having.
        plain.removeLast(padLength)
        return plain
    }
}
