import Foundation

/// "Does it work?" mode: asking the network. What the text is and how the
/// answers are worded live in `CheckClassifier` and `CheckOutcome`.
///
/// The two requests are closures so the wording around them can be tested
/// without a network; `CheckRunner()` uses the real ones.
struct CheckRunner: Sendable {
    /// Request a link, following redirects, and report where it ended and with
    /// which status. Throws a `URLError` when no server answers.
    var linkResponse: @Sendable (URL) async throws -> CheckLinkResponse
    /// Ask DNS for the mail servers of a domain, already in its ASCII form,
    /// and return the JSON answer.
    var mailRecords: @Sendable (String) async throws -> Data

    init(
        linkResponse: @escaping @Sendable (URL) async throws -> CheckLinkResponse = CheckRunner.requestLink,
        mailRecords: @escaping @Sendable (String) async throws -> Data = CheckRunner.requestMailRecords
    ) {
        self.linkResponse = linkResponse
        self.mailRecords = mailRecords
    }

    /// Run the check. Takes as long as the network takes, at most
    /// `CheckRunner.timeout`, and always comes back with an answer.
    func run(_ target: CheckTarget) async -> CheckOutcome {
        switch target {
        case .link(let address): await checkLink(address)
        case .email(let domain): await checkEmail(domain)
        }
    }

    private func checkLink(_ address: String) async -> CheckOutcome {
        guard let url = URL(string: address), let host = Self.host(of: url), !host.isEmpty else {
            return .failed(CheckInvalid.link.message)
        }
        // Compared as the system wrote it out, so an accented domain sent in
        // its ASCII form does not pass for a redirect.
        let requested = url.absoluteString
        do {
            let response = try await linkResponse(url)
            let landed = response.landed?.absoluteString ?? requested
            return .link(status: response.status, requested: requested, landed: landed)
        } catch let error as URLError {
            // After a redirect the host that failed may not be the one that
            // was pasted.
            let failed = error.failingURL.flatMap(Self.host(of:)) ?? host
            return .transport(CheckTransportFailure(error), host: failed)
        } catch {
            return .transport(.other(reason: error.localizedDescription), host: host)
        }
    }

    /// Whether the domain has a mail server. That is as far as this can go:
    /// the only way to ask about the mailbox itself is an SMTP conversation on
    /// port 25, which home and mobile connections block and big mail providers
    /// will not answer truthfully. Only the domain is sent, never the whole
    /// address.
    private func checkEmail(_ domain: String) async -> CheckOutcome {
        // DNS names are ASCII, so `españa.es` goes out as `xn--espaa-rta.es`.
        // Parsing it as a URL does that conversion.
        let name = URLComponents(string: "https://\(domain)/")?.encodedHost ?? domain
        guard let body = try? await mailRecords(name) else {
            return .mail(domain: domain, answer: .unknown)
        }
        return .mail(domain: domain, answer: .parse(body))
    }

    /// The host of `url` as it is written for people, accents included.
    private static func host(of url: URL) -> String? {
        URLComponents(url: url, resolvingAgainstBaseURL: false)?.host
    }

    // MARK: - The real requests

    /// How long a check may take in all.
    static let timeout: TimeInterval = 20
    static let maxRedirects = 10

    /// Sent the way a browser would name itself, because plenty of sites turn
    /// away anything that does not.
    static let userAgent = "Mozilla/5.0 (iPhone; CPU iPhone OS 26_0 like Mac OS X) launchtype"

    /// Cloudflare's DNS-over-HTTPS endpoint. The system's own resolver API
    /// only looks up addresses, not mail servers.
    static let dnsOverHTTPS = "https://cloudflare-dns.com/dns-query"

    /// Nothing is kept between checks: no cookies, no cache, no credentials.
    private static let session: URLSession = {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = timeout
        configuration.timeoutIntervalForResource = timeout
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        configuration.httpAdditionalHeaders = ["User-Agent": userAgent]
        return URLSession(configuration: configuration)
    }()

    /// A GET rather than a HEAD, because plenty of servers answer HEAD with an
    /// error for pages that are fine. Only the headers are read: the request
    /// is cancelled as soon as they arrive, so a large file is not downloaded.
    @Sendable static func requestLink(_ url: URL) async throws -> CheckLinkResponse {
        var request = URLRequest(url: url)
        request.setValue("*/*", forHTTPHeaderField: "Accept")
        let redirects = CheckRedirectLimiter(limit: maxRedirects)
        let (body, response) = try await session.bytes(for: request, delegate: redirects)
        body.task.cancel()
        if redirects.exceeded {
            throw URLError(.httpTooManyRedirects)
        }
        guard let http = response as? HTTPURLResponse else {
            throw URLError(.badServerResponse)
        }
        return CheckLinkResponse(status: http.statusCode, landed: http.url)
    }

    @Sendable static func requestMailRecords(_ name: String) async throws -> Data {
        guard var components = URLComponents(string: dnsOverHTTPS) else {
            throw URLError(.badURL)
        }
        components.queryItems = [
            URLQueryItem(name: "name", value: name),
            URLQueryItem(name: "type", value: "MX")
        ]
        guard let url = components.url else {
            throw URLError(.badURL)
        }
        var request = URLRequest(url: url)
        request.setValue("application/dns-json", forHTTPHeaderField: "Accept")
        let (body, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
            throw URLError(.badServerResponse)
        }
        return body
    }
}
