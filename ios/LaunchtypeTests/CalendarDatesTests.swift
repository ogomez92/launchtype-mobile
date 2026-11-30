import Foundation
import Testing
@testable import Launchtype

/// Port of the desktop `calendar.rs` tests: reading the date the user types,
/// and turning an event into the sentence the list shows.
struct CalendarDatesTests {
    private func date(_ year: Int, _ month: Int, _ day: Int) -> CalendarDay? {
        CalendarDay(year: year, month: month, day: day)
    }

    private var today: CalendarDay {
        CalendarDay(year: 2026, month: 10, day: 14) ?? CalendarDay(.now)
    }

    private func us(_ input: String) -> CalendarDay? {
        CalendarDates.parseDate(input, today: today, dayFirst: false)
    }

    private func eu(_ input: String) -> CalendarDay? {
        CalendarDates.parseDate(input, today: today, dayFirst: true)
    }

    @Test func eightDigitsAreAFullDate() {
        #expect(us("20270925") == date(2027, 9, 25))
        #expect(us("20251001") == date(2025, 10, 1))
        #expect(eu("20150110") == date(2015, 10, 1))
        #expect(eu("20272509") == date(2027, 9, 25))
    }

    @Test func fourOrThreeDigitsAreMonthAndDayOfThisYear() {
        #expect(us("1225") == date(2026, 12, 25))
        #expect(us("0925") == date(2026, 9, 25))
        #expect(us("925") == date(2026, 9, 25))
        #expect(eu("2512") == date(2026, 12, 25))
        #expect(eu("0109") == date(2026, 9, 1))
        #expect(eu("109") == date(2026, 9, 1))
    }

    @Test func oneOrTwoDigitsAreADayOfThisMonth() {
        #expect(us("25") == date(2026, 10, 25))
        #expect(us("5") == date(2026, 10, 5))
        #expect(us(" 05 ") == date(2026, 10, 5))
        #expect(eu("25") == date(2026, 10, 25))
    }

    @Test func daysTheCalendarDoesNotHaveAreRefused() {
        #expect(us("32") == nil)
        #expect(us("0231") == nil)
        #expect(us("1301") == nil)
        #expect(us("0") == nil)
        #expect(us("20270229") == nil)
        #expect(eu("0925") == nil)
        #expect(eu("20260925") == nil)
    }

    @Test func anythingButThoseLengthsOfDigitsIsRefused() {
        #expect(us("") == nil)
        #expect(us("25/09") == nil)
        #expect(us("tomorrow") == nil)
        #expect(us("260925") == nil)
        #expect(us("12345") == nil)
        // Digits from another script are not what the keyboard is asked for.
        #expect(us("٢٥") == nil)
    }

    @Test func fullDatesAreWrittenBackInTheChosenOrder() throws {
        let day = try #require(date(2026, 9, 5))
        #expect(CalendarDates.digits(day, dayFirst: false) == "20260905")
        #expect(CalendarDates.digits(day, dayFirst: true) == "20260509")
        for dayFirst in [false, true] {
            let written = CalendarDates.digits(day, dayFirst: dayFirst)
            #expect(CalendarDates.parseDate(written, today: today, dayFirst: dayFirst) == day)
        }
    }

    @Test func theHintShowsTheChosenOrder() {
        #expect(
            CalendarDates.dateHint(today: today, dayFirst: false)
                == "a day like 25, a month and day like 0925, or a full date like 20260925"
        )
        #expect(
            CalendarDates.dateHint(today: today, dayFirst: true)
                == "a day like 25, a day and month like 2509, or a full date like 20262509"
        )
    }

    @Test func nearDaysAreNamedAndFarOnesSpelledOut() throws {
        #expect(CalendarDates.dayLabel(today, today: today) == "today")
        #expect(CalendarDates.dayLabel(try #require(date(2026, 10, 15)), today: today) == "tomorrow")
        #expect(CalendarDates.dayLabel(try #require(date(2026, 10, 23)), today: today) == "Friday 23 October")
        #expect(CalendarDates.dayLabel(try #require(date(2027, 1, 4)), today: today) == "Monday 4 January 2027")
        // Tomorrow across a month and a year boundary.
        let newYearsEve = try #require(date(2026, 12, 31))
        #expect(CalendarDates.dayLabel(try #require(date(2027, 1, 1)), today: newYearsEve) == "tomorrow")
    }

    @Test func eventLabelsCarryTheTimeOnlyWhenThereIsOne() throws {
        let madrid = try #require(TimeZone(identifier: "Europe/Madrid"))
        let start = try #require(date(2026, 10, 23)).date(hour: 8, in: madrid)
        let timed = CalendarEvent(id: "", startKey: "", title: "Dentist", when: .at(start))
        #expect(CalendarDates.eventLabel(timed, today: today, timeZone: madrid) == "Friday 23 October, 08:00, Dentist")
        let allDay = CalendarEvent(
            id: "", startKey: "", title: "Holiday", when: .allDay(try #require(date(2026, 10, 15)))
        )
        #expect(CalendarDates.eventLabel(allDay, today: today, timeZone: madrid) == "tomorrow, Holiday")
    }

    @Test func allDayEventsGoAheadOfTheTimedOnesOnTheirDay() throws {
        let madrid = try #require(TimeZone(identifier: "Europe/Madrid"))
        let day = try #require(date(2026, 10, 23))
        let late = CalendarEvent(id: "late", startKey: "", title: "", when: .at(day.date(hour: 18, in: madrid)))
        let early = CalendarEvent(id: "early", startKey: "", title: "", when: .at(day.date(hour: 8, in: madrid)))
        let whole = CalendarEvent(id: "whole", startKey: "", title: "", when: .allDay(day))
        let before = CalendarEvent(id: "before", startKey: "", title: "", when: .allDay(today))
        let sorted = CalendarDates.sorted([late, whole, early, before], timeZone: madrid)
        #expect(sorted.map(\.id) == ["before", "whole", "early", "late"])
    }

    @Test func theScriptCarriesTheToken() {
        let script = CalendarScript.source(token: "s3cret")
        #expect(script.contains("const TOKEN = 's3cret';"))
        #expect(!script.contains("__TOKEN__"))
        // A generated secret is 32 hex digits, the desktop app's shape.
        let token = CalendarScript.newToken()
        #expect(token.count == 32)
        #expect(token.allSatisfy { $0.isHexDigit && !$0.isUppercase })
    }
}
