import Foundation
import Testing
@testable import Launchtype

struct CheckOutcomeTests {
    private let url = "https://example.com/"

    @Test func onlyASuccessStatusCountsAsWorking() {
        #expect(CheckOutcome.link(status: 200, requested: url, landed: url).works)
        #expect(CheckOutcome.link(status: 204, requested: url, landed: url).works)
        for code in [301, 400, 401, 403, 404, 410, 429, 500, 503, 999] {
            #expect(!CheckOutcome.link(status: code, requested: url, landed: url).works, "\(code)")
        }
    }

    @Test func theStatusDecidesHowAFailureIsWorded() {
        func sentence(_ code: Int) -> String {
            CheckOutcome.link(status: code, requested: url, landed: url).sentence
        }
        #expect(sentence(404) == "Broken: that page does not exist (status 404).")
        #expect(sentence(500).hasPrefix("Broken"))
        #expect(sentence(401) == "Could not confirm: that page asks for a login (status 401).")
        #expect(sentence(403).hasPrefix("Could not confirm"))
        #expect(sentence(503).hasPrefix("Could not confirm"))
        #expect(sentence(301) == "Could not confirm: the server answered with status 301.")
    }

    @Test(arguments: [
        ("http://example.com", "https://example.com/"),
        ("https://example.com", "https://www.example.com/"),
        ("https://www.example.com/a/", "https://example.com/a"),
        ("https://example.com/a", "https://example.com/a?from=b")
    ])
    func aRedirectThatOnlyTidiesTheAddressIsNotMentioned(asked: String, landed: String) {
        #expect(CheckOutcome.link(status: 200, requested: asked, landed: landed).sentence == "Works.")
    }

    @Test func aRealRedirectIsMentionedWithoutItsQuery() {
        let moved = CheckOutcome.link(
            status: 200,
            requested: "https://a.com/doc",
            landed: "https://login.a.com/in?next=doc"
        )
        #expect(moved.works)
        #expect(moved.sentence == "Works, but it takes you to https://login.a.com/in.")
    }

    @Test func dnsAnswersAreRead() {
        let gmail = #"{"Status":0,"Answer":[{"name":"gmail.com","type":15,"data":"5 gmail-smtp-in.l.google.com."}]}"#
        #expect(CheckMailAnswer.parse(gmail) == .receives)
        let nullMX = #"{"Status":0,"Answer":[{"name":"example.com","type":15,"data":"0 ."}]}"#
        #expect(CheckMailAnswer.parse(nullMX) == .refuses)
        #expect(CheckMailAnswer.parse(#"{"Status":3}"#) == .noSuchDomain)
        #expect(CheckMailAnswer.parse(#"{"Status":0}"#) == .noMailServer)
        let onlyCNAME = #"{"Status":0,"Answer":[{"type":5,"data":"other.example.com."}]}"#
        #expect(CheckMailAnswer.parse(onlyCNAME) == .noMailServer)
        #expect(CheckMailAnswer.parse(#"{"Status":2}"#) == .unknown)
        #expect(CheckMailAnswer.parse("not json") == .unknown)
    }

    /// One odd record must not spoil the ones that can be read.
    @Test func dnsAnswersAreReadLeniently() {
        let mixed = #"{"Status":0,"Answer":[{"type":"MX"},7,{"type":15,"data":"10 mx.example.com."}]}"#
        #expect(CheckMailAnswer.parse(mixed) == .receives)
        #expect(CheckMailAnswer.parse(#"{"Status":0,"Answer":"none"}"#) == .noMailServer)
        #expect(CheckMailAnswer.parse(#"{"Status":"0"}"#) == .unknown)
        #expect(CheckMailAnswer.parse("[]") == .unknown)
    }

    @Test func onlyADomainWithAMailServerCountsAsWorking() {
        #expect(CheckOutcome.mail(domain: "a.com", answer: .receives).works)
        let failures: [CheckMailAnswer] = [.refuses, .noMailServer, .noSuchDomain, .unknown]
        for answer in failures {
            let outcome = CheckOutcome.mail(domain: "a.com", answer: answer)
            #expect(!outcome.works)
            #expect(outcome.sentence.contains("a.com"))
        }
    }

    @Test func loadingErrorsAreSortedByWhatWentWrong() {
        #expect(CheckTransportFailure(URLError(.cannotFindHost)) == .serverNotFound)
        #expect(CheckTransportFailure(URLError(.dnsLookupFailed)) == .serverNotFound)
        #expect(CheckTransportFailure(URLError(.httpTooManyRedirects)) == .tooManyRedirects)
        #expect(CheckTransportFailure(URLError(.timedOut)) == .timedOut)
        #expect(CheckTransportFailure(URLError(.serverCertificateHasBadDate)) == .badCertificate)
        #expect(CheckTransportFailure(URLError(.serverCertificateUntrusted)) == .badCertificate)
        #expect(CheckTransportFailure(URLError(.cannotConnectToHost)) == .connectionRefused)
        #expect(CheckTransportFailure(URLError(.unsupportedURL)) == .invalidLink)
        guard case .other = CheckTransportFailure(URLError(.networkConnectionLost)) else {
            Issue.record("a lost connection has no wording of its own")
            return
        }
    }

    @Test func aFailedConnectionIsNeverWorkingAndNamesTheHost() {
        let failures: [CheckTransportFailure] = [
            .serverNotFound, .timedOut, .badCertificate, .connectionRefused, .other(reason: "It broke.")
        ]
        for failure in failures {
            let outcome = CheckOutcome.transport(failure, host: "a.com")
            #expect(!outcome.works)
            #expect(outcome.sentence.hasPrefix("Broken: "))
            #expect(outcome.sentence.contains("a.com"))
        }
        #expect(CheckOutcome.transport(.tooManyRedirects, host: "a.com").sentence
            == "Broken: the link keeps redirecting and never arrives.")
        #expect(CheckOutcome.transport(.invalidLink, host: "a.com").sentence
            == "Invalid: that is not a valid link.")
    }

    @Test func aRowReadsItsAnswerBeforeItsText() {
        let row = CheckRecord(text: "example.com", outcome: .works("Works."))
        #expect(row.label == "Works. example.com")
        #expect(row.id == "example.com")
    }

    @Test func aRepeatedCheckMovesToTheTopInsteadOfRepeating() {
        let first = CheckRecord(text: "a.com", outcome: .works("Works."))
        let second = CheckRecord(text: "b.com", outcome: .works("Works."))
        let again = CheckRecord(text: "a.com", outcome: .failed("Broken: could not connect to a.com."))
        var rows = CheckRecord.adding(first, to: [])
        rows = CheckRecord.adding(second, to: rows)
        rows = CheckRecord.adding(again, to: rows)
        #expect(rows == [again, second])
    }

    @Test func theListKeepsOnlyTheNewestRows() {
        var rows: [CheckRecord] = []
        for number in 0..<(CheckRecord.maxRows + 5) {
            rows = CheckRecord.adding(CheckRecord(text: "\(number).com", outcome: .works("Works.")), to: rows)
        }
        #expect(rows.count == CheckRecord.maxRows)
        #expect(rows.first?.text == "\(CheckRecord.maxRows + 4).com")
    }
}
