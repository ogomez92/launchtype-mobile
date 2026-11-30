import Foundation

/// A Google Calendar row that does something rather than being an event.
enum CalendarAction: Equatable, Sendable {
    /// Walk through deploying the script, the first time or again.
    case setup
    /// Fetch the events again.
    case refresh
    /// The fetch is still running; activating the row only says so.
    case loading
}
