import Foundation

/// What an import would do, worked out before anything is written so the user
/// can be told and can say no. Built by ``BitwardenImport/plan(items:existingNames:)``.
struct BitwardenImportPlan: Equatable, Sendable {
    var entries: [BitwardenPlannedEntry] = []
    /// Entries skipped because one of that name is already in the vault.
    var alreadyThere = 0
    /// Items carrying nothing worth copying, such as a login that is only a
    /// bookmark or holds only a passkey.
    var empty = 0
    /// Items of a type this version does not know.
    var unsupported = 0
    /// Names whose authenticator seed could not be read. Kept as names rather
    /// than a count because this is the one failure the user may want to go
    /// and fix by hand.
    var unreadableCodes: [String] = []

    var passwords: Int {
        count(.password)
    }

    var codes: Int {
        count(.code)
    }

    /// Card details, identity fields, notes, keys and custom fields.
    var others: Int {
        count(.other)
    }

    /// Whether there is nothing to add, in which case ``nothingToImportText``
    /// says why.
    var isEmpty: Bool {
        entries.isEmpty
    }

    private func count(_ category: BitwardenImportCategory) -> Int {
        entries.count { $0.category == category }
    }

    /// The question that closes the confirmation, after ``summaryText``.
    static let confirmationQuestion = "Add them to the vault now?"

    /// What the import found, a paragraph per thing worth knowing.
    ///
    /// Worth showing before anything is written even though the import never
    /// overwrites: the wrong file can turn up hundreds of entries that belong
    /// to something else, and finding that out before they are in the vault is
    /// much better than deleting them one at a time afterwards.
    var summaryText: String {
        var paragraphs = [
            "Found \(passwords) passwords, \(codes) authenticator codes and \(others) other details, "
                + "such as card numbers, notes and custom fields, to add."
        ]
        if alreadyThere > 0 {
            paragraphs.append(
                "\(alreadyThere) are already in this vault under the same name and will be left alone."
            )
        }
        if unsupported > 0 {
            paragraphs.append(
                "\(unsupported) items are of a kind this version does not know, and will be skipped."
            )
        }
        if !unreadableCodes.isEmpty {
            paragraphs.append(
                "The authenticator seed could not be read for: \(unreadableCodes.joined(separator: ", ")). "
                    + "Everything else about those items still comes across."
            )
        }
        return paragraphs.joined(separator: "\n\n")
    }

    /// ``summaryText`` followed by ``confirmationQuestion``: the whole body of
    /// the desktop app's confirmation box.
    var confirmationText: String {
        summaryText + "\n\n" + Self.confirmationQuestion
    }

    /// Why an import found nothing. "Nothing to import" on its own would leave
    /// the user guessing between an empty export, a vault that already holds
    /// it all, and an export full of things this vault cannot store.
    var nothingToImportText: String {
        if alreadyThere > 0 {
            return "Nothing new to import: all \(alreadyThere) entries found are already in this vault."
        }
        if unsupported > 0 {
            return "Nothing to import: the \(unsupported) items found are of a kind this version does not know."
        }
        return "Nothing to import: that export holds no passwords, codes or other details to copy."
    }

    /// What to announce once the plan has been applied: how many entries went
    /// in, and how many could not be saved if any could not.
    static func resultAnnouncement(added: Int, failed: Int) -> String {
        var spoken = "\(added) added to the vault"
        if failed > 0 {
            spoken += " \(failed) could not be saved."
        }
        return spoken
    }
}
