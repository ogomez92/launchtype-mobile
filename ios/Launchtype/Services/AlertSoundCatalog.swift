import Foundation

/// The bundled tones under `sounds/<category>/`, which the timer and alarm
/// forms offer in their sound picker — the desktop app's folders, with the
/// same stored values.
enum AlertSoundCatalog {
    enum Category: String, Sendable {
        case timers
        case alarms
        /// Short ticks and markers: a stopwatch can sound every second.
        case stopwatch
    }

    /// The tones of one category, sorted by name. `Documents/sounds` is read
    /// alongside the bundled copies, so a tone dropped in through the Files
    /// app shows up too; one present in both is listed once.
    static func sounds(in category: Category) -> [AlertSound] {
        let fileManager = FileManager.default
        let roots = [AppDirectories.sounds, AppDirectories.seedData?.appending(path: "sounds")]
        var found: [String: AlertSound] = [:]
        for root in roots.compactMap(\.self) {
            let folder = root.appending(path: category.rawValue)
            let files = (try? fileManager.contentsOfDirectory(
                at: folder,
                includingPropertiesForKeys: nil,
                options: [.skipsHiddenFiles]
            )) ?? []
            for file in files where file.pathExtension.lowercased() == "wav" {
                let fileName = file.lastPathComponent
                guard found[fileName.lowercased()] == nil else {
                    continue
                }
                found[fileName.lowercased()] = AlertSound(
                    name: displayName(file.deletingPathExtension().lastPathComponent),
                    value: "\(category.rawValue)/\(fileName)"
                )
            }
        }
        return found.values.sorted { $0.name < $1.name }
    }

    /// `chime-carousel` as "Chime Carousel".
    static func displayName(_ stem: String) -> String {
        stem.split(whereSeparator: { $0 == "-" || $0 == "_" || $0 == " " })
            .map { $0.prefix(1).uppercased() + $0.dropFirst() }
            .joined(separator: " ")
    }
}
