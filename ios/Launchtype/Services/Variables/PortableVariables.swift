import Foundation

/// The `{{name}}` syntax shared by commands and snippets — a port of the
/// parts of the desktop `launchtype-core/src/portable.rs` that the query,
/// snippet and user-variable code depend on.
///
/// This is the one place `{{` and `}}` are paired up, so every part of the
/// app agrees on what a placeholder is. Scanning works on UTF-8 bytes and
/// Unicode scalars rather than on `Character`s so that it matches the Rust
/// byte for byte (a `\r\n` pair is a single `Character` in Swift, and would
/// otherwise slip past the line-break check).
///
/// **iOS difference.** The desktop resolves the folder and browser variables
/// from the machine it runs on. A phone has neither, so here those names are
/// only *reserved*: they are never asked as questions and cannot be taken by
/// a variable of the user's own, but they have no value and are left in the
/// text exactly as written (see ``VariableValue/unavailable``).
enum PortableVariables {
    /// What opens a placeholder.
    static let open = "{{"

    /// What closes a placeholder.
    static let close = "}}"

    /// The desktop's folder variables, in its menu order. Reserved on iOS,
    /// never expanded.
    static let folderNames = [
        "home", "desktop", "documents", "downloads", "music", "pictures", "videos", "onedrive",
        "appdata", "localappdata", "programfiles", "programfiles86", "programdata", "temp",
        "launchtype", "username"
    ]

    /// The desktop's browser variables, in its menu order. Reserved on iOS,
    /// never expanded.
    static let browserNames = [
        "browser", "chrome", "firefox", "edge", "brave", "vivaldi", "opera", "safari"
    ]

    /// Every name the app answers (or reserves) itself, and so cannot be taken
    /// by a variable of the user's own: `{{query}}`, the clock, then the
    /// desktop's folder and browser catalog. All lowercase.
    static let reservedNames: [String] =
        [CommandQuery.name] + SnippetVariables.clockNames + folderNames + browserNames

    /// Whether `name` is one of ``reservedNames``, whatever case or
    /// surrounding whitespace it is written with.
    static func isReserved(_ name: String) -> Bool {
        reservedNames.contains(fold(String(trimmed(Substring(name)))))
    }

    /// The placeholder text for `name`, e.g. `"{{home}}"`.
    static func placeholder(_ name: String) -> String {
        "\(open)\(name)\(close)"
    }

    /// The next `{{name}}` in `template`: the range of the whole thing, braces
    /// included, and the trimmed name inside it as it was written.
    ///
    /// A `{{` only pairs with the next `}}` when what lies between them could
    /// be a name. Otherwise that `{{` is just text and the search carries on
    /// from right after it, so a real placeholder further along is still found.
    static func nextPlaceholder(in template: Substring) -> (range: Range<String.Index>, name: Substring)? {
        var from = template.startIndex
        while true {
            guard let start = firstIndex(of: open, in: template, from: from) else {
                return nil
            }
            let afterOpen = template.utf8.index(start, offsetBy: open.utf8.count)
            guard let end = firstIndex(of: close, in: template, from: afterOpen) else {
                return nil
            }
            let candidate = template[afterOpen..<end]
            if isName(candidate) {
                let afterClose = template.utf8.index(end, offsetBy: close.utf8.count)
                return (start..<afterClose, trimmed(candidate))
            }
            from = afterOpen
        }
    }

    /// Every placeholder in `template`, as written (trimmed), in order.
    static func writtenNames(in template: String) -> [Substring] {
        var names: [Substring] = []
        var rest = Substring(template)
        while let match = nextPlaceholder(in: rest) {
            names.append(match.name)
            rest = rest[match.range.upperBound...]
        }
        return names
    }

    /// Every placeholder name in `template`, case folded, in order.
    static func placeholderNames(in template: String) -> [String] {
        writtenNames(in: template).map { fold(String($0)) }
    }

    /// Expand every variable in `template` that has text to give.
    ///
    /// A ``VariableValue/text(_:)`` is itself expanded, so a variable of the
    /// user's own can be written in terms of the others: `{{header}}` standing
    /// for `Madrid, {{fecha}}` gives today's date, not the word. A name that
    /// reaches itself, however long the way round, stops there and is left
    /// visible. Unknown names, `{{query}}` and the reserved desktop names
    /// (``VariableValue/unavailable``) all survive verbatim, so a typo is
    /// visible instead of silently opening the wrong thing.
    ///
    /// The desktop also normalises path separators after substituting a
    /// folder; with no folders on iOS there is nothing to normalise.
    static func expand(_ template: String, variables: Variables) -> String {
        var out = ""
        var openNames: [String] = []
        expand(Substring(template), variables: variables, openNames: &openNames, into: &out)
        return out
    }

    /// How two spellings of one placeholder are compared: fully case folded,
    /// not ASCII-only — these names are written in Spanish as often as in
    /// English, and `Ñ` has to fold to `ñ`.
    static func fold(_ name: String) -> String {
        name.lowercased()
    }

    /// `text` without leading and trailing Unicode whitespace.
    static func trimmed(_ text: Substring) -> Substring {
        let scalars = text.unicodeScalars
        guard let first = scalars.firstIndex(where: { !$0.properties.isWhitespace }),
              let last = scalars.lastIndex(where: { !$0.properties.isWhitespace }) else {
            return text[text.endIndex...]
        }
        return text[first...last]
    }

    /// Where the UTF-8 bytes of `pattern` first occur in `text` at or after
    /// `start`.
    static func firstIndex(of pattern: String, in text: Substring, from start: String.Index) -> String.Index? {
        let haystack = text.utf8
        var index = start
        while index < haystack.endIndex {
            if haystack[index...].starts(with: pattern.utf8) {
                return index
            }
            haystack.formIndex(after: &index)
        }
        return nil
    }

    private static func expand(
        _ template: Substring,
        variables: Variables,
        openNames: inout [String],
        into out: inout String
    ) {
        var rest = template
        while let match = nextPlaceholder(in: rest) {
            out += rest[..<match.range.lowerBound]
            let folded = fold(String(match.name))
            if case .text(let text) = variables.value(for: folded), !openNames.contains(folded) {
                openNames.append(folded)
                expand(Substring(text), variables: variables, openNames: &openNames, into: &out)
                openNames.removeLast()
            } else {
                // A reserved name with no value here, a name that has reached
                // itself, or one nobody knows. All stay on screen.
                out += rest[match.range]
            }
            rest = rest[match.range.upperBound...]
        }
        out += rest
    }

    /// Whether what sits between `{{` and the next `}}` can be a placeholder
    /// name: a short label typed into a one-line field, so no braces and no
    /// line breaks.
    ///
    /// Rejecting the rest is what keeps a missing brace local. A snippet
    /// reading `- {{w111}: Logo sin alt text` and, two lines down, a real
    /// `{{firma}}` would otherwise swallow the whole paragraph into one
    /// placeholder.
    private static func isName(_ candidate: Substring) -> Bool {
        let forbidden: Set<Unicode.Scalar> = ["{", "}", "\n", "\r"]
        return !trimmed(candidate).isEmpty && !candidate.unicodeScalars.contains { forbidden.contains($0) }
    }
}
