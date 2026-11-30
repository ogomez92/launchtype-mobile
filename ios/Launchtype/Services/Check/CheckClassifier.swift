/// "Does it work?" mode: working out what pasted text is. A port of the
/// desktop app's `check::classify`; `CheckRunner` does the asking and
/// `CheckOutcome` words the answers.
enum CheckClassifier {
    /// Work out what pasted text is: a link or an email address to check, or
    /// the reason it cannot be checked.
    ///
    /// File paths and network shares are recognised exactly as on the desktop,
    /// so that they are refused by name rather than misread as links, but
    /// nothing on this device is ever probed for them.
    static func classify(_ text: String) -> Result<CheckTarget, CheckInvalid> {
        let text = unwrap(text)
        if text.isEmpty {
            return .failure(.unrecognised)
        }
        if lowercasedASCII(text.prefix(7)) == "mailto:" {
            let address = text.dropFirst(7).prefix { $0 != "?" }
            return email(address)
        }

        let cleaned = cleanPath(text)
        // Before the absolute test: that one does not count `\/host` as
        // absolute, and Windows still reads it as a share.
        if isNetworkLocation(cleaned) {
            return .failure(.networkPath)
        }
        if isAbsoluteLocation(cleaned) {
            return .failure(.filePath)
        }

        if let withScheme = linkWithScheme(text) {
            return withScheme
        }
        if text.contains(where: \.isWhitespace) {
            return .failure(.unrecognised)
        }
        if text.contains("@") && !text.contains("/") {
            return email(text)
        }
        return bareLink(text)
    }

    /// The answer for text that starts with a scheme (`https://…`, `ftp://…`),
    /// or nil when it does not.
    private static func linkWithScheme(_ text: Substring) -> Result<CheckTarget, CheckInvalid>? {
        guard let separator = text.firstRange(of: "://") else {
            return nil
        }
        let scheme = text[..<separator.lowerBound]
        let rest = text[separator.upperBound...]
        guard isScheme(scheme) else {
            return nil
        }
        let lowered = lowercasedASCII(scheme)
        if lowered != "http" && lowered != "https" {
            return .failure(.scheme(String(scheme)))
        }
        if rest.prefix(while: isInsideHost).isEmpty {
            return .failure(.link)
        }
        return .success(.link(String(text)))
    }

    /// `github.com/ogomez92` is how plenty of links get copied: text that
    /// starts with a domain is a link without its `https://`.
    private static func bareLink(_ text: Substring) -> Result<CheckTarget, CheckInvalid> {
        var host = text.prefix(while: isInsideHost)
        if let colon = host.lastIndex(of: ":") {
            let port = host[host.index(after: colon)...]
            if !port.isEmpty && port.allSatisfy({ $0.isASCII && $0.isNumber }) {
                host = host[..<colon]
            }
        }
        if isDomain(host) {
            return .success(.link("https://\(text)"))
        }
        return .failure(.unrecognised)
    }

    /// Peel what copying tends to leave around the text: spaces, a pair of
    /// quotes, and the name in `Oscar <oscar@example.com>`.
    private static func unwrap(_ text: String) -> Substring {
        let text = trimmed(Substring(text))
        if text.hasSuffix(">") {
            let inner = text.dropLast()
            if let bracket = inner.lastIndex(of: "<") {
                return trimmed(inner[inner.index(after: bracket)...])
            }
        }
        for quote: Character in ["\"", "'"] where text.count >= 2 {
            if text.first == quote && text.last == quote {
                return trimmed(text.dropFirst().dropLast())
            }
        }
        return text
    }

    private static func trimmed(_ text: Substring) -> Substring {
        var text = text.drop(while: \.isWhitespace)
        while text.last?.isWhitespace == true {
            text = text.dropLast()
        }
        return text
    }

    /// Lowercase A to Z only, as schemes are compared: `İ` must not turn into
    /// an `i`.
    private static func lowercasedASCII(_ text: Substring) -> String {
        String(text.map { $0.isASCII ? Character($0.lowercased()) : $0 })
    }

    /// Whether `character` can still belong to the host of an address: the
    /// path, the query and the fragment each start with their own mark.
    private static func isInsideHost(_ character: Character) -> Bool {
        character != "/" && character != "?" && character != "#"
    }

    private static func isScheme(_ text: Substring) -> Bool {
        guard let first = text.first, first.isASCII, first.isLetter else {
            return false
        }
        return text.allSatisfy { character in
            character.isASCII && (character.isLetter || character.isNumber
                || character == "+" || character == "-" || character == ".")
        }
    }

    /// The target for an email address, or `.email` if it is not shaped like
    /// one.
    private static func email(_ address: Substring) -> Result<CheckTarget, CheckInvalid> {
        guard let atSign = address.lastIndex(of: "@") else {
            return .failure(.email)
        }
        let local = address[..<atSign]
        let domain = address[address.index(after: atSign)...]
        let usable = !local.isEmpty
            && !local.contains("@")
            && !local.contains(where: \.isWhitespace)
            && isDomain(domain)
        return usable ? .success(.email(domain: String(domain))) : .failure(.email)
    }

    /// At least two dotted labels and a top level that is not a number, so
    /// `1.5`, `e.g` and `localhost` are not taken for addresses. Letters may
    /// be accented: `españa.es` is a real domain.
    private static func isDomain(_ text: Substring) -> Bool {
        let labels = text.split(separator: ".", omittingEmptySubsequences: false)
        guard labels.count >= 2, let top = labels.last else {
            return false
        }
        let labelsAreValid = labels.allSatisfy { label in
            !label.isEmpty
                && !label.hasPrefix("-")
                && !label.hasSuffix("-")
                && label.allSatisfy { $0.isLetter || $0.isNumber || $0 == "-" }
        }
        return labelsAreValid
            && top.count >= 2
            && !top.allSatisfy { $0.isASCII && $0.isNumber }
    }

    // MARK: - Paths, recognised only to be refused

    /// Trim, unquote, and turn a `file://` URL back into a path.
    private static func cleanPath(_ candidate: Substring) -> String {
        var unquoted = candidate.drop { $0 == "\"" }
        while unquoted.last == "\"" {
            unquoted = unquoted.dropLast()
        }
        let text = trimmed(unquoted)
        guard text.hasPrefix("file://") else {
            return String(text)
        }
        let decoded = percentDecoded(text.dropFirst(7))
        // `file://server/share` has no third slash: the host is the first part
        // of the share's path, so it gets its two slashes back.
        guard decoded.hasPrefix("/") else {
            return "//\(decoded)"
        }
        // `file:///C:/x` and `file:///home/x` both do have one; a Windows
        // drive letter does not want it, a POSIX path is nothing without it.
        let withoutSlash = String(decoded.dropFirst())
        return isAbsoluteLocation(withoutSlash) ? withoutSlash : decoded
    }

    private static func percentDecoded(_ text: Substring) -> String {
        let bytes = Array(text.utf8)
        var decoded: [UInt8] = []
        var index = 0
        while index < bytes.count {
            if bytes[index] == UInt8(ascii: "%"), index + 2 < bytes.count,
               let high = Character(Unicode.Scalar(bytes[index + 1])).hexDigitValue,
               let low = Character(Unicode.Scalar(bytes[index + 2])).hexDigitValue {
                decoded.append(UInt8(high * 16 + low))
                index += 3
            } else {
                decoded.append(bytes[index])
                index += 1
            }
        }
        // Bytes that are not text leave the path as it was written: it is
        // refused either way.
        return String(validating: decoded, as: UTF8.self) ?? String(text)
    }

    /// Whether `value` names a location on another machine: a `\\host\share`,
    /// in either slash direction. The two slashes may differ: Windows reads
    /// `/\host\share` as a share as well.
    private static func isNetworkLocation(_ value: String) -> Bool {
        let bytes = Array(value.utf8.prefix(3))
        return bytes.count == 3 && bytes[..<2].allSatisfy(isSlash)
    }

    /// Whether `value` names an absolute location: a drive letter, a share, or
    /// a POSIX absolute path.
    private static func isAbsoluteLocation(_ value: String) -> Bool {
        let bytes = Array(value.utf8.prefix(3))
        if value.hasPrefix("\\\\") || value.hasPrefix("//") {
            return true
        }
        if bytes.count == 3, bytes[1] == UInt8(ascii: ":"),
           (UInt8(ascii: "a")...UInt8(ascii: "z")).contains(bytes[0] | 0x20) {
            return isSlash(bytes[2])
        }
        return value.hasPrefix("/")
    }

    private static func isSlash(_ byte: UInt8) -> Bool {
        byte == UInt8(ascii: "/") || byte == UInt8(ascii: "\\")
    }
}
