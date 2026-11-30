import Foundation
import Testing
@testable import Launchtype

/// Ported from the tests of the desktop `launchtype-core/src/placeholders.rs`.
struct PlaceholdersTests {
    private func hi() -> Placeholders {
        var placeholders = Placeholders()
        placeholders.set("hi", text: "Hola, ¿qué tal?")
        return placeholders
    }

    @Test func aNameStandsForItsTextWhateverCaseItIsAskedForIn() {
        let placeholders = hi()
        #expect(placeholders.text(for: "hi") == "Hola, ¿qué tal?")
        #expect(placeholders.text(for: "HI") == "Hola, ¿qué tal?")
        #expect(placeholders.text(for: " Hi ") == "Hola, ¿qué tal?")
        #expect(placeholders.text(for: "bye") == nil)
    }

    /// Setting an existing name is how one is edited, so it must replace
    /// rather than accumulate — including when the case has changed.
    @Test func settingAnExistingNameReplacesIt() {
        var placeholders = hi()
        placeholders.set("HI", text: "Buenas")
        #expect(placeholders.entries == [PlaceholderEntry(name: "HI", text: "Buenas")])
        let removed = placeholders.remove("hi")
        let removedAgain = placeholders.remove("hi")
        #expect(removed)
        #expect(!removedAgain)
        #expect(placeholders.isEmpty)
    }

    @Test func namesAreStoredTrimmed() {
        var placeholders = Placeholders()
        placeholders.set("  sig \n", text: " kept as typed ")
        #expect(placeholders.entries == [PlaceholderEntry(name: "sig", text: " kept as typed ")])
    }

    @Test func entriesAreSortedByNameSoTheMenuIsStable() {
        var placeholders = Placeholders()
        for name in ["zeta", "Álvaro", "hi", "Bye"] {
            placeholders.set(name, text: "x")
        }
        #expect(placeholders.entries.map(\.name) == ["Bye", "hi", "zeta", "Álvaro"])
        #expect(placeholders.entries.map(\.id) == ["bye", "hi", "zeta", "álvaro"])
    }

    /// Written to be read: the file is in the snippets folder precisely so
    /// that people open it.
    @Test func theFileIsAPlainSortedJSONObject() {
        var placeholders = hi()
        placeholders.set("sig", text: "Un saludo,\nOscar")
        let json = placeholders.toJSON()
        #expect(json == "{\n  \"hi\": \"Hola, ¿qué tal?\",\n  \"sig\": \"Un saludo,\\nOscar\"\n}")
        #expect(Placeholders(json: json) == placeholders, "round trip")
        #expect(Placeholders().toJSON() == "{}")
        #expect(Placeholders.fileName == "placeholders.json")
    }

    /// The escaping matches the desktop's serialiser: quotes, backslashes and
    /// control characters only — slashes and accents are written as they are.
    @Test func textIsEscapedTheWayTheDesktopEscapesIt() {
        var placeholders = Placeholders()
        placeholders.set("path", text: "C:\\dir \"q\" 25/08/2026\ttab\r\n\u{01}\u{1F}\u{08}\u{0C} ñ 😀")
        let json = placeholders.toJSON()
        #expect(
            json == "{\n  \"path\": \"C:\\\\dir \\\"q\\\" 25/08/2026\\ttab\\r\\n\\u0001\\u001f\\b\\f ñ 😀\"\n}"
        )
        #expect(Placeholders(json: json) == placeholders, "round trip")
    }

    /// The file is sorted by the names as written, byte for byte, which is not
    /// the case-folded order the menu uses.
    @Test func theFileSortsNamesByBytes() {
        var placeholders = Placeholders()
        placeholders.set("b", text: "1")
        placeholders.set("A", text: "2")
        placeholders.set("a2", text: "3")
        placeholders.set("Z", text: "4")
        #expect(placeholders.entries.map(\.name) == ["A", "a2", "b", "Z"])
        #expect(placeholders.toJSON() == "{\n  \"A\": \"2\",\n  \"Z\": \"4\",\n  \"a2\": \"3\",\n  \"b\": \"1\"\n}")
    }

    /// This file is hand-edited, so every way of getting it wrong has to end
    /// somewhere survivable.
    @Test func aBrokenFileCostsThePlaceholdersAndNothingElse() {
        #expect(Placeholders(json: "{,}").isEmpty)
        #expect(Placeholders(json: "").isEmpty)
        #expect(Placeholders(json: "[1, 2]").isEmpty)
        #expect(Placeholders(json: "\"text\"").isEmpty)
        // A half-finished entry is skipped; its neighbours still load.
        let mixed = Placeholders(json: "{\"hi\": \"hola\", \"oops\": null, \"n\": 3, \"  \": \"x\"}")
        #expect(mixed.entries == [PlaceholderEntry(name: "hi", text: "hola")])
    }

    @Test func placeholdersExpandAsText() {
        let variables = hi().variables()
        #expect(variables.map(\.name) == ["hi"])
        #expect(variables.map(\.value) == [.text("Hola, ¿qué tal?")])
    }

    @Test func aNameMayNotBeEmptyHoldBracesOrShadowABuiltin() {
        let reserved = ["home", "query"]
        #expect(Placeholders.nameError(for: "informe", reserved: reserved) == nil)
        #expect(Placeholders.nameError(for: "fecha de solicitud", reserved: reserved) == nil, "spaces are fine")
        #expect(Placeholders.nameError(for: "   ", reserved: reserved) == "Please give the variable a name.")
        #expect(Placeholders.nameError(for: "a{{b", reserved: reserved) == "A variable name cannot contain { or }.")
        #expect(Placeholders.nameError(for: "a}", reserved: reserved) == "A variable name cannot contain { or }.")
        // Case-insensitively reserved, or `{{HOME}}` would still be the catalog's.
        #expect(
            Placeholders.nameError(for: " Home ", reserved: reserved)
                == "Home is already a Launchtype variable. Please pick another name."
        )
        #expect(Placeholders.nameError(for: "query", reserved: reserved) != nil)
    }

    /// By default every name the app answers or reserves is refused: the
    /// query, the clock, and the desktop's folder and browser catalog.
    @Test func theDefaultReservedListCoversEveryBuiltin() {
        #expect(PortableVariables.reservedNames == [
            "query",
            "date", "fecha", "time", "hora",
            "home", "desktop", "documents", "downloads", "music", "pictures", "videos", "onedrive",
            "appdata", "localappdata", "programfiles", "programfiles86", "programdata", "temp",
            "launchtype", "username",
            "browser", "chrome", "firefox", "edge", "brave", "vivaldi", "opera", "safari"
        ])
        for name in PortableVariables.reservedNames {
            #expect(Placeholders.nameError(for: name.uppercased()) != nil)
            #expect(PortableVariables.isReserved(" \(name.uppercased()) "))
        }
        #expect(Placeholders.nameError(for: "informe") == nil)
        #expect(!PortableVariables.isReserved("informe"))
    }
}
