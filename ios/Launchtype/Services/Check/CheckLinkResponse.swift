import Foundation

/// The start of a server's answer to a link request: all a check needs, and
/// all it reads.
struct CheckLinkResponse: Sendable, Equatable {
    /// The final HTTP status code, after any redirects.
    let status: Int
    /// The address the redirects ended on, when the system reports one.
    let landed: URL?
}
