import Foundation
import Synchronization

/// Follows the redirects of one link request, up to a limit, so a link that
/// keeps redirecting is given up on as early as the desktop app does.
final class CheckRedirectLimiter: NSObject, URLSessionTaskDelegate, Sendable {
    private let limit: Int
    private let followed = Mutex(0)

    init(limit: Int) {
        self.limit = limit
    }

    /// Whether a redirect was refused because the limit had been reached. The
    /// request then ends on that redirect's own answer rather than an error,
    /// so the caller has to ask.
    var exceeded: Bool {
        followed.withLock { $0 > limit }
    }

    func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest
    ) async -> URLRequest? {
        let count = followed.withLock { count in
            count += 1
            return count
        }
        return count > limit ? nil : request
    }
}
