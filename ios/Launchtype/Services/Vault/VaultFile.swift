import Foundation

/// The on-disk shapes of the vault, which are the desktop app's and must stay
/// byte-compatible with it: a vault folder copied from Windows has to open
/// here, and one made here has to open there.
enum VaultFile {
    /// The vault folder, inside Documents (so it is reachable through the
    /// Files app, like `snippets/`).
    static let directoryName = "vault"

    /// Holds the wrapped vault key. Its absence is what "the vault has not
    /// been set up yet" means.
    static let metaName = "vault.meta"

    static let entryExtension = "enc"

    /// The sealed contents of a file or folder entry. A different extension
    /// from ``entryExtension``, so nothing that lists entries ever mistakes
    /// one for an entry.
    static let blobExtension = "blob"

    /// First four bytes of every blob.
    static let blobMagic = Data("LTB1".utf8)

    /// First four bytes of every entry file, so a truncated or unrelated file
    /// is rejected before anything is fed to the cipher.
    static let magic = Data("LTV1".utf8)

    /// Associated data for the wrapped vault key: it is not an entry, so it
    /// must not be interchangeable with one.
    static let metaAssociatedData = Data("launchtype-vault-key".utf8)

    static let keyLength = 32
    static let saltLength = 16

    /// `vault/vault.meta`. Field names and order are the desktop app's.
    struct Meta: Codable, Sendable {
        var version: Int
        var kdf: String
        var mCost: UInt32
        var tCost: UInt32
        var pCost: UInt32
        /// Argon2id salt, base64.
        var salt: String
        /// nonce + sealed vault key, base64.
        var wrappedKey: String

        enum CodingKeys: String, CodingKey {
            case version
            case kdf
            case mCost = "m_cost"
            case tCost = "t_cost"
            case pCost = "p_cost"
            case salt
            case wrappedKey = "wrapped_key"
        }

        var parameters: Argon2id.Parameters {
            Argon2id.Parameters(memoryKiB: mCost, iterations: tCost, parallelism: pCost)
        }

        init(parameters: Argon2id.Parameters, salt: Data, wrappedKey: Data) {
            version = 1
            kdf = "argon2id"
            mCost = parameters.memoryKiB
            tCost = parameters.iterations
            pCost = parameters.parallelism
            self.salt = salt.base64EncodedString()
            self.wrappedKey = wrappedKey.base64EncodedString()
        }
    }

    /// What a file or folder entry knows about its blob.
    struct StoredFile: Codable, Sendable, Equatable {
        /// The file's or folder's name when it was added, offered back as the
        /// name to save it under.
        var name: String
        /// Plaintext bytes in the blob (the zip's, for a folder).
        var size: UInt64
        /// The blob's own key, base64. It lives only here, inside the sealed
        /// entry, so the blob opens only through its entry.
        var key: String
    }

    /// The sealed payload of an entry file.
    struct EntryData: Codable, Sendable {
        var name: String
        var shortcut: String
        var secret: String
        /// Absent in vaults written before authenticator entries existed.
        var kind: VaultEntryKind
        /// Only on file and folder entries, and left out of every other entry
        /// entirely so a password entry seals to the same shape it always did.
        var file: StoredFile?

        init(
            name: String,
            shortcut: String,
            secret: String,
            kind: VaultEntryKind = .password,
            file: StoredFile? = nil
        ) {
            self.name = name
            self.shortcut = shortcut
            self.secret = secret
            self.kind = kind
            self.file = file
        }

        init(from decoder: Decoder) throws {
            let container = try decoder.container(keyedBy: CodingKeys.self)
            name = try container.decode(String.self, forKey: .name)
            // The desktop app defaults a missing shortcut rather than failing.
            shortcut = try container.decodeIfPresent(String.self, forKey: .shortcut) ?? ""
            secret = try container.decode(String.self, forKey: .secret)
            // A kind this version does not know fails the decode, and the
            // entry is left out of the list rather than shown as something it
            // is not — and later saved back as that.
            kind = try container.decodeIfPresent(VaultEntryKind.self, forKey: .kind) ?? .password
            file = try container.decodeIfPresent(StoredFile.self, forKey: .file)
        }

        func encode(to encoder: Encoder) throws {
            var container = encoder.container(keyedBy: CodingKeys.self)
            try container.encode(name, forKey: .name)
            try container.encode(shortcut, forKey: .shortcut)
            try container.encode(secret, forKey: .secret)
            try container.encode(kind, forKey: .kind)
            try container.encodeIfPresent(file, forKey: .file)
        }

        enum CodingKeys: String, CodingKey {
            case name
            case shortcut
            case secret
            case kind
            case file
        }
    }

    /// Whether `data` could be a vault entry file at all — the check the zip
    /// importer runs before writing one into Documents.
    static func looksLikeEntry(_ data: Data) -> Bool {
        // Magic, a 12-byte nonce and a 16-byte tag, so anything this short
        // cannot be an entry whatever it claims.
        data.count > magic.count + 28 && data.prefix(magic.count) == magic
    }

    /// Whether `data` could be a vault blob — the same check, for the sealed
    /// contents of a file or folder entry: the magic, a 7-byte nonce prefix
    /// and at least the tag of the one chunk every blob has.
    static func looksLikeBlob(_ data: Data) -> Bool {
        data.count >= blobMagic.count + 7 + 16 && data.prefix(blobMagic.count) == blobMagic
    }
}
