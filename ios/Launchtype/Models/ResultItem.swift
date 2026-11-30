import Foundation

/// One row of the results list, whatever the mode. The label is computed when
/// the list is built (timer rows need the live countdown), and the kind
/// carries what activating the row needs.
struct ResultItem: Identifiable, Equatable, Sendable {
    enum Kind: Equatable, Sendable {
        /// A launchable command and the URL it opens.
        case command(Command, URL)
        case snippet(Snippet)
        /// One of the user's own `{{name}}` variables.
        case variable(PlaceholderEntry)
        case emoji(EmojiEntry)
        case timer(TimerDef)
        case alarm(AlarmDef)
        case calendarEvent(CalendarEvent)
        /// A calendar row that does something rather than being an event.
        case calendarAction(CalendarAction)
        /// A link or an email address that has been checked, and the answer.
        case check(CheckRecord)
        /// One entry of the encrypted vault. The secret is deliberately
        /// absent: rows are rebuilt on every keystroke and read out loud, so
        /// it is decrypted only when the row is activated.
        case vaultEntry(VaultEntry)
        /// A vault row that does something rather than holding a secret.
        case vaultAction(VaultAction)
    }

    let id: String
    let label: String
    let kind: Kind

    /// Whether the row offers Edit. The emoji catalog is built in, and an
    /// action row is an instruction rather than a thing.
    var isEditable: Bool {
        switch kind {
        case .command, .snippet, .variable, .timer, .alarm, .calendarEvent, .vaultEntry: true
        case .emoji, .calendarAction, .check, .vaultAction: false
        }
    }

    /// Whether the row offers Delete. A calendar event can be changed from
    /// here but not removed, as on the desktop.
    var isDeletable: Bool {
        switch kind {
        case .command, .snippet, .variable, .timer, .alarm, .vaultEntry: true
        case .emoji, .calendarEvent, .calendarAction, .check, .vaultAction: false
        }
    }
}
