import Foundation

/// Google Calendar mode (`%`): the parts with no I/O in them — reading the
/// date the user types, and turning an event into the sentence the list
/// shows. A port of the desktop `calendar.rs`.
enum CalendarDates {
    /// How far ahead the list looks, counting today.
    static let daysAhead = 30

    /// The hour every new event starts at: early enough that the calendar's
    /// reminder arrives at the start of the day.
    static let eventHour = 8

    private static let weekdayNames = [
        "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday",
    ]

    private static let monthNames = [
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    ]

    /// Read a typed date. The year always leads; `dayFirst` says whether the
    /// day comes before the month (the European order, `20150110` for
    /// 1 October) or after it (the US one, `20251001`). In the US order
    /// `20260925` is a full date, `0925` (or `925`) a month and day of this
    /// year, and `25` (or `5`) a day of this month; the European order swaps
    /// the day and the month in the first two. Anything that is not all
    /// digits, or names a day the calendar does not have, is nil.
    static func parseDate(_ input: String, today: CalendarDay, dayFirst: Bool) -> CalendarDay? {
        let digits = Array(input.trimmingCharacters(in: .whitespaces))
        guard !digits.isEmpty, digits.allSatisfy({ $0.isASCII && $0.isNumber }) else {
            return nil
        }
        func number(_ range: Range<Int>) -> Int? {
            Int(String(digits[range]))
        }
        let year: Int?
        let first: Int?
        let second: Int?
        switch digits.count {
        case 1, 2:
            guard let day = number(0..<digits.count) else {
                return nil
            }
            return CalendarDay(year: today.year, month: today.month, day: day)
        case 3:
            (year, first, second) = (today.year, number(0..<1), number(1..<3))
        case 4:
            (year, first, second) = (today.year, number(0..<2), number(2..<4))
        case 8:
            (year, first, second) = (number(0..<4), number(4..<6), number(6..<8))
        default:
            return nil
        }
        guard let year, let first, let second else {
            return nil
        }
        let (month, day) = dayFirst ? (second, first) : (first, second)
        return CalendarDay(year: year, month: month, day: day)
    }

    /// `day` written the way ``parseDate(_:today:dayFirst:)`` reads a full one.
    static func digits(_ day: CalendarDay, dayFirst: Bool) -> String {
        let year = CalendarDay.padded(day.year, to: 4)
        let month = CalendarDay.padded(day.month, to: 2)
        let dayOfMonth = CalendarDay.padded(day.day, to: 2)
        return dayFirst ? year + dayOfMonth + month : year + month + dayOfMonth
    }

    /// How to type a day, said out loud: what the short and full forms look
    /// like in the order the user has chosen, using 25 September of this year.
    static func dateHint(today: CalendarDay, dayFirst: Bool) -> String {
        let example = CalendarDay(year: today.year, month: 9, day: 25) ?? today
        let full = digits(example, dayFirst: dayFirst)
        let pair = dayFirst ? "a day and month" : "a month and day"
        return "a day like 25, \(pair) like \(full.dropFirst(4)), or a full date like \(full)"
    }

    /// A day the way it is said: "today", "tomorrow", or "Friday 25
    /// September", with the year only when it is not this one.
    static func dayLabel(_ day: CalendarDay, today: CalendarDay) -> String {
        if day == today {
            return "today"
        }
        if day == today.next {
            return "tomorrow"
        }
        let weekday = weekdayNames[(day.weekday - 1) % 7]
        let month = monthNames[(day.month - 1) % 12]
        let spoken = "\(weekday) \(day.day) \(month)"
        return day.year == today.year ? spoken : "\(spoken) \(day.year)"
    }

    /// One row of the list: the day first, since that is what the list is in
    /// order of, then the time for events that have one, then the title.
    static func eventLabel(_ event: CalendarEvent, today: CalendarDay, timeZone: TimeZone = .current) -> String {
        let day = dayLabel(event.day(in: timeZone), today: today)
        switch event.when {
        case .allDay:
            return "\(day), \(event.title)"
        case .at(let date):
            var calendar = Calendar(identifier: .gregorian)
            calendar.timeZone = timeZone
            let time = calendar.dateComponents([.hour, .minute], from: date)
            let hour = CalendarDay.padded(time.hour ?? 0, to: 2)
            let minute = CalendarDay.padded(time.minute ?? 0, to: 2)
            return "\(day), \(hour):\(minute), \(event.title)"
        }
    }

    /// Soonest first, with all-day events ahead of the timed ones on their
    /// day.
    static func sorted(_ events: [CalendarEvent], timeZone: TimeZone = .current) -> [CalendarEvent] {
        events.enumerated()
            .sorted { left, right in
                let leftDay = left.element.day(in: timeZone)
                let rightDay = right.element.day(in: timeZone)
                if leftDay != rightDay {
                    return leftDay < rightDay
                }
                switch (left.element.when, right.element.when) {
                case (.allDay, .at): return true
                case (.at, .allDay): return false
                case (.at(let first), .at(let second)) where first != second: return first < second
                default: return left.offset < right.offset
                }
            }
            .map(\.element)
    }
}
