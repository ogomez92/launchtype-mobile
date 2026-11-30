import Foundation

/// `snippets/placeholders.json` — the variables the user writes for
/// themselves. An exact port of the desktop
/// `launchtype-core/src/placeholders.rs`; this type only turns JSON text into
/// values and back, reading and writing the file is the caller's business.
///
/// A name and the text it stands for, written once and used everywhere
/// `{{name}}` is understood — in a snippet, and in a command's path or
/// arguments. The file is a plain JSON object and is meant to be readable by
/// whoever opens it:
///
/// ```json
/// {
///   "hi": "Hola, ¿qué tal?",
///   "sig": "Un saludo,\nOscar"
/// }
/// ```
struct Placeholders: Equatable, Sendable {
    /// What the file is called, inside the snippets folder.
    static let fileName = "placeholders.json"

    /// Every variable, sorted by case-folded name so that an insert menu and
    /// the file on disk both stay in a stable, findable order.
    private(set) var entries: [PlaceholderEntry] = []

    /// An empty set, which is what most people have.
    init() {}

    /// Read the file's contents. Anything malformed yields an empty set rather
    /// than an error: this file is hand-editable, and a stray comma must cost
    /// the user their variables for as long as it takes to fix, not stop the
    /// app from starting.
    ///
    /// A non-string value is somebody's half-finished edit and is skipped, as
    /// is a blank name. Should a hand-edited file spell one name twice
    /// (`"hi"` and `"Hi"`), one of them wins — the one sorting last by bytes.
    init(json: String) {
        guard let object = try? JSONSerialization.jsonObject(with: Data(json.utf8)),
              let dictionary = object as? NSDictionary else {
            return
        }
        var pairs: [(name: String, text: String)] = []
        for (key, value) in dictionary {
            if let name = key as? String, let text = value as? String {
                pairs.append((name, text))
            }
        }
        pairs.sort { $0.name.utf8.lexicographicallyPrecedes($1.name.utf8) }
        for pair in pairs where !Self.fold(pair.name).isEmpty {
            set(pair.name, text: pair.text)
        }
    }

    /// Whether there are no variables at all.
    var isEmpty: Bool { entries.isEmpty }

    /// The text `name` stands for, whatever case it is written in.
    func text(for name: String) -> String? {
        let folded = Self.fold(name)
        return entries.first { Self.fold($0.name) == folded }?.text
    }

    /// Define `name`, replacing any existing one. The new spelling wins: a
    /// user retyping `Hi` for `hi` has renamed it, not made a second one.
    /// Validate the name with ``nameError(for:reserved:)`` first.
    mutating func set(_ name: String, text: String) {
        let trimmed = String(PortableVariables.trimmed(Substring(name)))
        remove(trimmed)
        entries.append(PlaceholderEntry(name: trimmed, text: text))
        entries.sort { Self.fold($0.name).utf8.lexicographicallyPrecedes(Self.fold($1.name).utf8) }
    }

    /// Forget `name`. True when there was one to forget.
    @discardableResult
    mutating func remove(_ name: String) -> Bool {
        let folded = Self.fold(name)
        let before = entries.count
        entries.removeAll { Self.fold($0.name) == folded }
        return entries.count != before
    }

    /// These variables as ``Variables`` entries, names case folded, so a
    /// snippet or a command expands them alongside the clock.
    func variables() -> [(name: String, value: VariableValue)] {
        entries.map { (Self.fold($0.name), .text($0.text)) }
    }

    /// The file's contents: a sorted JSON object indented by two spaces,
    /// byte-identical to what the desktop app writes, because people open
    /// this one by hand.
    func toJSON() -> String {
        if entries.isEmpty {
            return "{}"
        }
        let lines = entries
            .sorted { $0.name.utf8.lexicographicallyPrecedes($1.name.utf8) }
            .map { "  \(Self.quoted($0.name)): \(Self.quoted($0.text))" }
        return "{\n" + lines.joined(separator: ",\n") + "\n}"
    }

    /// Why `name` cannot be used for a variable of one's own, or nil when it
    /// can. The message is meant to be shown to the user as it comes.
    ///
    /// `reserved` is every name the app already answers itself; the default is
    /// ``PortableVariables/reservedNames``.
    static func nameError(
        for name: String,
        reserved: [String] = PortableVariables.reservedNames
    ) -> String? {
        let trimmed = String(PortableVariables.trimmed(Substring(name)))
        if trimmed.isEmpty {
            return "Please give the variable a name."
        }
        // The braces are how the name is recognised; one inside it would end
        // the placeholder early and leave the rest of the name in the text.
        if trimmed.unicodeScalars.contains(where: { $0 == "{" || $0 == "}" }) {
            return "A variable name cannot contain { or }."
        }
        let folded = fold(trimmed)
        if reserved.contains(where: { fold($0) == folded }) {
            return "\(trimmed) is already a Launchtype variable. Please pick another name."
        }
        return nil
    }

    /// How two spellings of one name are compared: trimmed and fully case
    /// folded, so `Ñ` matches `ñ`.
    static func fold(_ name: String) -> String {
        PortableVariables.fold(String(PortableVariables.trimmed(Substring(name))))
    }

    /// `value` as a JSON string literal, escaped the way the desktop's
    /// serialiser does it: only quotes, backslashes and control characters.
    private static func quoted(_ value: String) -> String {
        var out = "\""
        for scalar in value.unicodeScalars {
            switch scalar {
            case "\"": out += "\\\""
            case "\\": out += "\\\\"
            case "\u{08}": out += "\\b"
            case "\u{0C}": out += "\\f"
            case "\n": out += "\\n"
            case "\r": out += "\\r"
            case "\t": out += "\\t"
            case _ where scalar.value < 0x20:
                let hex = String(scalar.value, radix: 16)
                out += hex.count < 2 ? "\\u000\(hex)" : "\\u00\(hex)"
            default:
                out.unicodeScalars.append(scalar)
            }
        }
        return out + "\""
    }
}
