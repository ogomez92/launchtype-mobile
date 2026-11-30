/// One row of the mode's list: the text as it was pasted, so it can be checked
/// again, and how it went.
struct CheckRecord: Sendable, Equatable, Identifiable {
    /// How many past checks the list keeps. They last until the app closes,
    /// and nobody goes back through more than this.
    static let maxRows = 50

    let text: String
    let outcome: CheckOutcome

    /// The pasted text: a list never holds two rows for the same text.
    var id: String { text }

    /// How the row reads in the list: the answer first, then what was asked.
    var label: String { "\(outcome.sentence) \(text)" }

    /// `rows` with `record` added at the top, replacing any earlier check of
    /// the same text and dropping the oldest rows beyond `maxRows`.
    static func adding(_ record: CheckRecord, to rows: [CheckRecord]) -> [CheckRecord] {
        var rows = rows.filter { $0.text != record.text }
        rows.insert(record, at: 0)
        return Array(rows.prefix(maxRows))
    }
}
