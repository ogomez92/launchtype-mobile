import Foundation

/// Google Calendar mode (`%`).
///
/// Entering the mode fetches the next month of events in the background; the
/// first time, it sets up the Apps Script the calendar is reached through —
/// unless a `settings.json` imported from the desktop app already names one,
/// in which case that one is used as it is. Adding an event (the Add button)
/// or changing one (Edit) asks two questions in the search field, the way a
/// command's `{{query}}` does: the title, then the day. Every new event
/// starts at 8:00, so the calendar's own reminder is what does the notifying.
extension AppModel {
    private var today: CalendarDay {
        CalendarDay(.now)
    }

    private var calendarClient: GoogleCalendarClient {
        GoogleCalendarClient(url: settings.googleCalendarURL, token: settings.googleCalendarToken)
    }

    /// Called right after `%` switches the mode: fetch the events, setting
    /// the script up first if there is none yet. Cancelling the setup leaves
    /// the mode's "Set up Google Calendar" row there to try again.
    func enterCalendarMode() {
        guard settings.googleCalendarConfigured else {
            calendar = .notSetUp
            presentCalendarSetup()
            return
        }
        refreshCalendar(announce: true)
    }

    /// Activate one of the mode's action rows.
    func run(_ action: CalendarAction) {
        switch action {
        case .setup: presentCalendarSetup()
        case .refresh: refreshCalendar(announce: true)
        case .loading: announcer.say("Still loading the calendar", high: true)
        }
    }

    /// Copy the script to the clipboard and ask for the URL Google gives it
    /// once deployed. The secret is kept across a second setup, so a script
    /// that is already deployed goes on working when only the URL is being
    /// corrected.
    func presentCalendarSetup() {
        let token = settings.googleCalendarToken.isEmpty
            ? CalendarScript.newToken()
            : settings.googleCalendarToken
        let script = CalendarScript.source(token: token)
        Pasteboard.copy(script)
        editor = .calendarSetup(script: script, token: token, currentURL: settings.googleCalendarURL)
    }

    func copyCalendarScript(_ script: String) {
        Pasteboard.copy(script)
        sounds.play(.copy)
        announcer.say("Script copied", high: true)
    }

    /// The setup sheet's Save: remember the script and fetch from it.
    func saveCalendarSetup(url: String, token: String) {
        settingsStore.setGoogleCalendar(url: url, token: token)
        refreshCalendar(announce: true)
    }

    /// Fetch the events again in the background. The list says it is loading
    /// meanwhile, and the result is announced when it lands (if `announce`) —
    /// unless the user has moved on to another mode, in which case it is only
    /// kept for next time.
    func refreshCalendar(announce: Bool) {
        calendarTask?.cancel()
        calendar = .loading
        let client = calendarClient
        calendarTask = Task {
            let outcome: CalendarState
            let announcement: String
            do {
                let events = try await client.upcoming()
                outcome = .loaded(events)
                announcement = events.count == 1
                    ? "1 event in the next \(CalendarDates.daysAhead) days"
                    : "\(events.count) events in the next \(CalendarDates.daysAhead) days"
            } catch {
                let message = (error as? CalendarError)?.message ?? error.localizedDescription
                outcome = .failed(message)
                announcement = message
            }
            guard !Task.isCancelled else {
                return
            }
            calendar = outcome
            // A title or date being typed owns the field; the list catches up
            // once it is answered.
            if announce, mode == .calendar, pending == nil {
                if case .failed = outcome {
                    sounds.play(.error)
                }
                announcer.say(announcement, high: true)
            }
        }
    }

    // MARK: - Adding and changing events

    /// Ask for the new event's title, then its day.
    func startAddingEvent() {
        guard settings.googleCalendarConfigured else {
            presentCalendarSetup()
            return
        }
        startPending(PendingQuery(target: .calendarAdd, asks: [.positional, .positional]))
    }

    /// Ask for `event`'s title and day again, each starting out as what it is
    /// now, so Return alone keeps it.
    func startEditingEvent(_ event: CalendarEvent) {
        startPending(PendingQuery(target: .calendarEdit(event), asks: [.positional, .positional]))
    }

    /// What the field asks for while an event is being added or changed.
    func calendarPrompt(for query: PendingQuery) -> String {
        let hint = CalendarDates.dateHint(today: today, dayFirst: settings.dayFirst)
        switch (query.target, query.index) {
        case (.calendarEdit(let event), 0):
            return "New title, now \(event.title)"
        case (.calendarEdit(let event), _):
            return "New day, now \(CalendarDates.dayLabel(event.day(), today: today)): \(hint)"
        case (_, 0):
            return "Event title"
        default:
            return "Event day: \(hint)"
        }
    }

    /// What the field starts out holding for the current question: an event
    /// being changed offers what it has now.
    func calendarPrefill(for query: PendingQuery) -> String? {
        guard case .calendarEdit(let event) = query.target else {
            return nil
        }
        return query.index == 0
            ? event.title
            : CalendarDates.digits(event.day(), dayFirst: settings.dayFirst)
    }

    /// Why `answer` will not do for question `index`, or nil if it will.
    func calendarRefusal(index: Int, answer: String) -> String? {
        if index == 0 {
            return answer.trimmingCharacters(in: .whitespaces).isEmpty ? "The event needs a title" : nil
        }
        guard CalendarDates.parseDate(answer, today: today, dayFirst: settings.dayFirst) == nil else {
            return nil
        }
        return "That is not a day. Type \(CalendarDates.dateHint(today: today, dayFirst: settings.dayFirst))"
    }

    /// The day `answer` names, said out loud, if it is a day that has already
    /// gone by — an event there would never sound its reminder.
    func pastDay(index: Int, answer: String) -> String? {
        guard index == 1,
              let day = CalendarDates.parseDate(answer, today: today, dayFirst: settings.dayFirst),
              day < today else {
            return nil
        }
        return CalendarDates.dayLabel(day, today: today)
    }

    /// "Continue" on the past-day warning: take the day as typed.
    func confirmPastDay() -> URL? {
        pastDayWarning = nil
        guard var query = pending else {
            return nil
        }
        query.answers.append(self.query)
        pending = query
        return advancePending()
    }

    /// "Re-enter date": the typed day stays in the field, and the question is
    /// asked again.
    func reenterPastDay() {
        pastDayWarning = nil
        if let query = pending {
            announcer.say(prompt(for: query), high: true)
        }
    }

    /// Both questions are answered: add the event, or change the one being
    /// edited, then fetch the list again so it shows.
    func finishEvent(editing event: CalendarEvent?, answers: [String]) {
        guard answers.count == 2,
              let day = CalendarDates.parseDate(answers[1], today: today, dayFirst: settings.dayFirst) else {
            return
        }
        let title = answers[0].trimmingCharacters(in: .whitespaces)
        let client = calendarClient
        let spokenDay = CalendarDates.dayLabel(day, today: today)
        sounds.play(.run)
        announcer.say(event == nil ? "Adding the event" : "Changing the event", high: true)
        Task {
            do {
                if let event {
                    try await client.update(event, title: title, on: day)
                } else {
                    try await client.add(title: title, on: day)
                }
                sounds.play(.match)
                announcer.say(
                    event == nil ? "\(title) added for \(spokenDay)" : "\(title) is now on \(spokenDay)",
                    high: true
                )
                // Quietly: the sentence above is the one worth hearing.
                if mode == .calendar {
                    refreshCalendar(announce: false)
                }
            } catch {
                report(error, title: event == nil ? "Event not added" : "Event not changed")
            }
        }
    }

    // MARK: - The list

    func calendarResults(search: String) -> [ResultItem] {
        func action(_ label: String, _ action: CalendarAction, id: String) -> ResultItem {
            ResultItem(id: "calendar-\(id)", label: label, kind: .calendarAction(action))
        }
        let events: [CalendarEvent]
        switch calendar {
        case .notSetUp:
            return [action("Set up Google Calendar", .setup, id: "setup")]
        case .loaded(let loaded):
            events = loaded
        case .loading, .failed:
            events = []
        }
        let day = today
        let items = events.enumerated().map { offset, event in
            ResultItem(
                // A repeating event's occurrences share an id; the start
                // tells them apart, and the offset settles anything left.
                id: "event-\(event.id)-\(event.startKey)-\(offset)",
                label: CalendarDates.eventLabel(event, today: day),
                kind: .calendarEvent(event)
            )
        }
        guard search.isEmpty else {
            return SearchScorer.fuzzySearch(TextFolding.fold(search), items) { TextFolding.fold($0.label) }
        }
        var rows: [ResultItem] = []
        switch calendar {
        case .loading:
            rows.append(action("Loading the calendar", .loading, id: "loading"))
        case .loaded(let loaded) where loaded.isEmpty:
            rows.append(action(
                "Nothing on the calendar in the next \(CalendarDates.daysAhead) days",
                .refresh,
                id: "empty"
            ))
        case .failed(let reason):
            rows.append(action(
                "Could not read the calendar: \(reason) Activate this row to try again.",
                .refresh,
                id: "retry"
            ))
            rows.append(action("Set up Google Calendar again", .setup, id: "setup"))
        default:
            break
        }
        return rows + items
    }
}
