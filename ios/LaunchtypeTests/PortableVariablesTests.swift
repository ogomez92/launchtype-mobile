import Foundation
import Testing
@testable import Launchtype

/// Ported from the placeholder-scanning and text-expansion tests of the
/// desktop `launchtype-core/src/portable.rs`.
struct PortableVariablesTests {
    private func variables(_ own: KeyValuePairs<String, String>) -> Variables {
        var placeholders = Placeholders()
        for (name, text) in own {
            placeholders.set(name, text: text)
        }
        return Variables.standard(placeholders: placeholders, now: Date(timeIntervalSince1970: 0))
    }

    /// The pairing rule, stated once: a `{{` only pairs with a `}}` when what
    /// lies between them could actually be a name.
    @Test func aPlaceholderNameMayNotSpanBracesOrLines() {
        #expect(PortableVariables.placeholderNames(in: "{{a}: text\n{{home}}") == ["home"])
        // A name never runs across a line, however the braces fall.
        #expect(PortableVariables.placeholderNames(in: "{{a\nb}}").isEmpty)
        #expect(PortableVariables.placeholderNames(in: "{{a\r\nb}}").isEmpty)
        // Nor across another placeholder's braces.
        #expect(PortableVariables.placeholderNames(in: "{{{{home}}") == ["home"])
        #expect(PortableVariables.placeholderNames(in: "{{}}").isEmpty)
        #expect(PortableVariables.placeholderNames(in: "{{   }}").isEmpty)
    }

    @Test func namesAreTrimmedAndFoldedButKeptAsWrittenOnRequest() {
        let template = "a {{ Año }} b {{QUERY}} c {{fecha de solicitud}}"
        #expect(PortableVariables.placeholderNames(in: template) == ["año", "query", "fecha de solicitud"])
        #expect(PortableVariables.writtenNames(in: template).map(String.init)
            == ["Año", "QUERY", "fecha de solicitud"])
        #expect(PortableVariables.placeholder("home") == "{{home}}")
    }

    @Test func theScannerReportsTheWholePlaceholderRange() throws {
        let template = "é {{ name }} tail"
        let match = try #require(PortableVariables.nextPlaceholder(in: Substring(template)))
        #expect(template[match.range] == "{{ name }}")
        #expect(match.name == "name")
        #expect(PortableVariables.nextPlaceholder(in: "no braces here") == nil)
        #expect(PortableVariables.nextPlaceholder(in: "{{open") == nil)
    }

    /// A name of the user's own expands as text, keeping its slashes.
    @Test func aUsersOwnPlaceholderExpandsAsText() {
        let own = variables(["SIGN": "mine, 25/08/2026"])
        #expect(PortableVariables.expand("-m, {{sign}}", variables: own) == "-m, mine, 25/08/2026")
        #expect(own.displayValue(for: "Sign") == "mine, 25/08/2026")
        #expect(own.displayValue(for: "home") == nil)
        #expect(own.displayValue(for: "nobody") == nil)
    }

    @Test func aPlaceholderMayBeWrittenOutOfOtherPlaceholders() {
        let own = variables([
            "header": "Madrid, {{today}} - {{who}}",
            "today": "25/08/2026",
            "who": "{{signature}}",
            "signature": "Oscar"
        ])
        #expect(PortableVariables.expand("{{header}}", variables: own) == "Madrid, 25/08/2026 - Oscar")
    }

    @Test func aPlaceholderThatReachesItselfStops() {
        let own = variables(["a": "a is {{b}}", "b": "b is {{a}}", "me": "me is {{me}}", "twice": "{{me}} {{me}}"])
        #expect(PortableVariables.expand("{{a}}", variables: own) == "a is b is {{a}}")
        #expect(PortableVariables.expand("{{me}}", variables: own) == "me is {{me}}")
        // The guard is per branch, not per expansion: one name used twice side
        // by side is not a cycle and must expand both times.
        #expect(PortableVariables.expand("{{twice}}", variables: own) == "me is {{me}} me is {{me}}")
    }

    /// iOS difference: reserved desktop names, `{{query}}` and unknown names
    /// are all left exactly as written, and the catalog outranks a user's own
    /// definition of the same name.
    @Test func reservedQueryAndUnknownNamesSurviveVerbatim() {
        let own = variables(["home": "nowhere", "site": "example.com"])
        #expect(
            PortableVariables.expand("{{ Home }}\\a {{browser}} https://{{site}}/?q={{query}} {{typo}}", variables: own)
                == "{{ Home }}\\a {{browser}} https://example.com/?q={{query}} {{typo}}"
        )
        #expect(own.value(for: "HOME") == .unavailable)
        #expect(own.value(for: "typo") == nil)
    }

    @Test func lookupsTakeTheFirstMatchAndFoldCase() {
        let base = Variables([(name: "One", value: .text("first"))])
        let extended = base.adding([(name: "ONE", value: .text("second")), (name: "Ñu", value: .text("gnu"))])
        #expect(extended.value(for: "one") == .text("first"))
        #expect(extended.value(for: "ñU") == .text("gnu"))
        #expect(base.value(for: "ñu") == nil)
    }
}
