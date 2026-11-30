/// What a check found. `works` is true only when the thing was confirmed:
/// anything that could not be confirmed counts as not working.
///
/// Every sentence leads with its verdict ("Works", "Broken", "Could not
/// confirm", "Invalid"), because that is the part a screen reader should get
/// to before the user moves on.
struct CheckOutcome: Sendable, Equatable {
    let works: Bool
    let sentence: String

    static func works(_ sentence: String) -> CheckOutcome {
        CheckOutcome(works: true, sentence: sentence)
    }

    static func failed(_ sentence: String) -> CheckOutcome {
        CheckOutcome(works: false, sentence: sentence)
    }

    /// What the server's final status code says about the link. `requested`
    /// and `landed` are the address asked for and the one the redirects ended
    /// on.
    static func link(status: Int, requested: String, landed: String) -> CheckOutcome {
        switch status {
        case 200...299 where samePlace(requested, landed):
            .works("Works.")
        // Worth saying: a dead page sent to the home page, or a private one
        // sent to a login, also finishes with a 200.
        case 200...299:
            .works("Works, but it takes you to \(withoutQuery(landed)).")
        case 404, 410:
            .failed("Broken: that page does not exist (status \(status)).")
        case 401, 407:
            .failed("Could not confirm: that page asks for a login (status \(status)).")
        // Sites turn automated requests away with all of these, so none of
        // them says the page is gone.
        case 403, 405, 406, 429, 451, 503, 999:
            .failed(
                "Could not confirm: the server refused to answer (status \(status)). "
                    + "It may still open in a browser."
            )
        case 500...599:
            .failed("Broken: the server has a problem (status \(status)).")
        default:
            .failed("Could not confirm: the server answered with status \(status).")
        }
    }

    /// What the DNS answer says about an email address's domain.
    static func mail(domain: String, answer: CheckMailAnswer) -> CheckOutcome {
        switch answer {
        case .receives:
            .works(
                "Works: \(domain) receives email, "
                    + "but there is no way to tell from here whether this address exists."
            )
        case .refuses:
            .failed("Broken: \(domain) does not accept email.")
        case .noSuchDomain:
            .failed("Broken: the domain \(domain) does not exist.")
        case .noMailServer:
            .failed("Broken: \(domain) exists but has no mail server.")
        case .unknown:
            .failed("Could not confirm: there was no answer about \(domain). Check your connection.")
        }
    }

    /// What a request that never got an answer says about the link. `host` is
    /// the server that failed, which after a redirect may not be the one that
    /// was pasted.
    static func transport(_ failure: CheckTransportFailure, host: String) -> CheckOutcome {
        switch failure {
        case .invalidLink:
            .failed(CheckInvalid.link.message)
        case .serverNotFound:
            .failed("Broken: could not find the server \(host). Check the address and your connection.")
        case .tooManyRedirects:
            .failed("Broken: the link keeps redirecting and never arrives.")
        case .timedOut:
            .failed("Broken: \(host) took too long to answer.")
        case .badCertificate:
            .failed("Broken: the security certificate of \(host) is not valid.")
        case .connectionRefused:
            .failed("Broken: could not connect to \(host).")
        case .other(let reason):
            .failed("Broken: the connection to \(host) failed: \(reason)")
        }
    }

    private static func withoutQuery(_ url: String) -> Substring {
        url.prefix { $0 != "?" && $0 != "#" }
    }

    /// Whether a redirect only tidied the address up: https for http, `www.`
    /// added or dropped, a trailing slash, or a change of query string.
    private static func samePlace(_ first: String, _ second: String) -> Bool {
        func key(_ url: String) -> Substring {
            var key = Substring(withoutQuery(url).lowercased())
            if let separator = key.firstRange(of: "://") {
                key = key[separator.upperBound...]
            }
            if key.hasPrefix("www.") {
                key = key.dropFirst(4)
            }
            while key.hasSuffix("/") {
                key = key.dropLast()
            }
            return key
        }
        return key(first) == key(second)
    }
}
