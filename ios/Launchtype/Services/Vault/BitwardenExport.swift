import Foundation

/// What was in a file made by Bitwarden's "Export vault".
///
/// Bitwarden writes four kinds of file, and ``read(_:)`` tells them apart by
/// what is in them rather than by the name they were saved under:
///
/// * **JSON** — `{"encrypted": false, "items": [...]}`, every item in the
///   shape ``BitwardenItem`` reads. The organisation export has the same
///   shape, and the bare array `bw list items` prints is taken too.
/// * **JSON, password protected** — the JSON above, sealed with a password
///   chosen at export time. Opened by ``BitwardenProtectedExport/unlock(password:)``.
/// * **JSON, account restricted** — every value sealed with the account's own
///   key. Nothing outside a Bitwarden client logged into that account can read
///   it, so it is recognised only to say so.
/// * **CSV** — logins and secure notes only, since that is all Bitwarden puts
///   in one: no cards, identities or SSH keys.
///
/// The `.zip` export that carries attachments is recognised and turned away
/// with the same advice as the account-restricted one: export again as JSON.
enum BitwardenExport: Equatable, Sendable {
    /// Readable as it stands.
    case items([BitwardenItem])
    /// Needs the export password first.
    case passwordProtected(BitwardenProtectedExport)

    /// Work out what `data` is and read as much of it as can be read without a
    /// password. Quick enough for the main actor: nothing is stretched here.
    ///
    /// An unencrypted export is the user's whole password list in the clear,
    /// so the caller should let go of `data` as soon as this returns.
    static func read(_ data: Data) throws(BitwardenExportError) -> BitwardenExport {
        if data.starts(with: [0x50, 0x4b, 0x03, 0x04]) {
            throw .zip
        }
        guard let text = String(validating: data, as: UTF8.self) else {
            throw .notAnExport
        }
        var scalars = Substring(text).unicodeScalars
        if scalars.first == "\u{FEFF}" {
            scalars.removeFirst()
        }
        scalars = scalars.drop { $0.properties.isWhitespace }
        let body = String(scalars)

        switch scalars.first {
        case "{":
            return try readJSON(body)
        case "[":
            guard let items = try? JSONDecoder().decode([BitwardenItem].self, from: Data(body.utf8)) else {
                throw .notAnExport
            }
            return .items(items)
        case .some:
            guard let items = BitwardenCSV.items(in: body) else {
                throw .notAnExport
            }
            return .items(items)
        case nil:
            throw .notAnExport
        }
    }

    /// Read a JSON export: either the items themselves, or the sealed half of
    /// a password-protected one.
    static func readJSON(_ text: String) throws(BitwardenExportError) -> BitwardenExport {
        let json = Data(text.utf8)
        guard let header = try? JSONDecoder().decode(Header.self, from: json) else {
            throw .notAnExport
        }
        if header.encrypted != true {
            guard let body = try? JSONDecoder().decode(Items.self, from: json) else {
                throw .notAnExport
            }
            return .items(body.items)
        }
        if header.passwordProtected != true {
            throw .accountRestricted
        }

        guard let iterations = header.kdfIterations else {
            throw .damaged
        }
        let kdf: BitwardenKDF
        switch header.kdfType {
        case 0:
            kdf = .pbkdf2(iterations: iterations)
        case 1:
            guard let memoryMiB = header.kdfMemory, let parallelism = header.kdfParallelism else {
                throw .damaged
            }
            kdf = .argon2id(iterations: iterations, memoryMiB: memoryMiB, parallelism: parallelism)
        default:
            throw .unsupportedKDF
        }
        guard kdf.isWithinBitwardenLimits else {
            throw .unsupportedKDF
        }
        guard let salt = header.salt, !salt.isEmpty, let validation = header.validation, let data = header.data else {
            throw .damaged
        }
        return .passwordProtected(
            BitwardenProtectedExport(salt: salt, kdf: kdf, validation: validation, data: data)
        )
    }

    /// The top of a JSON export. `items` is read separately, once it is known
    /// the export is not encrypted: in an account-restricted file every value
    /// in there is ciphertext and not worth the attempt.
    private struct Header: Decodable {
        var encrypted: Bool?
        var passwordProtected: Bool?
        var salt: String?
        var kdfType: UInt8?
        var kdfIterations: UInt32?
        var kdfMemory: UInt32?
        var kdfParallelism: UInt32?
        var validation: String?
        var data: String?

        private enum CodingKeys: String, CodingKey {
            case encrypted
            case passwordProtected
            case salt
            case kdfType
            case kdfIterations
            case kdfMemory
            case kdfParallelism
            case validation = "encKeyValidation_DO_NOT_EDIT"
            case data
        }
    }

    private struct Items: Decodable {
        var items: [BitwardenItem]
    }
}
