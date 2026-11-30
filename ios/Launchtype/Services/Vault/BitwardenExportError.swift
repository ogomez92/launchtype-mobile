import Foundation

/// Why a file could not be read as a Bitwarden export. Each refusal says what
/// to do about it, which for most of them is to export again in a form that
/// can be read.
enum BitwardenExportError: Error, LocalizedError, Equatable, Sendable {
    case notAnExport
    /// Sealed with the account's own key: only Bitwarden can open it.
    case accountRestricted
    /// The `.zip` export with attachments.
    case zip
    /// A key derivation this version does not know, or settings outside what
    /// Bitwarden itself allows.
    case unsupportedKDF
    case wrongPassword
    /// The password was right but the contents would not open or parse.
    case damaged

    var errorDescription: String? {
        switch self {
        case .notAnExport:
            "That file is not a Bitwarden export. In Bitwarden, use Export vault and choose the .json or "
                + ".csv format."
        case .accountRestricted:
            "That export is account restricted, so only Bitwarden itself can open it. Export again and "
                + "choose either the unencrypted .json format or a password-protected export."
        case .zip:
            "That is the .zip export with attachments, which cannot be read here. Export again in the "
                + ".json format."
        case .unsupportedKDF:
            "That export is protected with settings this version cannot open. Export again, either "
                + "unencrypted or protected with a password."
        case .wrongPassword:
            "That is not the password this export was protected with."
        case .damaged:
            "That export is damaged and could not be read."
        }
    }
}
