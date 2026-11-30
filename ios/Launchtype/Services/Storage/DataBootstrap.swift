import Foundation

/// First-launch seeding and notification-sound syncing. Seeding copies the
/// bundled desktop data into Documents item by item, never overwriting a file
/// the user already has, so a partially customized install survives updates.
enum DataBootstrap {
    static func run() {
        seedIfNeeded()
        syncNotificationSounds()
    }

    private static func seedIfNeeded() {
        guard let seed = AppDirectories.seedData else {
            return
        }
        let fileManager = FileManager.default
        let contents = (try? fileManager.contentsOfDirectory(at: seed, includingPropertiesForKeys: nil)) ?? []
        for source in contents {
            let destination = AppDirectories.documents.appending(path: source.lastPathComponent)
            if !fileManager.fileExists(atPath: destination.path(percentEncoded: false)) {
                try? fileManager.copyItem(at: source, to: destination)
            }
        }
    }

    /// iOS only plays custom notification sounds from `Library/Sounds`, which
    /// is flat, so every playable sound — the bundled tones first, then the
    /// user-visible `Documents/sounds` folder over the top of them, subfolders
    /// included — is mirrored there by file name each launch. A file replaced
    /// through the Files app takes effect on next start. Internal so a backup
    /// import can re-mirror immediately.
    static func syncNotificationSounds() {
        let fileManager = FileManager.default
        let library = AppDirectories.librarySounds
        try? fileManager.createDirectory(at: library, withIntermediateDirectories: true)
        let playable: Set<String> = ["wav", "caf", "aiff", "aif"]
        let roots = [AppDirectories.seedData?.appending(path: "sounds"), AppDirectories.sounds]
        for root in roots.compactMap(\.self) {
            let enumerator = fileManager.enumerator(
                at: root,
                includingPropertiesForKeys: [.isRegularFileKey],
                options: [.skipsHiddenFiles]
            )
            while let source = enumerator?.nextObject() as? URL {
                guard playable.contains(source.pathExtension.lowercased()),
                      (try? source.resourceValues(forKeys: [.isRegularFileKey]))?.isRegularFile == true else {
                    continue
                }
                let destination = library.appending(path: source.lastPathComponent)
                if fileManager.fileExists(atPath: destination.path(percentEncoded: false)) {
                    try? fileManager.removeItem(at: destination)
                }
                try? fileManager.copyItem(at: source, to: destination)
            }
        }
    }
}
