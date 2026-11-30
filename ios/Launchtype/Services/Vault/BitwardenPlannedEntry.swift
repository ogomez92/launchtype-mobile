import Foundation

/// An entry the import would add.
///
/// A plan is built, shown as a count, and applied, and for that whole time it
/// is the user's entire password list sitting in this process — so a plan
/// should be dropped as soon as it has been applied or turned down, and never
/// logged. The description below leaves the secret out for the same reason.
struct BitwardenPlannedEntry: Equatable, Sendable {
    var name: String
    var secret: String
    var kind: VaultEntryKind
    var category: BitwardenImportCategory
}

extension BitwardenPlannedEntry: CustomStringConvertible, CustomDebugStringConvertible {
    var description: String {
        "BitwardenPlannedEntry(name: \(name), secret: <redacted>, kind: \(kind), category: \(category))"
    }

    var debugDescription: String {
        description
    }
}
