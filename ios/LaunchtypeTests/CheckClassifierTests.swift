import Testing
@testable import Launchtype

struct CheckClassifierTests {
    private func classify(_ text: String) -> Result<CheckTarget, CheckInvalid> {
        CheckClassifier.classify(text)
    }

    private func link(_ url: String) -> Result<CheckTarget, CheckInvalid> {
        .success(.link(url))
    }

    private func email(_ domain: String) -> Result<CheckTarget, CheckInvalid> {
        .success(.email(domain: domain))
    }

    @Test func linksAreRecognisedWithOrWithoutAScheme() {
        #expect(classify("https://example.com/a?b=c") == link("https://example.com/a?b=c"))
        #expect(classify("  HTTP://example.com  ") == link("HTTP://example.com"))
        #expect(classify("github.com/ogomez92") == link("https://github.com/ogomez92"))
        #expect(classify("example.com:8080/x") == link("https://example.com:8080/x"))
        #expect(classify("\"https://example.com\"") == link("https://example.com"))
        #expect(classify("<https://example.com>") == link("https://example.com"))
    }

    /// A password in a link has an `@` in it, and that does not make it mail.
    @Test func aLoginInALinkDoesNotMakeItAnEmail() {
        #expect(classify("https://me:pw@example.com/") == link("https://me:pw@example.com/"))
    }

    @Test func otherSchemesAndEmptyHostsAreInvalid() {
        #expect(classify("ftp://example.com") == .failure(.scheme("ftp")))
        #expect(classify("https://") == .failure(.link))
        #expect(classify("https:///path") == .failure(.link))
    }

    @Test func emailAddressesKeepOnlyTheirDomain() {
        #expect(classify("me@example.com") == email("example.com"))
        #expect(classify("mailto:me@example.com?subject=hi") == email("example.com"))
        #expect(classify("MAILTO:me@example.com") == email("example.com"))
        #expect(classify("Oscar <me@example.com>") == email("example.com"))
        #expect(classify("\"O G\" <me@example.com>") == email("example.com"))
        #expect(classify("yo@españa.es") == email("españa.es"))
    }

    @Test(arguments: ["@example.com", "me@", "me@example", "me@example.", "a@b@c.com", "mailto:"])
    func malformedEmailAddressesAreInvalid(text: String) {
        #expect(classify(text) == .failure(.email))
    }

    /// The desktop app checks these on its disk. Here they are recognised so
    /// they can be refused by name instead of being taken for links.
    @Test(arguments: [
        #"C:\Users\me\a b.txt"#,
        #""C:\Users\me\a b.txt""#,
        "C:/Users/me",
        "/Users/me/a.txt",
        "file:///C:/a%20b.txt",
        "file:///Users/me/a.txt"
    ])
    func fullFilePathsAreRefusedAsFilePaths(text: String) {
        #expect(classify(text) == .failure(.filePath))
    }

    @Test(arguments: [
        #"\\host\share"#,
        "//host/share",
        #"/\host\share"#,
        #"\/host\share"#,
        "file://host/share",
        #""\\host\share\a.txt""#
    ])
    func networkSharesAreRefusedHoweverTheyAreWritten(text: String) {
        #expect(classify(text) == .failure(.networkPath))
    }

    @Test(arguments: ["", "   ", "hello there", "1.5", "e.g", "localhost", "notes", #".\relative"#])
    func anythingElseIsInvalid(text: String) {
        #expect(classify(text) == .failure(.unrecognised))
    }

    @Test func everyRefusalLeadsWithItsVerdict() {
        let refusals: [CheckInvalid] = [.unrecognised, .link, .email, .scheme("ftp"), .networkPath, .filePath]
        for refusal in refusals {
            #expect(refusal.message.hasPrefix("Invalid: "))
        }
        #expect(CheckInvalid.scheme("ftp").message == "Invalid: only http and https links can be checked, not ftp.")
        #expect(CheckInvalid.filePath.message.contains("file paths cannot be checked on this device"))
    }
}
