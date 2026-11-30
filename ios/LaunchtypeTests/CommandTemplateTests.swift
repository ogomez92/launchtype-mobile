import Foundation
import Testing
@testable import Launchtype

/// Commands that are templates: `{{query}}` asked for on each run, and the
/// user's own variables filled in.
struct CommandTemplateTests {
    private func command(_ args: String, path: String = "{{browser}}") -> Command {
        Command(path: path, name: "test", args: args, shortcut: nil, id: "c", runAsAdmin: nil, runCount: nil)
    }

    @Test func aQueryCommandIsListedBeforeAnythingHasBeenAsked() {
        let google = command("https://www.google.com/search?q={{query}}")
        #expect(CommandURL.launchURL(for: google) != nil)
        // Not a link whatever the answer: it stays hidden, as before.
        #expect(CommandURL.launchURL(for: command("-i, {{query}}", path: #"C:\bin\rg.exe"#)) == nil)
    }

    @Test func theAnswerIsEncodedIntoTheLink() {
        let google = command("https://www.google.com/search?q={{query}}")
        let url = CommandURL.launchURL(for: google, answers: ["cats, dogs & ñ"])
        #expect(url?.absoluteString == "https://www.google.com/search?q=cats%2C%20dogs%20%26%20%C3%B1")

        let wikipedia = command("https://en.wikipedia.org/wiki/{{query}}")
        #expect(
            CommandURL.launchURL(for: wikipedia, answers: ["Ada Lovelace"])?.absoluteString
                == "https://en.wikipedia.org/wiki/Ada%20Lovelace"
        )
    }

    @Test func severalQuestionsAreFilledInOrder() {
        let two = command("https://example.com/{{query}}?q={{query}}")
        #expect(CommandQuery.questions(path: two.path, args: two.args ?? "").count == 2)
        #expect(
            CommandURL.launchURL(for: two, answers: ["a", "b"])?.absoluteString == "https://example.com/a?q=b"
        )
    }

    @Test func theUsersOwnVariablesAreFilledIn() {
        var placeholders = Placeholders()
        placeholders.set("tracker", text: "https://issues.example.com")
        let variables = Variables.standard(placeholders: placeholders, now: .now)
        let issue = command("{{tracker}}/browse/{{query}}")
        #expect(
            CommandURL.launchURL(for: issue, variables: variables, answers: ["LT-12"])?.absoluteString
                == "https://issues.example.com/browse/LT-12"
        )
    }

    @Test func plainCommandsOpenAsTheyAlwaysDid() {
        #expect(CommandURL.launchURL(for: command("https://example.com/a,b"))?.absoluteString == "https://example.com/a,b")
        #expect(CommandURL.launchURL(for: command("gmail.com"))?.absoluteString == "https://gmail.com")
    }
}
