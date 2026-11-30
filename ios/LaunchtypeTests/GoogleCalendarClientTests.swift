import Foundation
import Testing
@testable import Launchtype

/// The calendar client's reading of what the script answers, and the settings
/// that say which script to talk to — above all that a `settings.json`
/// brought over from the desktop app is enough on its own.
@MainActor
struct GoogleCalendarClientTests {
    private func json(_ text: String) throws -> JSONValue {
        try JSONDecoder().decode(JSONValue.self, from: Data(text.utf8))
    }

    @Test func eventsAreReadAsTimedOrAllDay() throws {
        let timed = try #require(GoogleCalendarClient.parseEvent(
            try json(#"{"id": "abc", "title": "Dentist", "start": "2026-10-23T06:00:00.000Z"}"#)
        ))
        #expect(timed.title == "Dentist")
        #expect(timed.id == "abc")
        #expect(timed.startKey == "2026-10-23T06:00:00.000Z")
        #expect(timed.when == .at(Date(timeIntervalSince1970: 1_792_735_200)))

        let allDay = try #require(GoogleCalendarClient.parseEvent(try json("""
            {"id": "def", "title": "Holiday", "start": "2026-10-14T22:00:00.000Z", "date": "2026-10-15"}
            """)))
        #expect(allDay.when == .allDay(try #require(CalendarDay(year: 2026, month: 10, day: 15))))

        #expect(GoogleCalendarClient.parseEvent(try json(#"{"id": "x", "title": "No time"}"#)) == nil)
    }

    @Test func instantsGoOutInAFormTheScriptReads() {
        // JavaScript's `new Date(...)` takes ISO 8601 in UTC.
        #expect(GoogleCalendarClient.instant(Date(timeIntervalSince1970: 1_792_735_200)) == "2026-10-23T06:00:00Z")
        #expect(GoogleCalendarClient.parseInstant("2026-10-23T06:00:00Z") == Date(timeIntervalSince1970: 1_792_735_200))
        #expect(GoogleCalendarClient.parseInstant("yesterday") == nil)
    }

    @Test func aMovedEventKeepsItsTimeOfDay() throws {
        let madrid = try #require(TimeZone(identifier: "Europe/Madrid"))
        let original = try #require(CalendarDay(year: 2026, month: 10, day: 23)).date(hour: 17, minute: 30, in: madrid)
        // Across the end of summer time: still 17:30 on the wall clock.
        let target = try #require(CalendarDay(year: 2026, month: 10, day: 27))
        let moved = GoogleCalendarClient.moved(original, to: target, timeZone: madrid)
        #expect(moved == target.date(hour: 17, minute: 30, in: madrid))
    }

    @Test func theScriptsErrorsBecomeOurs() throws {
        #expect(throws: CalendarError(
            message: "The calendar script refused the secret. Set Google Calendar up again.",
            unauthorized: true
        )) {
            try GoogleCalendarClient.answer(from: Data(#"{"error": "unauthorized"}"#.utf8))
        }
        #expect(throws: CalendarError(
            message: "That event is no longer on the calendar. It may have been moved or deleted."
        )) {
            try GoogleCalendarClient.answer(from: Data(#"{"error": "not found"}"#.utf8))
        }
        // Google's sign-in page, when the deployment is not open to anyone.
        #expect(throws: CalendarError.self) {
            try GoogleCalendarClient.answer(from: Data("<html>Sign in</html>".utf8))
        }
        let ok = try GoogleCalendarClient.answer(from: Data(#"{"ok": true}"#.utf8))
        #expect(ok["ok"] == .bool(true))
    }

    @Test func aDesktopSettingsFileBringsItsCalendarWithIt() throws {
        let settings = try JSONDecoder().decode(AppSettings.self, from: Data("""
            {"google_calendar_url": "https://script.google.com/macros/s/abc/exec",
             "google_calendar_token": "0123456789abcdef0123456789abcdef", "date_format": "eu"}
            """.utf8))
        #expect(settings.googleCalendarConfigured)
        #expect(settings.googleCalendarURL == "https://script.google.com/macros/s/abc/exec")
        #expect(settings.googleCalendarToken == "0123456789abcdef0123456789abcdef")
        #expect(settings.dayFirst)

        let bare = try JSONDecoder().decode(AppSettings.self, from: Data("{}".utf8))
        #expect(!bare.googleCalendarConfigured)
        #expect(!bare.dayFirst, "the US order is the default")
        // A URL without a secret is not a calendar that can be talked to.
        let half = try JSONDecoder().decode(
            AppSettings.self,
            from: Data(#"{"google_calendar_url": "https://script.google.com/x"}"#.utf8)
        )
        #expect(!half.googleCalendarConfigured)
    }

    @Test func settingUpTheCalendarLeavesTheDesktopsOtherKeysAlone() throws {
        let url = FileManager.default.temporaryDirectory.appending(path: "settings-\(UUID().uuidString).json")
        defer { try? FileManager.default.removeItem(at: url) }
        try Data(#"{"enable_sounds": false, "ssh_host": "example.org", "ssh_port": 2222}"#.utf8).write(to: url)

        let store = SettingsStore(url: url)
        #expect(!store.settings.googleCalendarConfigured)
        store.setGoogleCalendar(url: "https://script.google.com/macros/s/abc/exec", token: "s3cret")
        #expect(store.settings.googleCalendarConfigured)
        #expect(!store.settings.enableSounds)

        let written = try #require(
            try JSONSerialization.jsonObject(with: Data(contentsOf: url)) as? [String: Any]
        )
        #expect(written["ssh_host"] as? String == "example.org")
        #expect(written["ssh_port"] as? Int == 2222)
        #expect(written["enable_sounds"] as? Bool == false)
        #expect(written["google_calendar_token"] as? String == "s3cret")

        // And a file replaced underneath it — a backup import — is picked up.
        try Data(#"{"google_calendar_url": "https://script.google.com/other", "google_calendar_token": "t"}"#.utf8)
            .write(to: url)
        store.reload()
        #expect(store.settings.googleCalendarURL == "https://script.google.com/other")
    }
}
