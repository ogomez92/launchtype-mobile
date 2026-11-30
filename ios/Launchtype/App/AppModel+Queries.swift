import Foundation

/// Questions asked in the search field: a command's `{{query}}`, a snippet's
/// `{{names}}`, and the title and day of a calendar event.
///
/// One mechanism for all three, as on the desktop: the field stops searching
/// and takes an answer, the question is its label and is spoken, Return
/// moves on to the next one, and the Cancel button backs out without running
/// anything.
extension AppModel {
    /// Run a command: straight away, or after asking for each `{{query}}` in
    /// it. Returns the URL to open when there was nothing to ask.
    func launch(_ command: Command) -> URL? {
        let asks = CommandQuery.questions(path: command.path, args: command.args ?? "")
        guard asks.isEmpty else {
            startPending(PendingQuery(target: .command(command), asks: asks))
            return nil
        }
        return open(command, answers: [])
    }

    /// Copy a snippet: as it stands, or after asking for each name in it that
    /// Launchtype does not know.
    func copy(_ snippet: Snippet) {
        let asks = SnippetVariables.questions(in: snippet.content, variables: variables)
        guard asks.isEmpty else {
            startPending(PendingQuery(target: .snippet(snippet), asks: asks))
            return
        }
        finishCopy(snippet, answers: [])
    }

    /// Begin asking. The field is emptied — or, for an event being changed,
    /// filled with what it has now, so Return alone keeps it.
    func startPending(_ query: PendingQuery) {
        pending = query
        sounds.play(.askQuery)
        askCurrentQuestion()
    }

    /// What the field asks for at this point of `query`.
    func prompt(for query: PendingQuery) -> String {
        if query.isCalendar {
            return calendarPrompt(for: query)
        }
        guard query.asks.indices.contains(query.index) else {
            return mode.fieldPrompt
        }
        return query.asks[query.index].prompt(number: query.index + 1)
    }

    /// Return was pressed on an answer. Returns a URL to open when that was
    /// the last answer a command was waiting for.
    func answerPending(_ answer: String) -> URL? {
        guard var query = pending else {
            return nil
        }
        if query.isCalendar {
            if let refusal = calendarRefusal(index: query.index, answer: answer) {
                // Left in the field to fix.
                sounds.play(.error)
                announcer.say(refusal, high: true)
                return nil
            }
            if let day = pastDay(index: query.index, answer: answer) {
                pastDayWarning = day
                return nil
            }
        }
        query.answers.append(answer)
        pending = query
        return advancePending()
    }

    /// Carry on after an answer has been taken: the next question, or the
    /// thing all of them were for.
    func advancePending() -> URL? {
        guard let query = pending else {
            return nil
        }
        guard query.isComplete else {
            askCurrentQuestion()
            return nil
        }
        pending = nil
        setQuery("")
        switch query.target {
        case .command(let command):
            return open(command, answers: query.answers)
        case .snippet(let snippet):
            finishCopy(snippet, answers: query.answers)
        case .calendarAdd:
            finishEvent(editing: nil, answers: query.answers)
        case .calendarEdit(let event):
            finishEvent(editing: event, answers: query.answers)
        }
        return nil
    }

    /// The Cancel button: back out without running anything.
    func cancelPending() {
        guard let query = pending else {
            return
        }
        pending = nil
        setQuery("")
        sounds.play(.hide)
        switch query.target {
        case .command: announcer.say("Cancelled", high: true)
        case .snippet: announcer.say("Substitution cancelled", high: true)
        case .calendarAdd: announcer.say("Event not added", high: true)
        case .calendarEdit: announcer.say("Event not changed", high: true)
        }
    }

    private func askCurrentQuestion() {
        guard let query = pending else {
            return
        }
        let prefill = calendarPrefill(for: query) ?? ""
        setQuery(prefill)
        if !prefill.isEmpty {
            // Selected, so that typing replaces it and Return alone keeps it.
            selectAllRequests += 1
        }
        announcer.say(prompt(for: query), high: true)
    }

    private func open(_ command: Command, answers: [String]) -> URL? {
        guard let url = CommandURL.launchURL(for: command, variables: variables, answers: answers) else {
            sounds.play(.error)
            announcer.say("\(command.name) does not make a link that can be opened", high: true)
            return nil
        }
        sounds.play(.run)
        commandsStore.recordRun(id: command.id)
        return url
    }

    private func finishCopy(_ snippet: Snippet, answers: [String]) {
        // Nothing is encoded or rewritten on the way to the clipboard: a
        // snippet is prose, and it arrives as it was typed.
        Pasteboard.copy(SnippetVariables.fill(snippet.content, answers: answers, variables: variables))
        sounds.play(.copy)
        announcer.say("\(snippet.shortcut) copied", high: true)
    }
}
