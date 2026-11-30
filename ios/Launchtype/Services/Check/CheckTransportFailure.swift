import Foundation

/// Why a link request never got an answer from a server, reduced to the cases
/// that are worded differently (see `CheckOutcome.transport(_:host:)`).
enum CheckTransportFailure: Sendable, Equatable {
    case invalidLink
    case serverNotFound
    case tooManyRedirects
    case timedOut
    case badCertificate
    case connectionRefused
    /// Anything else; holds the system's own description of what went wrong.
    case other(reason: String)

    /// Sort a URL loading error into one of the cases above.
    init(_ error: URLError) {
        switch error.code {
        case .badURL, .unsupportedURL:
            self = .invalidLink
        case .cannotFindHost, .dnsLookupFailed:
            self = .serverNotFound
        case .httpTooManyRedirects:
            self = .tooManyRedirects
        case .timedOut:
            self = .timedOut
        case .serverCertificateUntrusted, .serverCertificateHasBadDate,
             .serverCertificateHasUnknownRoot, .serverCertificateNotYetValid:
            self = .badCertificate
        case .cannotConnectToHost:
            self = .connectionRefused
        default:
            self = .other(reason: error.localizedDescription)
        }
    }
}
