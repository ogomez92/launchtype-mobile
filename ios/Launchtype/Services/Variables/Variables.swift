import Foundation

/// The answers for every `{{name}}` the app knows — the iOS counterpart of
/// the desktop `Vars`.
///
/// A plain ordered list. A lookup takes the *first* match, and the user's own
/// variables are added on the end, so a name the app already has keeps the
/// app's meaning: a hand-edited `{{fecha}}` cannot quietly replace the date.
struct Variables: Sendable {
    private var entries: [(name: String, value: VariableValue)]

    /// Build from `(name, value)` pairs. Names are case folded, the way
    /// ``value(for:)`` folds the ones it is asked for.
    init(_ entries: [(name: String, value: VariableValue)] = []) {
        self.entries = entries.map { (PortableVariables.fold($0.name), $0.value) }
    }

    /// Everything a snippet or a command is filled against on iOS: the
    /// reserved desktop names (known, but with no value here), the clock at
    /// `now`, and the user's own variables — in that order, so the built-ins
    /// win.
    static func standard(
        placeholders: Placeholders,
        now: Date,
        timeZone: TimeZone = .current
    ) -> Variables {
        let machine = (PortableVariables.folderNames + PortableVariables.browserNames)
            .map { (name: $0, value: VariableValue.unavailable) }
        return Variables(machine)
            .adding(SnippetVariables.clockVariables(at: now, timeZone: timeZone))
            .adding(placeholders.variables())
    }

    /// What `name` stands for, whatever case it is written in, or nil for a
    /// name nobody has defined.
    func value(for name: String) -> VariableValue? {
        let folded = PortableVariables.fold(name)
        return entries.first { $0.name == folded }?.value
    }

    /// A copy of these variables with `extra` added on the end. On the end,
    /// and not merged: names already present keep their meaning.
    func adding(_ extra: [(name: String, value: VariableValue)]) -> Variables {
        var copy = self
        copy.entries.append(contentsOf: extra.map { (PortableVariables.fold($0.name), $0.value) })
        return copy
    }

    /// The text shown next to a variable in an insert menu, or nil when the
    /// name is unknown or has no value on iOS.
    func displayValue(for name: String) -> String? {
        if case .text(let text) = value(for: name) {
            return text
        }
        return nil
    }
}
