import Foundation

/// The sealed half of a password-protected export, kept until the user has
/// typed the password.
///
/// # The format
///
/// Taken from Bitwarden's own exporter:
///
/// 1. The password is stretched with the KDF the file names — PBKDF2-SHA256,
///    or Argon2id with the salt hashed through SHA-256 first — into 32 bytes.
/// 2. Those 32 bytes are expanded with HKDF-SHA256 into an encryption key and
///    a MAC key; see ``BitwardenExportKeys``.
/// 3. `data` is an "EncString" of type 2; see ``BitwardenEncString``.
///
/// `encKeyValidation_DO_NOT_EDIT` is a random value sealed the same way. It
/// exists so a wrong password can be told apart from a damaged file: if that
/// opens, the password was right.
struct BitwardenProtectedExport: Equatable, Sendable {
    var salt: String
    var kdf: BitwardenKDF
    /// The sealed validation value.
    var validation: String
    /// The sealed export itself.
    var data: String

    /// Open the export with the password it was made with.
    ///
    /// Stretching takes as long as the file's KDF settings say — around a
    /// second at Bitwarden's defaults, and for Argon2id as much memory as the
    /// file asks for, up to 1 GiB. It is synchronous and touches no shared
    /// state, so call it from a detached task rather than on the main actor.
    ///
    /// Throws ``BitwardenExportError/wrongPassword`` when the password does
    /// not open the file — ask again — and ``BitwardenExportError/damaged`` or
    /// ``BitwardenExportError/unsupportedKDF`` when asking again will not
    /// help.
    func unlock(password: String) throws(BitwardenExportError) -> [BitwardenItem] {
        guard var derived = kdf.derive(password: password, salt: salt) else {
            throw .unsupportedKDF
        }
        var keys = BitwardenExportKeys(stretching: derived)
        Zeroize.wipe(&derived)
        defer {
            keys.wipe()
        }

        // A validation value that will not open means the wrong password; one
        // that opens followed by data that will not means a damaged file.
        guard var check = BitwardenEncString.decrypt(validation, keys: keys) else {
            throw .wrongPassword
        }
        Zeroize.wipe(&check)

        guard var plain = BitwardenEncString.decrypt(data, keys: keys) else {
            throw .damaged
        }
        defer {
            Zeroize.wipe(&plain)
        }
        guard let text = String(validating: plain, as: UTF8.self) else {
            throw .damaged
        }
        // What comes out is an ordinary unencrypted JSON export.
        guard case .items(let items)? = try? BitwardenExport.readJSON(text) else {
            throw .damaged
        }
        return items
    }
}

/// Hand-written so the sealed data does not end up in a log line; it is
/// ciphertext, but there is no reason to spread it about either.
extension BitwardenProtectedExport: CustomStringConvertible, CustomDebugStringConvertible {
    var description: String {
        "BitwardenProtectedExport(kdf: \(kdf), ..)"
    }

    var debugDescription: String {
        description
    }
}
