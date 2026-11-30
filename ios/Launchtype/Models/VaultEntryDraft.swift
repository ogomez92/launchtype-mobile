import Foundation

/// What the add/edit sheet reads and writes: an entry with its secret, which
/// only exists while that sheet is up.
///
/// `id` is nil for a new entry and the existing uuid when editing, so saving
/// replaces the entry rather than making a second one.
struct VaultEntryDraft: Equatable, Sendable {
    var id: String?
    var name = ""
    var shortcut = ""
    var secret = ""
    /// What the entry holds. A file or folder draft has no secret: for a new
    /// one the contents are picked after the form, and an existing one can
    /// only have its name and shortcut changed.
    var kind: VaultEntryKind = .password
}
