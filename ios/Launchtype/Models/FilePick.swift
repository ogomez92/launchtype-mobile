import UniformTypeIdentifiers

/// What the one system file picker is up for. A single picker driven by this
/// value, rather than one per purpose: several importers on one view do not
/// reliably all present.
enum FilePick: Equatable, Sendable {
    /// A backup zip to restore.
    case backup
    /// A `vault` folder copied over from the desktop app.
    case vaultFolder
    /// A Bitwarden export to bring into the vault.
    case bitwardenExport
    /// A file to keep in the vault.
    case vaultFile
    /// A folder to keep in the vault.
    case vaultFolderContents
    /// Where to save a copy of a file or folder entry.
    case exportDestination

    var contentTypes: [UTType] {
        switch self {
        case .backup: [.zip]
        case .vaultFolder, .vaultFolderContents, .exportDestination: [.folder]
        case .bitwardenExport: [.json, .commaSeparatedText]
        case .vaultFile: [.item]
        }
    }
}
