import Foundation

/// `{{...}}` inside a snippet — the substitution that asks for its own text.
/// An exact port of the desktop `launchtype-core/src/snippet_vars.rs`.
///
/// One rule decides which is which: **a name Launchtype knows is filled in, a
/// name it does not know is asked for.** What it knows is everything in
/// ``Variables`` — the clock variables below, the names the user has defined
/// for themselves (``Placeholders``), and the desktop's reserved folder and
/// browser names (known, but left as written on iOS).
///
/// `{{query}}` is the exception, and stays positional so that it means in a
/// snippet exactly what it means in a command (see ``CommandQuery``): one
/// question each, however many there are. A name asks once however often it
/// appears — `{{informe}}` twice in a letter is one thing said twice, not two
/// things to type.
///
/// Questions are found through the user's own variables as well as in the
/// snippet itself, so a variable holding `{{informe}}` still asks for it.
///
/// Nothing here is encoded on the way out. A snippet is prose going to the
/// clipboard, and prose is passed through as it was typed.
enum SnippetVariables {
    /// The variables answered from the clock, in the order an insert-variable
    /// menu offers them.
    static let clockNames = ["date", "fecha", "time", "hora"]

    /// What a clock variable reads at `now` in `timeZone`, or nil for any
    /// other name.
    ///
    /// The name picks the convention rather than the device's locale — the
    /// Spanish name writes `25/08/2026`, the English one `08/25/2026` —
    /// because a snippet is written in the language it will be *read* in.
    /// Always the Gregorian calendar and ASCII digits. Matched
    /// case-insensitively, like every other placeholder.
    ///
    /// - `date`: `MM/DD/YYYY`
    /// - `fecha`: `DD/MM/YYYY`
    /// - `time`: 12-hour, `3:07 PM`
    /// - `hora`: 24-hour, `15:07`
    static func clockValue(for name: String, at now: Date, timeZone: TimeZone = .current) -> String? {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        let parts = calendar.dateComponents([.year, .month, .day, .hour, .minute], from: now)
        guard let year = parts.year, let month = parts.month, let day = parts.day,
              let hour = parts.hour, let minute = parts.minute else {
            return nil
        }
        switch PortableVariables.fold(name) {
        case "date":
            return "\(twoDigits(month))/\(twoDigits(day))/\(year)"
        case "fecha":
            return "\(twoDigits(day))/\(twoDigits(month))/\(year)"
        case "time":
            let hour12 = hour % 12 == 0 ? 12 : hour % 12
            return "\(hour12):\(twoDigits(minute)) \(hour >= 12 ? "PM" : "AM")"
        case "hora":
            return "\(twoDigits(hour)):\(twoDigits(minute))"
        default:
            return nil
        }
    }

    /// The clock variables as ``Variables`` entries, for the caller that knows
    /// what time it is.
    static func clockVariables(
        at now: Date,
        timeZone: TimeZone = .current
    ) -> [(name: String, value: VariableValue)] {
        clockNames.compactMap { name in
            clockValue(for: name, at: now, timeZone: timeZone).map { (name, .text($0)) }
        }
    }

    /// The one-line description shown next to a clock variable in an insert
    /// menu, or the name itself for anything else.
    static func description(for name: String) -> String {
        switch name {
        case "date": "Today's date, month/day/year"
        case "fecha": "Today's date, day/month/year"
        case "time": "The time now, 12-hour"
        case "hora": "The time now, 24-hour"
        default: name
        }
    }

    /// Every question `contents` asks, in the order they will be put —
    /// including the ones inside the variables it names. Empty for a snippet
    /// that can be copied without asking anything.
    static func questions(in contents: String, variables: Variables) -> [VariableAsk] {
        var asks: [VariableAsk] = []
        var openNames: [String] = []
        collect(contents, variables: variables, openNames: &openNames, asks: &asks)
        return asks
    }

    /// Fill `contents` in for the clipboard: known names from `variables`,
    /// questions from `answers`, which lines up entry for entry with
    /// ``questions(in:variables:)``.
    ///
    /// A question with no answer keeps its placeholder rather than vanishing:
    /// `{{informe}}` arriving in somebody's inbox says what went wrong, a hole
    /// in the sentence does not. Answers are inserted as typed and are not
    /// scanned again, so an answer containing `{{braces}}` stays text.
    static func fill(_ contents: String, answers: [String], variables: Variables) -> String {
        let asks = questions(in: contents, variables: variables)
        var filling = Filling(variables: variables, asks: asks, answers: answers)
        filling.substitute(Substring(contents))
        return filling.out
    }

    private static func collect(
        _ template: String,
        variables: Variables,
        openNames: inout [String],
        asks: inout [VariableAsk]
    ) {
        for written in PortableVariables.writtenNames(in: template) {
            let name = String(written)
            let folded = PortableVariables.fold(name)
            if folded == CommandQuery.name {
                asks.append(.positional)
                continue
            }
            switch variables.value(for: folded) {
            case .text(let text) where !openNames.contains(folded):
                // A variable of the user's own may hold questions of its own.
                openNames.append(folded)
                collect(text, variables: variables, openNames: &openNames, asks: &asks)
                openNames.removeLast()
            case .some:
                // A reserved name, or a name that has reached itself: answered
                // — or given up on — without asking anybody.
                break
            case nil:
                if namedIndex(in: asks, name: name) == nil {
                    asks.append(.named(name))
                }
            }
        }
    }

    /// One run of ``fill(_:answers:variables:)``: what it is filling from, and
    /// how far it has got.
    private struct Filling {
        let variables: Variables
        let asks: [VariableAsk]
        let answers: [String]
        /// The `{{query}}`s seen so far. Carried through the recursion rather
        /// than restarted: the second `{{query}}` is the second one in reading
        /// order whichever variable it turned up in, which is the order
        /// `collect` put the questions in.
        var positional = 0
        /// The variables being expanded further up, which is how a cycle is
        /// caught.
        var openNames: [String] = []
        var out = ""

        mutating func substitute(_ template: Substring) {
            var rest = template
            while let match = PortableVariables.nextPlaceholder(in: rest) {
                out += rest[..<match.range.lowerBound]
                // Braces and all, for the cases with nothing to put in their place.
                let verbatim = rest[match.range]
                let name = String(match.name)
                let folded = PortableVariables.fold(name)
                if folded == CommandQuery.name {
                    out += positionalAnswer(asks: asks, answers: answers, nth: positional) ?? String(verbatim)
                    positional += 1
                } else {
                    switch variables.value(for: folded) {
                    case .text(let text) where !openNames.contains(folded):
                        openNames.append(folded)
                        substitute(Substring(text))
                        openNames.removeLast()
                    case .some:
                        // A reserved name with no value on iOS, or a name that
                        // has reached itself. It stops here, on screen, which
                        // is the only ending the user can do anything about.
                        out += verbatim
                    case nil:
                        out += namedAnswer(asks: asks, answers: answers, name: name) ?? String(verbatim)
                    }
                }
                rest = rest[match.range.upperBound...]
            }
            out += rest
        }
    }

    /// The answer given to the `nth` `{{query}}`.
    private static func positionalAnswer(asks: [VariableAsk], answers: [String], nth: Int) -> String? {
        let indices = asks.indices.filter { asks[$0] == .positional }
        guard nth < indices.count, indices[nth] < answers.count else {
            return nil
        }
        return answers[indices[nth]]
    }

    /// The answer given for `name`, whatever case each occurrence was written in.
    private static func namedAnswer(asks: [VariableAsk], answers: [String], name: String) -> String? {
        guard let index = namedIndex(in: asks, name: name), index < answers.count else {
            return nil
        }
        return answers[index]
    }

    /// Where `name` sits in `asks`, comparing case folded.
    private static func namedIndex(in asks: [VariableAsk], name: String) -> Int? {
        let folded = PortableVariables.fold(name)
        return asks.firstIndex { ask in
            ask.name.map(PortableVariables.fold) == folded
        }
    }

    private static func twoDigits(_ value: Int) -> String {
        value < 10 && value >= 0 ? "0\(value)" : "\(value)"
    }
}
