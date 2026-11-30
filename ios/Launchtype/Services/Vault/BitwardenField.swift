import Foundation

/// A custom field on a Bitwarden item.
struct BitwardenField: Decodable, Equatable, Sendable {
    /// Custom field types: 0 is plain text and 1 is hidden, both worth
    /// copying; 2 is a checkbox and 3 a link to another field of the same
    /// item.
    static let typeText: UInt8 = 0
    static let typeHidden: UInt8 = 1

    var name: String?
    var value: String?
    var fieldType: UInt8

    private enum CodingKeys: String, CodingKey {
        case name
        case value
        case fieldType = "type"
    }

    init(name: String? = nil, value: String? = nil, fieldType: UInt8 = BitwardenField.typeText) {
        self.name = name
        self.value = value
        self.fieldType = fieldType
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        name = try container.decodeIfPresent(String.self, forKey: .name)
        value = try container.decodeIfPresent(String.self, forKey: .value)
        fieldType = try container.decodeIfPresent(UInt8.self, forKey: .fieldType) ?? BitwardenField.typeText
    }
}
