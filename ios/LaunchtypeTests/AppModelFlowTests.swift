import Foundation
import Testing
@testable import Launchtype

/// The model's own behaviour around the search field: what is typed goes
/// away once it has been used, and questions are asked and answered there.
@MainActor
struct AppModelFlowTests {
    /// Stands in for the view's `onChange(of: query)`.
    private func type(_ text: String, into model: AppModel) {
        let old = model.query
        model.query = text
        model.queryChanged(from: old, to: text)
    }

    @Test func whatWasTypedGoesAwayOnceARowIsRun() throws {
        let model = AppModel()
        model.mode = .emoji
        type("fire", into: model)
        #expect(!model.results.isEmpty)
        #expect(model.submit() == nil)
        #expect(model.query.isEmpty, "Return runs the first row and empties the field")

        type("heart", into: model)
        let row = try #require(model.results.first)
        _ = model.activate(row)
        #expect(model.query.isEmpty, "so does running a row directly")
    }

    @Test func aSnippetWithAQuestionAsksInTheField() {
        let model = AppModel()
        model.mode = .snippets
        type("inf", into: model)
        model.copy(Snippet(fileName: "informe.txt", content: "Hola {{nombre}}, informe de {{informe}} para {{Nombre}}."))
        let pending = model.pending
        #expect(pending?.asks == [.named("nombre"), .named("informe")], "a name is asked once however often it appears")
        #expect(model.query.isEmpty)
        #expect(model.fieldPrompt == "nombre, query parameter 1")
        #expect(model.results.isEmpty, "nothing filters while an answer is typed")

        // An answer may start with a mode's trigger character.
        type("-", into: model)
        #expect(model.mode == .snippets)
        #expect(model.pending != nil)
        #expect(model.submit() == nil)
        #expect(model.fieldPrompt == "informe, query parameter 2")
        #expect(model.query.isEmpty)

        type("ventas", into: model)
        #expect(model.submit() == nil)
        #expect(model.pending == nil)
        #expect(model.query.isEmpty)
        #expect(model.fieldPrompt == "Search snippets")
    }

    @Test func cancellingAQuestionRunsNothing() {
        let model = AppModel()
        model.copy(Snippet(fileName: "x.txt", content: "{{algo}}"))
        #expect(model.pending != nil)
        type("half an answer", into: model)
        model.cancelPending()
        #expect(model.pending == nil)
        #expect(model.query.isEmpty)
    }

    @Test func switchingModeDropsAQuestionLeftUnanswered() {
        let model = AppModel()
        model.copy(Snippet(fileName: "x.txt", content: "{{algo}}"))
        model.mode = .timers
        model.modeChanged()
        #expect(model.pending == nil)
    }

    @Test func aCalendarEventIsAskedForAsATitleThenADay() {
        let model = AppModel()
        model.startPending(PendingQuery(target: .calendarAdd, asks: [.positional, .positional]))
        #expect(model.fieldPrompt == "Event title")

        // No title: refused, and still the first question.
        #expect(model.submit() == nil)
        #expect(model.pending?.index == 0)

        type("Dentist", into: model)
        _ = model.submit()
        #expect(model.pending?.answers == ["Dentist"])
        #expect(model.fieldPrompt.hasPrefix("Event day: a day like 25"))

        // Not a day: left in the field to fix.
        type("tomorrow", into: model)
        _ = model.submit()
        #expect(model.pending?.index == 1)
        #expect(model.query == "tomorrow")

        // A day long gone asks before going any further.
        type("20200101", into: model)
        _ = model.submit()
        #expect(model.pastDayWarning == "Wednesday 1 January 2020")
        #expect(model.pending?.index == 1, "nothing is added until that is answered")
        model.reenterPastDay()
        #expect(model.pastDayWarning == nil)
        #expect(model.query == "20200101")
        model.cancelPending()
    }

    @Test func changingAnEventOffersWhatItHasNow() throws {
        let model = AppModel()
        let day = try #require(CalendarDay(year: 2031, month: 3, day: 9))
        let event = CalendarEvent(id: "e", startKey: "k", title: "Dentist", when: .allDay(day))
        model.startEditingEvent(event)
        #expect(model.query == "Dentist")
        #expect(model.fieldPrompt == "New title, now Dentist")
        // Return alone keeps it.
        _ = model.submit()
        #expect(model.pending?.answers == ["Dentist"])
        #expect(model.query == CalendarDates.digits(day, dayFirst: model.settings.dayFirst))
        model.cancelPending()
    }

    @Test func theCalendarListSaysWhereItHasGotTo() throws {
        let model = AppModel()
        model.calendar = .notSetUp
        #expect(model.calendarResults(search: "").map(\.label) == ["Set up Google Calendar"])
        model.calendar = .loading
        #expect(model.calendarResults(search: "").map(\.label) == ["Loading the calendar"])
        model.calendar = .loaded([])
        #expect(model.calendarResults(search: "").map(\.label) == ["Nothing on the calendar in the next 30 days"])
        model.calendar = .failed("Network error: offline.")
        #expect(model.calendarResults(search: "").map(\.label) == [
            "Could not read the calendar: Network error: offline. Activate this row to try again.",
            "Set up Google Calendar again",
        ])

        let today = CalendarDay(.now)
        model.calendar = .loaded([
            CalendarEvent(id: "a", startKey: "1", title: "Médico", when: .allDay(today)),
            CalendarEvent(id: "b", startKey: "2", title: "Holiday", when: .allDay(today.next)),
        ])
        #expect(model.calendarResults(search: "").map(\.label) == ["today, Médico", "tomorrow, Holiday"])
        // Accents are optional when searching.
        #expect(model.calendarResults(search: "medico").map(\.label) == ["today, Médico"])
    }

    @Test func somethingThatCannotBeCheckedStaysInTheField() {
        let model = AppModel()
        model.mode = .check
        type("not a link at all", into: model)
        #expect(model.submit() == nil)
        #expect(model.query == "not a link at all", "left there to be corrected")
        #expect(model.checks.isEmpty)
    }
}
