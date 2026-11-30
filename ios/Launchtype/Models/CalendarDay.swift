import Foundation

/// A day on the Gregorian calendar with no time or time zone attached — what
/// an all-day event is on, and what a typed date names.
struct CalendarDay: Equatable, Hashable, Comparable, Sendable {
    var year: Int
    var month: Int
    var day: Int

    /// Fixed to Gregorian whatever the device calendar is: the digits the user
    /// types and the dates Google hands back are both Gregorian.
    private static let gregorian = Calendar(identifier: .gregorian)

    /// Nil for a day the calendar does not have (31 February, month 13).
    init?(year: Int, month: Int, day: Int) {
        let components = DateComponents(year: year, month: month, day: day)
        guard year > 0, month >= 1, day >= 1, components.isValidDate(in: Self.gregorian) else {
            return nil
        }
        self.year = year
        self.month = month
        self.day = day
    }

    /// The day `date` falls on in `timeZone`.
    init(_ date: Date, in timeZone: TimeZone = .current) {
        var calendar = Self.gregorian
        calendar.timeZone = timeZone
        let components = calendar.dateComponents([.year, .month, .day], from: date)
        year = components.year ?? 1
        month = components.month ?? 1
        day = components.day ?? 1
    }

    /// Read `yyyy-MM-dd`, the way the calendar script writes an all-day date.
    init?(iso text: String) {
        let parts = text.split(separator: "-", omittingEmptySubsequences: false)
        guard parts.count == 3,
              let year = Int(parts[0]), let month = Int(parts[1]), let day = Int(parts[2]) else {
            return nil
        }
        self.init(year: year, month: month, day: day)
    }

    /// `yyyy-MM-dd`.
    var iso: String {
        "\(Self.padded(year, to: 4))-\(Self.padded(month, to: 2))-\(Self.padded(day, to: 2))"
    }

    /// The day after this one.
    var next: CalendarDay {
        adding(days: 1)
    }

    func adding(days: Int) -> CalendarDay {
        var calendar = Self.gregorian
        calendar.timeZone = .gmt
        guard let start = calendar.date(from: DateComponents(year: year, month: month, day: day)),
              let moved = calendar.date(byAdding: .day, value: days, to: start) else {
            return self
        }
        return CalendarDay(moved, in: .gmt)
    }

    /// 1 for Sunday through 7 for Saturday.
    var weekday: Int {
        var calendar = Self.gregorian
        calendar.timeZone = .gmt
        guard let date = calendar.date(from: DateComponents(year: year, month: month, day: day)) else {
            return 1
        }
        return calendar.component(.weekday, from: date)
    }

    /// `hour:minute` on this day in `timeZone`. A clock change can skip or
    /// repeat that time, in which case the calendar's nearest reading is near
    /// enough.
    func date(hour: Int, minute: Int = 0, in timeZone: TimeZone = .current) -> Date {
        var calendar = Self.gregorian
        calendar.timeZone = timeZone
        let components = DateComponents(year: year, month: month, day: day, hour: hour, minute: minute)
        return calendar.date(from: components) ?? .now
    }

    static func < (left: CalendarDay, right: CalendarDay) -> Bool {
        (left.year, left.month, left.day) < (right.year, right.month, right.day)
    }

    /// `value` in decimal, zero-padded on the left to `width` digits.
    static func padded(_ value: Int, to width: Int) -> String {
        let digits = String(value)
        return String(repeating: "0", count: max(0, width - digits.count)) + digits
    }
}
