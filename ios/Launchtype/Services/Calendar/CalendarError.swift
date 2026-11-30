import Foundation

/// Why the calendar script could not be asked, or what it answered instead.
struct CalendarError: Error, LocalizedError, Equatable, Sendable {
    var message: String
    /// The script turned the secret down, so the stored one is no use.
    var unauthorized = false

    var errorDescription: String? { message }
}
