import Foundation

/// One thing a command or a snippet has to be told before it can be used.
enum VariableAsk: Equatable, Sendable {
    /// `{{query}}`: one question per occurrence, in reading order.
    case positional

    /// `{{informe}}`: asked once, then filled in everywhere it appears. The
    /// string is the name as it was first written, because that is what gets
    /// read out when the question is put.
    case named(String)

    /// The name to announce, or nil for the anonymous `{{query}}`.
    var name: String? {
        switch self {
        case .positional: nil
        case .named(let name): name
        }
    }

    /// The prompt for this question, exactly as the desktop app words it.
    ///
    /// `number` counts from 1 and is given even when there is only one
    /// question, so "parameter 2" never arrives without a "parameter 1" having
    /// been heard first. A named question leads with its name — that is the
    /// part that says what to type.
    func prompt(number: Int) -> String {
        switch self {
        case .positional: "Query parameter \(number)"
        case .named(let name): "\(name), query parameter \(number)"
        }
    }
}
