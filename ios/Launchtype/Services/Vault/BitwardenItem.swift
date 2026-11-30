import Foundation

/// One item as a Bitwarden export holds it, cut down to the fields the import
/// reads. Everything is optional because an export from a self-hosted
/// Vaultwarden of any age may omit fields a current Bitwarden always writes.
struct BitwardenItem: Decodable, Equatable, Sendable {
    /// Bitwarden's item type discriminators.
    static let typeLogin: UInt8 = 1
    static let typeSecureNote: UInt8 = 2
    static let typeCard: UInt8 = 3
    static let typeIdentity: UInt8 = 4
    static let typeSSHKey: UInt8 = 5

    var name: String
    /// One of the discriminators above, or anything else for a kind of item
    /// this version does not know.
    var itemType: UInt8
    var notes: String?
    var fields: [BitwardenField]
    var login: BitwardenLogin?
    var card: BitwardenCard?
    var identity: BitwardenIdentity?
    var sshKey: BitwardenSSHKey?
    /// Set on items sitting in the trash, which must not be imported.
    var deletedDate: String?

    private enum CodingKeys: String, CodingKey {
        case name
        case itemType = "type"
        case notes
        case fields
        case login
        case card
        case identity
        case sshKey
        case deletedDate
    }

    init(
        name: String = "",
        itemType: UInt8 = 0,
        notes: String? = nil,
        fields: [BitwardenField] = [],
        login: BitwardenLogin? = nil,
        card: BitwardenCard? = nil,
        identity: BitwardenIdentity? = nil,
        sshKey: BitwardenSSHKey? = nil,
        deletedDate: String? = nil
    ) {
        self.name = name
        self.itemType = itemType
        self.notes = notes
        self.fields = fields
        self.login = login
        self.card = card
        self.identity = identity
        self.sshKey = sshKey
        self.deletedDate = deletedDate
    }

    /// Bitwarden writes `null` rather than leaving a field out, `"fields":
    /// null` on items that never had any being the usual one, so a null and a
    /// missing key are read the same way throughout.
    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        name = try container.decodeIfPresent(String.self, forKey: .name) ?? ""
        itemType = try container.decodeIfPresent(UInt8.self, forKey: .itemType) ?? 0
        notes = try container.decodeIfPresent(String.self, forKey: .notes)
        fields = try container.decodeIfPresent([BitwardenField].self, forKey: .fields) ?? []
        login = try container.decodeIfPresent(BitwardenLogin.self, forKey: .login)
        card = try container.decodeIfPresent(BitwardenCard.self, forKey: .card)
        identity = try container.decodeIfPresent(BitwardenIdentity.self, forKey: .identity)
        sshKey = try container.decodeIfPresent(BitwardenSSHKey.self, forKey: .sshKey)
        deletedDate = try container.decodeIfPresent(String.self, forKey: .deletedDate)
    }
}
