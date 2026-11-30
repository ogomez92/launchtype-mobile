import Foundation

/// What one `{{name}}` stands for when it is not a question.
///
/// The desktop app has three kinds — a folder path, "let the OS pick the
/// opener", and text. A phone has no machine folders and no browser
/// executables, so only two are left here.
enum VariableValue: Equatable, Sendable {
    /// Text to put in the placeholder's place: a clock reading, or what the
    /// user wrote for a name of their own. The text is itself expanded, so one
    /// variable can be written in terms of others.
    case text(String)

    /// A name Launchtype reserves but cannot answer on iOS: the desktop's
    /// folder variables (`{{home}}`, `{{programfiles}}`, …) and browser
    /// variables (`{{browser}}`, `{{chrome}}`, …). It is never asked as a
    /// question and never redefined by the user, and it is left in the output
    /// exactly as it was written.
    case unavailable
}
