import Foundation

/// The user's own `{{name}}` variables: `snippets/placeholders.json`, the
/// desktop app's file in the desktop app's place, so one set of variables
/// serves both.
@MainActor
@Observable
final class PlaceholdersStore {
    private(set) var placeholders = Placeholders()
    private let url: URL

    init(url: URL = AppDirectories.snippets.appending(path: Placeholders.fileName)) {
        self.url = url
        reload()
    }

    /// Re-read the file — at startup, and after a backup import replaced it.
    func reload() {
        guard let text = try? String(contentsOf: url, encoding: .utf8) else {
            placeholders = Placeholders()
            return
        }
        placeholders = Placeholders(json: text)
    }

    /// Write a variable. `original` is the name it had before an edit, so a
    /// rename removes the old spelling rather than leaving both. Returns
    /// whether the file was written.
    @discardableResult
    func define(_ name: String, text: String, replacing original: String? = nil) -> Bool {
        var changed = placeholders
        if let original, Placeholders.fold(original) != Placeholders.fold(name) {
            changed.remove(original)
        }
        changed.set(name, text: text)
        return write(changed)
    }

    @discardableResult
    func forget(_ name: String) -> Bool {
        var changed = placeholders
        guard changed.remove(name) else {
            return false
        }
        return write(changed)
    }

    private func write(_ changed: Placeholders) -> Bool {
        do {
            try FileManager.default.createDirectory(
                at: url.deletingLastPathComponent(),
                withIntermediateDirectories: true
            )
            try changed.toJSON().write(to: url, atomically: true, encoding: .utf8)
        } catch {
            return false
        }
        placeholders = changed
        return true
    }
}
