/// The parts of a DNS-over-HTTPS JSON answer that a check reads. Every field
/// is read leniently: one of the wrong type counts as missing rather than
/// spoiling the whole answer.
struct CheckDNSReply: Decodable, Sendable {
    /// The status of a query that was answered.
    static let noError = 0
    /// The status of a query about a domain that does not exist.
    static let nameError = 3

    let status: Int?
    let records: [CheckDNSRecord]

    enum CodingKeys: String, CodingKey {
        case status = "Status"
        case records = "Answer"
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        status = try? container.decode(Int.self, forKey: .status)
        records = (try? container.decode([CheckDNSRecord].self, forKey: .records)) ?? []
    }
}
