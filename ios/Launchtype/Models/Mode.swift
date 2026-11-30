import Foundation

/// The launcher modes, in menu order. Each mirrors a desktop Launchtype mode
/// and keeps its trigger character: typing that character alone in an empty
/// search field switches mode, exactly like the desktop app.
enum Mode: String, CaseIterable, Identifiable, Sendable {
    case commands
    case snippets
    /// The `{{name}}` variables the user has written for themselves, which
    /// snippets and commands alike expand.
    case variables
    case emoji
    case timers
    case alarms
    /// The next month of the user's Google Calendar, and a way to add to it.
    case calendar
    /// "Does it work?": paste a link or an email address, and find out.
    case check
    case vault

    var id: String { rawValue }

    /// The character that switches to this mode when typed into an empty
    /// field. `.` returns to commands, matching the desktop app.
    var triggerChar: Character {
        switch self {
        case .commands: "."
        case .snippets: "-"
        case .variables: "_"
        case .emoji: ":"
        case .timers: "["
        case .alarms: "]"
        case .calendar: "%"
        case .check: "\""
        case .vault: "*"
        }
    }

    /// Menu label.
    var title: String {
        switch self {
        case .commands: "Commands"
        case .snippets: "Snippets"
        case .variables: "Substitution variables"
        case .emoji: "Emoji"
        case .timers: "Timers"
        case .alarms: "Alarms"
        case .calendar: "Google Calendar"
        case .check: "Does it work?"
        case .vault: "Vault"
        }
    }

    /// The singular noun for one item of this mode, for "Add command"-style
    /// button labels; nil for a mode nothing can be added to.
    var itemName: String? {
        switch self {
        case .commands: "command"
        case .snippets: "snippet"
        case .variables: "variable"
        case .timers: "timer"
        case .alarms: "alarm"
        case .calendar: "event"
        case .vault: "vault entry"
        case .emoji, .check: nil
        }
    }

    /// What VoiceOver announces on entering the mode — the desktop phrases.
    var announcement: String {
        switch self {
        case .commands: "commands mode"
        case .snippets: "snippet mode"
        case .variables: "substitution variables mode"
        case .emoji: "emoji mode, type a description and press enter to copy"
        case .timers: "timers mode"
        case .alarms: "alarms mode"
        case .calendar: "Google Calendar mode"
        case .check: "does it work mode, paste a link or an email address and press enter"
        case .vault: "encrypted vault mode"
        }
    }

    /// Whether the search field filters this mode's list. In "Does it work?"
    /// it holds the next thing to check instead.
    var searches: Bool {
        self != .check
    }

    /// What the search field says it is for.
    var fieldPrompt: String {
        self == .check ? "Link or email address to check" : "Search \(title.lowercased())"
    }

    /// The iOS keyboard writes a double quote as a curly one, so those switch
    /// to "Does it work?" as the straight one does.
    private static let curlyQuotes: Set<Character> = ["\u{201C}", "\u{201D}", "\u{201E}", "\u{00AB}", "\u{00BB}"]

    static func forTrigger(_ character: Character) -> Mode? {
        if curlyQuotes.contains(character) {
            return .check
        }
        return allCases.first { $0.triggerChar == character }
    }
}
