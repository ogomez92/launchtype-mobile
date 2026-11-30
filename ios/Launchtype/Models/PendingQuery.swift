import Foundation

/// Questions being asked in the search field, one at a time: a command's
/// `{{query}}`, a snippet's `{{names}}`, or the title and day of a calendar
/// event. While one of these is up the field takes an answer rather than
/// searching.
struct PendingQuery: Equatable, Sendable {
    enum Target: Equatable, Sendable {
        case command(Command)
        case snippet(Snippet)
        case calendarAdd
        case calendarEdit(CalendarEvent)
    }

    var target: Target
    var asks: [VariableAsk]
    var answers: [String] = []

    /// Which question is being asked now, counting from zero.
    var index: Int { answers.count }

    var isComplete: Bool { answers.count >= asks.count }

    var isCalendar: Bool {
        switch target {
        case .calendarAdd, .calendarEdit: true
        case .command, .snippet: false
        }
    }
}
