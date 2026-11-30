import Foundation

/// When a calendar event happens, the way the calendar reports it.
enum CalendarWhen: Equatable, Sendable {
    case allDay(CalendarDay)
    case at(Date)
}
