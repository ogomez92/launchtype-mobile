import Foundation

/// The login half of a Bitwarden item, cut down to what the import reads.
struct BitwardenLogin: Decodable, Equatable, Sendable {
    var username: String?
    var password: String?
    /// A bare base32 seed, a whole `otpauth://` URI or a `steam://` seed,
    /// depending on how it was originally entered.
    var totp: String?

    init(username: String? = nil, password: String? = nil, totp: String? = nil) {
        self.username = username
        self.password = password
        self.totp = totp
    }
}
