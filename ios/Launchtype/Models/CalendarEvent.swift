import Foundation

/// One event of the user's Google Calendar, as `%` mode lists it.
struct CalendarEvent: Equatable, Sendable {
    /// The calendar's id for the event. A repeating event's occurrences all
    /// share one, so it is `startKey` that tells them apart.
    var id: String
    /// The instant the script said the event starts at, exactly as it said
    /// it: handed back with the id, it is how the script finds the event again
    /// to change it.
    var startKey: String
    var title: String
    var when: CalendarWhen

    /// The day the event is on, here.
    func day(in timeZone: TimeZone = .current) -> CalendarDay {
        switch when {
        case .allDay(let day): day
        case .at(let date): CalendarDay(date, in: timeZone)
        }
    }
}
