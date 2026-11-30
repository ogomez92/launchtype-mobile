import Foundation

/// "Does it work?" (`"`): paste a link or an email address, press Return, and
/// the answer is announced when it arrives. Answers also go at the top of the
/// list until the app closes; activating one checks it again.
extension AppModel {
    /// Check `text`. Anything that cannot be checked at all stays in the
    /// field to be corrected.
    func runCheck(_ text: String) {
        let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else {
            sounds.play(.error)
            announcer.say("Paste a link or an email address first", high: true)
            return
        }
        let target: CheckTarget
        switch CheckClassifier.classify(text) {
        case .failure(let invalid):
            sounds.play(.error)
            announcer.say(invalid.message, high: true)
            return
        case .success(let classified):
            target = classified
        }
        sounds.play(.run)
        announcer.say("Checking", high: true)
        setQuery("")
        Task {
            let outcome = await Self.outcome(for: target)
            checks = CheckRecord.adding(CheckRecord(text: text, outcome: outcome), to: checks)
            sounds.play(outcome.works ? .match : .error)
            announcer.say(outcome.sentence, high: true)
        }
    }

    private nonisolated static func outcome(for target: CheckTarget) async -> CheckOutcome {
        // iOS refuses plain http connections outright, so the request would
        // fail for a reason that says nothing about the link itself.
        if case .link(let link) = target, link.lowercased().hasPrefix("http://") {
            return .failed("Could not confirm: only https links can be checked on this device.")
        }
        return await CheckRunner().run(target)
    }
}
