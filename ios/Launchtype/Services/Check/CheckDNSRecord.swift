/// One record of a DNS-over-HTTPS JSON answer. Anything that is not shaped
/// like a record decodes as one with nothing in it.
struct CheckDNSRecord: Decodable, Sendable {
    /// The record type of a mail server (MX).
    static let mailExchange = 15

    let type: Int?
    let data: String?

    enum CodingKeys: String, CodingKey {
        case type, data
    }

    init(from decoder: any Decoder) throws {
        let container = try? decoder.container(keyedBy: CodingKeys.self)
        type = try? container?.decode(Int.self, forKey: .type)
        data = try? container?.decode(String.self, forKey: .data)
    }
}
