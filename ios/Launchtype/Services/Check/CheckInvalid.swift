/// Why pasted text cannot be checked at all.
enum CheckInvalid: Error, Sendable, Equatable {
    case unrecognised
    case link
    case email
    /// Not http or https; holds the scheme as it was written.
    case scheme(String)
    /// A `\\host\share`. Refused on the desktop because probing one logs in to
    /// that machine; refused here under the same name so the user hears why.
    case networkPath
    /// A full file path (`C:\Users\me\a.txt`, `/Users/me/a.txt`, `file:///…`).
    /// The desktop app looks on its disk; a sandboxed phone has nothing to
    /// look at, so the path is recognised only to be refused clearly instead
    /// of being misread as a link.
    case filePath

    /// The sentence to announce. Like every answer of this mode it leads with
    /// its verdict, because that is the part a screen reader should get to
    /// before the user moves on.
    var message: String {
        switch self {
        case .unrecognised:
            "Invalid: that is not a link or an email address."
        case .link:
            "Invalid: that is not a valid link."
        case .email:
            "Invalid: that is not a valid email address."
        case .scheme(let scheme):
            "Invalid: only http and https links can be checked, not \(scheme)."
        case .networkPath:
            "Invalid: network shares cannot be checked."
        case .filePath:
            "Invalid: file paths cannot be checked on this device, only links and email addresses."
        }
    }
}
