import Foundation

/// What DNS said about an email address's domain.
enum CheckMailAnswer: Sendable, Equatable {
    case receives
    /// A null MX record (RFC 7505): the domain states that it takes no mail.
    case refuses
    case noMailServer
    case noSuchDomain
    /// No usable answer, which says nothing about the domain.
    case unknown

    /// Read a DNS-over-HTTPS JSON answer to an MX query.
    static func parse(_ body: Data) -> CheckMailAnswer {
        guard let reply = try? JSONDecoder().decode(CheckDNSReply.self, from: body) else {
            return .unknown
        }
        switch reply.status {
        case CheckDNSReply.nameError: return .noSuchDomain
        case CheckDNSReply.noError: break
        default: return .unknown
        }
        // An answer can also hold the CNAMEs it went through, so filter by type.
        let exchanges = reply.records
            .filter { $0.type == CheckDNSRecord.mailExchange }
            .compactMap { record -> Substring? in
                // The data of an MX record is "priority exchange".
                let fields = (record.data ?? "").split(whereSeparator: \.isWhitespace)
                return fields.count > 1 ? fields[1] : nil
            }
        if exchanges.isEmpty {
            return .noMailServer
        }
        return exchanges.allSatisfy { $0 == "." } ? .refuses : .receives
    }

    /// Same, from text.
    static func parse(_ body: String) -> CheckMailAnswer {
        parse(Data(body.utf8))
    }
}
