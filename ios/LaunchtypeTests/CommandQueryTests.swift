import Foundation
import Testing
@testable import Launchtype

/// Ported from the tests of the desktop `launchtype-core/src/query.rs`.
struct CommandQueryTests {
    @Test func countsEveryOccurrenceAcrossBothFields() {
        #expect(CommandQuery.count(path: "{{browser}}", args: "https://example.com/?q={{query}}") == 1)
        #expect(CommandQuery.count(path: "{{query}}", args: "{{query}} {{query}}") == 3)
        // Spelling and spacing are as forgiving as for any other placeholder.
        #expect(CommandQuery.count(path: "", args: "{{ QUERY }}") == 1)
        // Nothing to ask for: an ordinary command must not enter the prompt.
        #expect(CommandQuery.count(path: "C:\\tools\\a.exe", args: "--flag, {{home}}\\notes.txt") == 0)
    }

    @Test func questionsAreOnePositionalAskPerQuery() {
        #expect(CommandQuery.questions(path: "{{query}}", args: "{{query}}") == [.positional, .positional])
        #expect(CommandQuery.questions(path: "{{browser}}", args: "gmail.com").isEmpty)
        #expect(CommandQuery.placeholder == "{{query}}")
    }

    /// The flagship case: one stored command, a different search every time.
    @Test func aGoogleSearchCommandTakesItsWordsAtLaunch() {
        let filled = CommandQuery.fill(
            path: "{{browser}}",
            args: "https://www.google.com/search?q={{query}}",
            answers: ["screen reader reviews"]
        )
        #expect(filled.path == "{{browser}}", "other placeholders are left alone")
        #expect(filled.args == "https://www.google.com/search?q=screen%20reader%20reviews")
    }

    /// Wikipedia puts the answer in the path rather than in a query string,
    /// which is why the encoding cannot use `+` for a space.
    @Test func aWikipediaArticleLandsInTheURLPath() {
        var filled = CommandQuery.fill(
            path: "{{firefox}}",
            args: "https://en.wikipedia.org/wiki/{{query}}",
            answers: ["Screen reader"]
        )
        #expect(filled.args == "https://en.wikipedia.org/wiki/Screen%20reader")

        // Accents and punctuation survive the round trip as UTF-8 bytes.
        filled = CommandQuery.fill(path: "", args: "https://es.wikipedia.org/wiki/{{query}}", answers: ["Añejo"])
        #expect(filled.args == "https://es.wikipedia.org/wiki/A%C3%B1ejo")
    }

    @Test func severalParametersAreFilledInReadingOrder() {
        let filled = CommandQuery.fill(
            path: "C:\\tools\\{{query}}.exe",
            args: "--from, {{query}}, --to, {{query}}",
            answers: ["convert", "png", "jpg"]
        )
        #expect(filled.path == "C:\\tools\\convert.exe", "the path is asked for first")
        #expect(filled.args == "--from, png, --to, jpg")
    }

    /// A `{{query}}` that is not part of a URL is a file name, a search term,
    /// a note — encoding it would corrupt it.
    @Test func onlyURLsArePercentEncoded() {
        var filled = CommandQuery.fill(path: "", args: "-o, {{query}}", answers: ["My Report.pdf"])
        #expect(filled.args == "-o, My Report.pdf")

        // The decision is per segment, so one argument list can hold both.
        filled = CommandQuery.fill(
            path: "",
            args: "-o, {{query}}, https://example.com/s?q={{query}}",
            answers: ["a b", "a b"]
        )
        #expect(filled.args == "-o, a b, https://example.com/s?q=a%20b")

        // A quoted URL argument is still a URL.
        filled = CommandQuery.fill(path: "", args: "\"https://example.com/s?q={{query}}\"", answers: ["a b"])
        #expect(filled.args == "\"https://example.com/s?q=a%20b\"")
    }

    /// A URL does not have to start its argument.
    @Test func aURLIsRecognisedWhereverItStarts() {
        var filled = CommandQuery.fill(path: "", args: "--app=https://example.com/s?q={{query}}", answers: ["a b"])
        #expect(filled.args == "--app=https://example.com/s?q=a%20b")

        filled = CommandQuery.fill(
            path: "",
            args: "/c, echo https://example.com/s?q={{query}}> out.txt",
            answers: ["a b"]
        )
        #expect(filled.args == "/c, echo https://example.com/s?q=a%20b> out.txt")

        // A path that merely sits next to a word is still not a URL.
        filled = CommandQuery.fill(path: "", args: "/c, echo {{query}}> out.txt", answers: ["a b"])
        #expect(filled.args == "/c, echo a b> out.txt")

        // A scheme without slashes counts too.
        filled = CommandQuery.fill(path: "", args: "mailto:{{query}}", answers: ["a b@example.com"])
        #expect(filled.args == "mailto:a%20b%40example.com")
    }

    /// A Windows path is not a URL, however much `C:` looks like a scheme.
    @Test func aDriveLetterIsNotAScheme() {
        let filled = CommandQuery.fill(path: "C:\\tools\\{{query}}", args: "", answers: ["my file.txt"])
        #expect(filled.path == "C:\\tools\\my file.txt")
    }

    /// Fewer answers than placeholders can only happen if a caller miscounts;
    /// leaving the placeholder visible makes that obvious.
    @Test func aMissingAnswerLeavesItsPlaceholderInPlace() {
        let filled = CommandQuery.fill(path: "", args: "{{query}} and {{ Query }}", answers: ["first"])
        #expect(filled.args == "first and {{query}}")
    }

    @Test func anUnterminatedPlaceholderIsLeftAlone() {
        let filled = CommandQuery.fill(path: "", args: "{{query", answers: ["x"])
        #expect(filled.args == "{{query")
    }

    @Test func encodingCoversTheCharactersAURLWouldReinterpret() {
        #expect(CommandQuery.encode("a b") == "a%20b")
        #expect(CommandQuery.encode("rust&c++") == "rust%26c%2B%2B")
        #expect(CommandQuery.encode("50%") == "50%25")
        #expect(CommandQuery.encode("a/b?c#d") == "a%2Fb%3Fc%23d")
        #expect(CommandQuery.encode("line\nbreak") == "line%0Abreak")
        // Unreserved characters are never touched.
        #expect(CommandQuery.encode("A-Za-z0-9_.~") == "A-Za-z0-9_.~")
    }
}
