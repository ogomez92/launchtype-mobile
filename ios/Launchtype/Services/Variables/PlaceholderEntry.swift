import Foundation

/// One variable of the user's own: a name and the text it stands for.
struct PlaceholderEntry: Equatable, Sendable, Identifiable {
    /// The name as the user wrote it, trimmed, without braces.
    var name: String

    /// The text `{{name}}` stands for, inserted exactly as written.
    var text: String

    /// The case-folded name. Two entries of one ``Placeholders`` never share
    /// it, so it is stable for lists.
    var id: String { Placeholders.fold(name) }
}
