import Foundation

/// What a planned entry holds, for the counts the user is shown before
/// anything is written. All but ``code`` are stored as
/// ``VaultEntryKind/password``: activating them copies them as they are.
enum BitwardenImportCategory: Equatable, Sendable {
    case password
    /// An authenticator seed, stored as ``VaultEntryKind/totp``.
    case code
    /// Card details, identity fields, notes, keys and custom fields.
    case other
}
