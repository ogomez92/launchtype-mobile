import Foundation
import Testing
@testable import Launchtype

/// Ported from the tests of the desktop `launchtype-core/src/snippet_vars.rs`.
struct SnippetVariablesTests {
    private let zone: TimeZone
    /// 2026-08-25, 15:07 — a day and an hour that both read differently on
    /// the two sides of the Atlantic, so a swapped format cannot pass.
    private let threePM: Date

    init() throws {
        zone = try #require(TimeZone(identifier: "Europe/Madrid"))
        threePM = try Self.date(hour: 15, minute: 7, in: zone)
    }

    private static func date(hour: Int, minute: Int, in zone: TimeZone) throws -> Date {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        let parts = DateComponents(year: 2026, month: 8, day: 25, hour: hour, minute: minute)
        return try #require(calendar.date(from: parts))
    }

    /// What a snippet is filled against: the reserved names, the clock, and
    /// whatever the test defines.
    private func variables(_ own: KeyValuePairs<String, String> = [:]) -> Variables {
        var placeholders = Placeholders()
        for (name, text) in own {
            placeholders.set(name, text: text)
        }
        return Variables.standard(placeholders: placeholders, now: threePM, timeZone: zone)
    }

    private func named(_ names: String...) -> [VariableAsk] {
        names.map { .named($0) }
    }

    /// The flagship case: one stored mail, the words that change asked for on
    /// the way to the clipboard.
    @Test func aMailTemplateAsksForTheWordsThatChange() {
        let snippet = "Hola, te envío el informe de {{informe}}, solicitado el {{fecha}}."
        #expect(SnippetVariables.questions(in: snippet, variables: variables()) == named("informe"))
        #expect(
            SnippetVariables.fill(snippet, answers: ["ventas de agosto"], variables: variables())
                == "Hola, te envío el informe de ventas de agosto, solicitado el 25/08/2026."
        )
    }

    @Test func aNameIsAskedOnceAndFilledEverywhere() {
        let snippet = "Dear {{name}},\n\nThanks, {{name}}!"
        #expect(SnippetVariables.questions(in: snippet, variables: variables()) == named("name"))
        #expect(
            SnippetVariables.fill(snippet, answers: ["Agustín"], variables: variables())
                == "Dear Agustín,\n\nThanks, Agustín!"
        )
    }

    /// The *first* spelling is the one the question is put in.
    @Test func oneNameWrittenTwoWaysIsStillOneQuestion() {
        let snippet = "{{Informe}} / {{ informe }} / {{INFORME}}"
        #expect(SnippetVariables.questions(in: snippet, variables: variables()) == named("Informe"))
        #expect(SnippetVariables.fill(snippet, answers: ["x"], variables: variables()) == "x / x / x")
    }

    @Test func foldingIsNotASCIIOnly() {
        #expect(SnippetVariables.questions(in: "{{Año}} {{año}}", variables: variables()) == named("Año"))
        #expect(SnippetVariables.fill("{{Año}} {{año}}", answers: ["2026"], variables: variables()) == "2026 2026")
    }

    @Test func queryStaysPositionalTheWayCommandsUseIt() {
        let snippet = "from {{query}} to {{query}}"
        #expect(SnippetVariables.questions(in: snippet, variables: variables()) == [.positional, .positional])
        #expect(
            SnippetVariables.fill(snippet, answers: ["Madrid", "Bilbao"], variables: variables())
                == "from Madrid to Bilbao"
        )
    }

    @Test func positionalAndNamedShareOneAnswerList() {
        let snippet = "{{query}} {{who}} {{query}} {{who}}"
        #expect(
            SnippetVariables.questions(in: snippet, variables: variables())
                == [.positional, .named("who"), .positional]
        )
        #expect(SnippetVariables.fill(snippet, answers: ["a", "b", "c"], variables: variables()) == "a b c b")
    }

    /// The name picks the convention, not the language the app is running in.
    @Test func dateAndTimeAreWrittenTheWayTheirNameIs() {
        #expect(SnippetVariables.clockValue(for: "date", at: threePM, timeZone: zone) == "08/25/2026")
        #expect(SnippetVariables.clockValue(for: "fecha", at: threePM, timeZone: zone) == "25/08/2026")
        #expect(SnippetVariables.clockValue(for: "time", at: threePM, timeZone: zone) == "3:07 PM")
        #expect(SnippetVariables.clockValue(for: "hora", at: threePM, timeZone: zone) == "15:07")
        // Case folded like every other placeholder, and a name off the clock
        // has no reading at all.
        #expect(SnippetVariables.clockValue(for: "FECHA", at: threePM, timeZone: zone) == "25/08/2026")
        #expect(SnippetVariables.clockValue(for: "informe", at: threePM, timeZone: zone) == nil)
    }

    /// Midnight and noon are where a 12-hour clock goes wrong.
    @Test func twelveHourTimeNamesMidnightAndNoon() throws {
        let midnight = try Self.date(hour: 0, minute: 0, in: zone)
        let noon = try Self.date(hour: 12, minute: 0, in: zone)
        let morning = try Self.date(hour: 9, minute: 5, in: zone)
        #expect(SnippetVariables.clockValue(for: "time", at: midnight, timeZone: zone) == "12:00 AM")
        #expect(SnippetVariables.clockValue(for: "time", at: noon, timeZone: zone) == "12:00 PM")
        #expect(SnippetVariables.clockValue(for: "hora", at: midnight, timeZone: zone) == "00:00")
        #expect(SnippetVariables.clockValue(for: "time", at: morning, timeZone: zone) == "9:05 AM")
        #expect(SnippetVariables.clockValue(for: "hora", at: morning, timeZone: zone) == "09:05")
    }

    /// The clock is read in the time zone it is given, not the device's.
    @Test func theClockIsReadInTheGivenTimeZone() throws {
        let tokyo = try #require(TimeZone(identifier: "Asia/Tokyo"))
        let lateEvening = try Self.date(hour: 23, minute: 30, in: zone)
        #expect(SnippetVariables.clockValue(for: "fecha", at: lateEvening, timeZone: zone) == "25/08/2026")
        #expect(SnippetVariables.clockValue(for: "fecha", at: lateEvening, timeZone: tokyo) == "26/08/2026")
        #expect(SnippetVariables.clockValue(for: "hora", at: lateEvening, timeZone: tokyo) == "06:30")
    }

    @Test func clockVariablesComeInMenuOrderWithDescriptions() {
        let clock = SnippetVariables.clockVariables(at: threePM, timeZone: zone)
        #expect(clock.map(\.name) == ["date", "fecha", "time", "hora"])
        #expect(clock.map(\.value) == [.text("08/25/2026"), .text("25/08/2026"), .text("3:07 PM"), .text("15:07")])
        #expect(SnippetVariables.description(for: "date") == "Today's date, month/day/year")
        #expect(SnippetVariables.description(for: "fecha") == "Today's date, day/month/year")
        #expect(SnippetVariables.description(for: "time") == "The time now, 12-hour")
        #expect(SnippetVariables.description(for: "hora") == "The time now, 24-hour")
        #expect(SnippetVariables.description(for: "informe") == "informe")
    }

    @Test func plainSnippetsAreUntouchedAndNeverAsk() {
        #expect(SnippetVariables.questions(in: "my_email@example.com", variables: variables()).isEmpty)
        #expect(SnippetVariables.fill("my_email@example.com", answers: [], variables: variables())
            == "my_email@example.com")

        #expect(SnippetVariables.questions(in: "Madrid, {{fecha}}", variables: variables()).isEmpty)
        #expect(SnippetVariables.fill("Madrid, {{fecha}}", answers: [], variables: variables())
            == "Madrid, 25/08/2026")
    }

    /// iOS difference: the desktop's folder and browser names are reserved —
    /// never asked — but have no value here, so they stay as written.
    @Test func theDesktopCatalogIsReservedButLeftAsWritten() {
        let snippet = "in {{documents}} with {{ Chrome }} and {{who}}"
        #expect(SnippetVariables.questions(in: snippet, variables: variables()) == named("who"))
        #expect(
            SnippetVariables.fill(snippet, answers: ["Ana"], variables: variables())
                == "in {{documents}} with {{ Chrome }} and Ana"
        )
        for name in PortableVariables.folderNames + PortableVariables.browserNames {
            #expect(SnippetVariables.questions(in: "{{\(name)}}", variables: variables()).isEmpty)
            #expect(SnippetVariables.fill("{{\(name)}}", answers: ["x"], variables: variables()) == "{{\(name)}}")
        }
    }

    @Test func aUsersOwnPlaceholderAnswersItself() {
        let own = variables(["hi": "Hola, ¿qué tal?"])
        let snippet = "{{HI}} {{informe}} {{hi}}"
        #expect(SnippetVariables.questions(in: snippet, variables: own) == named("informe"))
        #expect(
            SnippetVariables.fill(snippet, answers: ["ventas"], variables: own)
                == "Hola, ¿qué tal? ventas Hola, ¿qué tal?"
        )
        // Without the definition the same name is simply a question.
        #expect(SnippetVariables.questions(in: snippet, variables: variables()) == named("HI", "informe"))
    }

    @Test func aPlaceholderMayBeWrittenOutOfOtherPlaceholders() {
        let own = variables(["saludo": "Hola. Madrid, {{fecha}}. {{firma}}", "firma": "Un saludo"])
        #expect(SnippetVariables.questions(in: "{{saludo}}", variables: own).isEmpty)
        #expect(SnippetVariables.fill("{{saludo}}", answers: [], variables: own)
            == "Hola. Madrid, 25/08/2026. Un saludo")
    }

    /// A variable may hold a question, which the snippet using it then asks —
    /// including a `{{query}}`, counted in reading order across the lot.
    @Test func aQuestionInsideAVariableIsStillAsked() {
        let own = variables(["saludo": "Hola {{nombre}}, {{query}}"])
        let snippet = "{{query}} {{saludo}} {{nombre}}"
        #expect(
            SnippetVariables.questions(in: snippet, variables: own)
                == [.positional, .named("nombre"), .positional]
        )
        #expect(
            SnippetVariables.fill(snippet, answers: ["Buenas.", "Ana", "¿qué tal?"], variables: own)
                == "Buenas. Hola Ana, ¿qué tal? Ana"
        )
    }

    @Test func aPlaceholderThatReachesItselfStops() {
        let own = variables(["a": "a then {{b}}", "b": "b then {{a}}", "me": "me then {{me}}"])
        #expect(SnippetVariables.questions(in: "{{a}}", variables: own).isEmpty)
        #expect(SnippetVariables.fill("{{a}}", answers: [], variables: own) == "a then b then {{a}}")
        #expect(SnippetVariables.fill("{{me}} {{me}}", answers: [], variables: own)
            == "me then {{me}} me then {{me}}")
    }

    /// The built-ins win. A hand-edited file could define `{{fecha}}`, and the
    /// date it stood for would be wrong from the next day onwards.
    @Test func aUsersPlaceholderCannotShadowABuiltin() {
        let own = variables(["fecha": "whenever", "query": "whatever", "home": "nowhere"])
        #expect(SnippetVariables.fill("{{fecha}}", answers: [], variables: own) == "25/08/2026")
        #expect(SnippetVariables.questions(in: "{{query}}", variables: own) == [.positional])
        #expect(SnippetVariables.fill("{{home}}", answers: [], variables: own) == "{{home}}")
    }

    @Test func aMissingAnswerLeavesItsPlaceholderInPlace() {
        #expect(SnippetVariables.fill("{{a}} {{b}}", answers: ["one"], variables: variables()) == "one {{b}}")
        #expect(SnippetVariables.fill("{{query}} {{query}}", answers: ["one"], variables: variables())
            == "one {{query}}")
    }

    /// A missing brace must stay where it was typed, not pair with a `}}` two
    /// lines down and swallow the paragraph into one question.
    @Test func aMissingBraceDoesNotSwallowTheParagraph() {
        let own = variables(["w111": "1.1.1 non text content"])
        let snippet = "- {{w111}: Logo sin alt text\n\n{{firma}}"
        #expect(SnippetVariables.questions(in: snippet, variables: own) == named("firma"))
        #expect(
            SnippetVariables.fill(snippet, answers: ["Un saludo"], variables: own)
                == "- {{w111}: Logo sin alt text\n\nUn saludo"
        )
        // Typed properly, it is the variable it was meant to be.
        #expect(
            SnippetVariables.fill("- {{w111}}: Logo sin alt text", answers: [], variables: own)
                == "- 1.1.1 non text content: Logo sin alt text"
        )
    }

    @Test func bracesThatAreNotPlaceholdersAreLeftAlone() {
        #expect(SnippetVariables.questions(in: "{{}} and {{", variables: variables()).isEmpty)
        #expect(SnippetVariables.fill("{{}} and {{", answers: [], variables: variables()) == "{{}} and {{")
        // JSON in a snippet keeps its single braces.
        #expect(SnippetVariables.fill("{\"a\": 1}", answers: [], variables: variables()) == "{\"a\": 1}")
    }

    /// An answer is pasted as typed, and is not scanned for placeholders again.
    @Test func answersAreNeverEncodedOrExpanded() {
        #expect(
            SnippetVariables.fill("q: {{query}}", answers: ["cats & dogs, 50%"], variables: variables())
                == "q: cats & dogs, 50%"
        )
        #expect(
            SnippetVariables.fill("{{who}}", answers: ["{{fecha}}"], variables: variables()) == "{{fecha}}"
        )
    }

    /// The prompts the desktop app speaks, numbered from one.
    @Test func promptsAreWordedTheWayTheDesktopWordsThem() {
        #expect(VariableAsk.positional.prompt(number: 1) == "Query parameter 1")
        #expect(VariableAsk.named("informe").prompt(number: 2) == "informe, query parameter 2")
        #expect(VariableAsk.positional.name == nil)
        #expect(VariableAsk.named("informe").name == "informe")
    }
}
