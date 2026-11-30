import Foundation

/// Where Google Calendar mode is with fetching the next month of events.
enum CalendarState: Equatable, Sendable {
    /// No script to talk to yet.
    case notSetUp
    case loading
    case loaded([CalendarEvent])
    /// The fetch failed, and why.
    case failed(String)
}
