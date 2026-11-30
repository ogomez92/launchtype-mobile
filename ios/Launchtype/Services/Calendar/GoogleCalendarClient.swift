import Foundation

/// Google Calendar client for `%` mode. It talks to the Apps Script the user
/// deployed as a web app (see ``CalendarScript``), not to Google's Calendar
/// API: the script runs as the user, so there is no Cloud project, OAuth
/// client or token refresh to look after — only the web app's URL and the
/// secret written into the script.
///
/// Apps Script answers a POST with a redirect to the response body, which
/// `URLSession` follows as a GET, the way the script expects.
struct GoogleCalendarClient: Sendable {
    var url: String
    var token: String

    private static let timeout: TimeInterval = 20

    /// The events from the start of today to ``CalendarDates/daysAhead`` days
    /// later, soonest first.
    func upcoming(now: Date = .now, timeZone: TimeZone = .current) async throws -> [CalendarEvent] {
        let today = CalendarDay(now, in: timeZone)
        let from = today.date(hour: 0, in: timeZone)
        let to = today.adding(days: CalendarDates.daysAhead).date(hour: 0, in: timeZone)
        let body = try await call([
            "action": .string("list"),
            "from": .string(Self.instant(from)),
            "to": .string(Self.instant(to)),
        ])
        guard case .array(let rows)? = body["events"] else {
            return []
        }
        return CalendarDates.sorted(rows.compactMap(Self.parseEvent), timeZone: timeZone)
    }

    /// Put `title` on the calendar at ``CalendarDates/eventHour`` on `day`,
    /// local time.
    func add(title: String, on day: CalendarDay, timeZone: TimeZone = .current) async throws {
        let start = day.date(hour: CalendarDates.eventHour, in: timeZone)
        _ = try await call([
            "action": .string("add"),
            "title": .string(title),
            "start": .string(Self.instant(start)),
        ])
    }

    /// Rename `event` and move it to `day`. A timed event keeps its time of
    /// day and its length; an all-day one stays all-day.
    func update(
        _ event: CalendarEvent,
        title: String,
        on day: CalendarDay,
        timeZone: TimeZone = .current
    ) async throws {
        var request: [String: JSONValue] = [
            "action": .string("update"),
            "id": .string(event.id),
            "at": .string(event.startKey),
            "title": .string(title),
        ]
        switch event.when {
        case .allDay:
            request["date"] = .string(day.iso)
        case .at(let date):
            request["start"] = .string(Self.instant(Self.moved(date, to: day, timeZone: timeZone)))
        }
        _ = try await call(request)
    }

    /// `date`'s time of day, on `day`.
    static func moved(_ date: Date, to day: CalendarDay, timeZone: TimeZone) -> Date {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        let time = calendar.dateComponents([.hour, .minute], from: date)
        return day.date(hour: time.hour ?? 0, minute: time.minute ?? 0, in: timeZone)
    }

    /// One event out of the script's `list` answer, or nil for a row that is
    /// missing what an event needs.
    static func parseEvent(_ value: JSONValue) -> CalendarEvent? {
        guard case .object(let row) = value,
              case .string(let id)? = row["id"],
              case .string(let title)? = row["title"],
              case .string(let start)? = row["start"] else {
            return nil
        }
        let when: CalendarWhen
        if case .string(let date)? = row["date"] {
            guard let day = CalendarDay(iso: date) else {
                return nil
            }
            when = .allDay(day)
        } else {
            guard let instant = parseInstant(start) else {
                return nil
            }
            when = .at(instant)
        }
        return CalendarEvent(id: id, startKey: start, title: title, when: when)
    }

    /// An instant as the script's `new Date(...)` reads it: ISO 8601 in UTC.
    static func instant(_ date: Date) -> String {
        date.formatted(.iso8601)
    }

    /// An instant as the script's `toISOString()` writes it, which carries
    /// milliseconds; the form without them is accepted too.
    static func parseInstant(_ text: String) -> Date? {
        if let date = try? Date(text, strategy: Date.ISO8601FormatStyle(includingFractionalSeconds: true)) {
            return date
        }
        return try? Date(text, strategy: .iso8601)
    }

    /// Send one request to the script and hand back its JSON answer.
    private func call(_ fields: [String: JSONValue]) async throws -> [String: JSONValue] {
        guard let endpoint = URL(string: url.trimmingCharacters(in: .whitespacesAndNewlines)),
              endpoint.scheme?.lowercased() == "https" else {
            throw CalendarError(
                message: "The calendar script's web app URL is not a link. Set Google Calendar up again."
            )
        }
        var payload = fields
        payload["token"] = .string(token)
        var request = URLRequest(url: endpoint, timeoutInterval: Self.timeout)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "content-type")
        request.httpBody = try? JSONEncoder().encode(JSONValue.object(payload))

        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await URLSession.shared.data(for: request)
        } catch {
            throw CalendarError(message: "Network error: \(error.localizedDescription)")
        }
        if let http = response as? HTTPURLResponse, !(200..<300).contains(http.statusCode) {
            throw CalendarError(
                message: "The calendar script answered with status \(http.statusCode). Check its web app URL."
            )
        }
        return try Self.answer(from: data)
    }

    /// Read the script's answer, turning the errors it reports into ours.
    static func answer(from data: Data) throws -> [String: JSONValue] {
        // A deployment that is not open to "Anyone" answers with Google's
        // sign-in page rather than an error status, so anything that is not
        // JSON lands here.
        guard case .object(let body)? = try? JSONDecoder().decode(JSONValue.self, from: data) else {
            throw CalendarError(message: """
                The calendar script did not answer. Check it is deployed as a web app that \
                executes as you and that anyone can access.
                """)
        }
        guard case .string(let error)? = body["error"] else {
            return body
        }
        switch error {
        case "unauthorized":
            throw CalendarError(
                message: "The calendar script refused the secret. Set Google Calendar up again.",
                unauthorized: true
            )
        case "not found":
            throw CalendarError(
                message: "That event is no longer on the calendar. It may have been moved or deleted."
            )
        default:
            throw CalendarError(message: error)
        }
    }
}
