/// Something "Does it work?" mode can check.
enum CheckTarget: Sendable, Equatable {
    /// An http or https address, scheme included.
    case link(String)
    /// An email address. Only the domain can be asked about, so only the
    /// domain is kept: the rest of the address never leaves the device.
    case email(domain: String)
}
