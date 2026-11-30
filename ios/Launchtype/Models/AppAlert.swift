import Foundation

/// A failure worth interrupting the user for: spoken, and shown until
/// dismissed, so it cannot be missed.
struct AppAlert: Equatable, Sendable {
    var title: String
    var message: String
}
