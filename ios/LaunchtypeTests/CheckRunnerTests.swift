import Foundation
import Testing
@testable import Launchtype

/// The wording around the two requests, with the requests themselves replaced:
/// nothing here touches the network.
struct CheckRunnerTests {
    private struct Unreachable: Error {}

    private func runner(
        link: @escaping @Sendable (URL) async throws -> CheckLinkResponse = { _ in throw Unreachable() },
        mail: @escaping @Sendable (String) async throws -> Data = { _ in throw Unreachable() }
    ) -> CheckRunner {
        CheckRunner(linkResponse: link, mailRecords: mail)
    }

    @Test func aPageThatAnswersWorks() async {
        let outcome = await runner(link: { url in CheckLinkResponse(status: 200, landed: url) })
            .run(.link("https://example.com"))
        #expect(outcome == .works("Works."))
    }

    @Test func aMissingPageIsBroken() async {
        let outcome = await runner(link: { url in CheckLinkResponse(status: 404, landed: url) })
            .run(.link("https://example.com/nope"))
        #expect(!outcome.works)
        #expect(outcome.sentence.contains("404"))
    }

    @Test func aRedirectSaysWhereItLanded() async {
        let outcome = await runner(link: { _ in
            CheckLinkResponse(status: 200, landed: URL(string: "https://example.com/login?next=x"))
        }).run(.link("https://example.com/moved"))
        #expect(outcome == .works("Works, but it takes you to https://example.com/login."))
    }

    /// The system sends `españa.es` in its ASCII form, which is not a redirect.
    @Test func anAccentedDomainIsNotTakenForARedirect() async {
        let outcome = await runner(link: { url in CheckLinkResponse(status: 200, landed: url) })
            .run(.link("https://españa.es/"))
        #expect(outcome == .works("Works."))
    }

    @Test func aLinkTheSystemCannotReadIsInvalidAndNeverRequested() async {
        let outcome = await runner(link: { _ in
            Issue.record("requested a link with no host")
            return CheckLinkResponse(status: 200, landed: nil)
        }).run(.link("https://"))
        #expect(outcome == .failed("Invalid: that is not a valid link."))
    }

    @Test func aHostThatDoesNotExistIsBroken() async {
        let outcome = await runner(link: { _ in throw URLError(.cannotFindHost) })
            .run(.link("https://launchtype.invalid/"))
        #expect(!outcome.works)
        #expect(outcome.sentence
            == "Broken: could not find the server launchtype.invalid. Check the address and your connection.")
    }

    /// After a redirect the host that failed may not be the one that was pasted.
    @Test func theHostThatFailedIsTheOneNamed() async throws {
        let elsewhere = try #require(URL(string: "https://elsewhere.example/x"))
        let outcome = await runner(link: { _ in
            throw URLError(.timedOut, userInfo: [NSURLErrorFailingURLErrorKey: elsewhere])
        }).run(.link("https://example.com/"))
        #expect(outcome == .failed("Broken: elsewhere.example took too long to answer."))
    }

    @Test func aRedirectLoopIsBroken() async {
        let outcome = await runner(link: { _ in throw URLError(.httpTooManyRedirects) })
            .run(.link("https://example.com/loop"))
        #expect(outcome == .failed("Broken: the link keeps redirecting and never arrives."))
    }

    @Test func anErrorOfAnotherKindStillComesBackAsAnAnswer() async {
        let outcome = await runner().run(.link("https://example.com/"))
        #expect(!outcome.works)
        #expect(outcome.sentence.hasPrefix("Broken: the connection to example.com failed: "))
    }

    @Test func aDomainWithAMailServerWorks() async {
        let outcome = await runner(mail: { _ in
            Data(#"{"Status":0,"Answer":[{"type":15,"data":"5 mx.example.com."}]}"#.utf8)
        }).run(.email(domain: "example.com"))
        #expect(outcome.works)
        #expect(outcome.sentence.hasPrefix("Works: example.com receives email"))
    }

    /// DNS names are ASCII, but the answer is worded with what was pasted.
    @Test func anAccentedDomainIsAskedAboutInItsASCIIForm() async {
        let outcome = await runner(mail: { name in
            #expect(name == "xn--espaa-rta.es")
            return Data(#"{"Status":3}"#.utf8)
        }).run(.email(domain: "españa.es"))
        #expect(outcome == .failed("Broken: the domain españa.es does not exist."))
    }

    @Test func noAnswerAboutADomainCannotBeConfirmed() async {
        let outcome = await runner().run(.email(domain: "example.com"))
        #expect(outcome == .failed("Could not confirm: there was no answer about example.com. Check your connection."))
    }
}
