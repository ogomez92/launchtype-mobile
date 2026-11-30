import Foundation

/// `settings.json`: loaded at startup and again after a backup import.
///
/// The file is shared with the desktop app, which keeps many keys this port
/// has no use for. So nothing here ever encodes ``AppSettings`` back out — a
/// change is made by reading the file as a plain JSON object, setting the keys
/// that changed, and writing the object back, which leaves every other key
/// exactly as the desktop app wrote it.
@MainActor
@Observable
final class SettingsStore {
    private(set) var settings: AppSettings
    private let url: URL

    init(url: URL = AppDirectories.documents.appending(path: "settings.json")) {
        self.url = url
        settings = Self.read(from: url)
    }

    /// Re-read the file — after a backup import replaced it.
    func reload() {
        settings = Self.read(from: url)
    }

    /// Remember the Apps Script that Google Calendar mode talks to.
    func setGoogleCalendar(url webAppURL: String, token: String) {
        write([
            AppSettings.CodingKeys.googleCalendarURL.rawValue: .string(webAppURL),
            AppSettings.CodingKeys.googleCalendarToken.rawValue: .string(token),
        ])
    }

    /// Merge `changes` into the file's JSON object and read the result back.
    private func write(_ changes: [String: JSONValue]) {
        var object: [String: JSONValue] = [:]
        if let data = try? Data(contentsOf: url),
           case .object(let existing)? = try? JSONDecoder().decode(JSONValue.self, from: data) {
            object = existing
        }
        object.merge(changes) { _, new in new }
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
        if let data = try? encoder.encode(JSONValue.object(object)) {
            try? data.write(to: url, options: .atomic)
        }
        settings = Self.read(from: url)
    }

    private static func read(from url: URL) -> AppSettings {
        guard let data = try? Data(contentsOf: url),
              let decoded = try? JSONDecoder().decode(AppSettings.self, from: data) else {
            return AppSettings()
        }
        return decoded
    }
}
