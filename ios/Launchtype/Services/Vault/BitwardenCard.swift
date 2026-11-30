import Foundation

/// The card half of a Bitwarden item, cut down to what the import reads. The
/// brand is left behind: it is not something anybody pastes.
struct BitwardenCard: Decodable, Equatable, Sendable {
    var cardholderName: String?
    var number: String?
    /// The security code on the back.
    var code: String?
    var expMonth: String?
    var expYear: String?

    init(
        cardholderName: String? = nil,
        number: String? = nil,
        code: String? = nil,
        expMonth: String? = nil,
        expYear: String? = nil
    ) {
        self.cardholderName = cardholderName
        self.number = number
        self.code = code
        self.expMonth = expMonth
        self.expYear = expYear
    }
}
