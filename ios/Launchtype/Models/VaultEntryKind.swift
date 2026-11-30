import Foundation

/// What kind of secret a vault entry holds, which decides what activating it
/// does: copy the stored text, copy the six digits derived from it, or save a
/// document back out.
///
/// Serialised as a lowercase string and defaulted on read — the desktop app's
/// shape — so entries written before the field existed load as passwords
/// instead of failing to open.
enum VaultEntryKind: String, Codable, Equatable, Sendable {
    case password
    /// The secret is an `otpauth://` URI or a bare base32 seed; see ``Totp``.
    case totp
    /// A document, kept in the entry's blob.
    case file
    /// A folder, kept in the entry's blob as a zip of it.
    case folder

    /// Whether the entry's contents are a blob rather than its secret text.
    var holdsFile: Bool {
        self == .file || self == .folder
    }
}
