import Foundation

/// `{{query}}` — the one placeholder the device cannot answer. An exact port
/// of the desktop `launchtype-core/src/query.rs`.
///
/// It is answered by the person running the command: a web search is stored
/// once as `https://www.google.com/search?q={{query}}` and asks for the words
/// each time, instead of being one saved command per thing you ever searched
/// for.
///
/// A command may hold several. They are filled in the order they appear —
/// path first, then arguments — which is the order the user is asked for
/// them, so "parameter 1" always means the first `{{query}}` you would read.
///
/// Answers landing inside a URL are percent-encoded, because a space would
/// otherwise produce an address nothing can open. Everywhere else the answer
/// is passed through exactly as typed.
enum CommandQuery {
    /// The placeholder name, without its braces.
    static let name = "query"

    /// `"{{query}}"` — what an insert-variable menu drops into a field.
    static let placeholder = PortableVariables.placeholder(name)

    /// The one-line description shown next to `{{query}}` in an insert menu.
    static let description = "Text Launchtype asks you for every time the command runs"

    /// How many answers a command's `path` and `args` ask for between them.
    /// Zero means an ordinary command that must not enter the prompt.
    static func count(path: String, args: String) -> Int {
        count(in: path) + count(in: args)
    }

    /// The questions to put before running a command: one
    /// ``VariableAsk/positional`` per `{{query}}`, path first.
    static func questions(path: String, args: String) -> [VariableAsk] {
        Array(repeating: .positional, count: count(path: path, args: args))
    }

    /// Substitute `answers` into a command's two fields, in order.
    ///
    /// Every other placeholder is left untouched. A `{{query}}` with no answer
    /// left is also left alone rather than dropped — a visible `{{query}}` in
    /// whatever opens says what went wrong, an empty search box does not.
    static func fill(path: String, args: String, answers: [String]) -> (path: String, args: String) {
        var remaining = answers.makeIterator()
        let filledPath = fill(path, answers: &remaining)
        let filledArgs = fill(args, answers: &remaining)
        return (filledPath, filledArgs)
    }

    /// Percent-encode everything outside RFC 3986's unreserved set.
    ///
    /// Deliberately strict, and space becomes `%20` rather than `+`: the same
    /// answer has to work in a query string (`?q={{query}}`) and in a path
    /// (`/wiki/{{query}}`), and `+` only means a space in the first.
    static func encode(_ value: String) -> String {
        var out = ""
        for byte in value.utf8 {
            let scalar = Unicode.Scalar(byte)
            if isUnreserved(byte) {
                out.unicodeScalars.append(scalar)
            } else {
                let hex = String(byte, radix: 16, uppercase: true)
                out += hex.count < 2 ? "%0\(hex)" : "%\(hex)"
            }
        }
        return out
    }

    private static func count(in template: String) -> Int {
        PortableVariables.placeholderNames(in: template).count { $0 == name }
    }

    private static func fill(_ template: String, answers: inout IndexingIterator<[String]>) -> String {
        var out = ""
        var rest = Substring(template)
        while let match = PortableVariables.nextPlaceholder(in: rest) {
            out += rest[..<match.range.lowerBound]
            if PortableVariables.fold(String(match.name)) != name {
                // Somebody else's placeholder: copy it through braces and all.
                out += rest[match.range]
            } else if let answer = answers.next() {
                // What precedes the placeholder decides the encoding, and it
                // is read off the template rather than off `out`: an answer
                // already substituted could otherwise change how the next one
                // is read.
                let prefix = template[..<match.range.lowerBound]
                out += isInsideURL(prefix) ? encode(answer) : answer
            } else {
                out += placeholder
            }
            rest = rest[match.range.upperBound...]
        }
        out += rest
        return out
    }

    /// Whether the placeholder following `prefix` sits inside a URL.
    ///
    /// What matters is the token the placeholder is part of, which is whatever
    /// follows the last comma, space or quote: arguments are one
    /// comma-separated string, and no URL contains any of those characters.
    ///
    /// The token is not required to *start* with the scheme —
    /// `--app=https://example.com/{{query}}` is how Chrome is told to open a
    /// site as an app — so the `://` is looked for inside the token, with
    /// ``CommandURL/looksLikeURL(_:)`` still covering the schemes that have no
    /// slashes (`mailto:`).
    private static func isInsideURL(_ prefix: Substring) -> Bool {
        let separators: Set<Unicode.Scalar> = [",", " ", "\t", "\"", "'"]
        let scalars = prefix.unicodeScalars
        var token = prefix
        if let separator = scalars.lastIndex(where: { separators.contains($0) }) {
            token = prefix[scalars.index(after: separator)...]
        }
        return PortableVariables.firstIndex(of: "://", in: token, from: token.startIndex) != nil
            || CommandURL.looksLikeURL(String(token))
    }

    private static func isUnreserved(_ byte: UInt8) -> Bool {
        switch byte {
        case UInt8(ascii: "A")...UInt8(ascii: "Z"),
             UInt8(ascii: "a")...UInt8(ascii: "z"),
             UInt8(ascii: "0")...UInt8(ascii: "9"),
             UInt8(ascii: "-"), UInt8(ascii: "_"), UInt8(ascii: "."), UInt8(ascii: "~"):
            true
        default:
            false
        }
    }
}
