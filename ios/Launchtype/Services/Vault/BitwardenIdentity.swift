import Foundation

/// The identity half of a Bitwarden item. Every field is optional because most
/// identities have only a few of them filled in.
struct BitwardenIdentity: Decodable, Equatable, Sendable {
    var title: String?
    var firstName: String?
    var middleName: String?
    var lastName: String?
    var address1: String?
    var address2: String?
    var address3: String?
    var city: String?
    var state: String?
    var postalCode: String?
    var country: String?
    var company: String?
    var email: String?
    var phone: String?
    var ssn: String?
    var username: String?
    var passportNumber: String?
    var licenseNumber: String?
}
