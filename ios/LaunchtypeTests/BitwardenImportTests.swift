import Foundation
import Testing
@testable import Launchtype

/// What each kind of Bitwarden item becomes in the vault, and what an import
/// leaves alone.
struct BitwardenImportTests {
    private static let seed = "JBSWY3DPEHPK3PXP"

    private func login(
        _ name: String,
        username: String? = nil,
        password: String? = nil,
        totp: String? = nil
    ) -> BitwardenItem {
        BitwardenItem(
            name: name,
            itemType: BitwardenItem.typeLogin,
            login: BitwardenLogin(username: username, password: password, totp: totp)
        )
    }

    private func parse(_ json: String) throws -> [BitwardenItem] {
        try JSONDecoder().decode([BitwardenItem].self, from: Data(json.utf8))
    }

    private func plan(_ items: [BitwardenItem], existing: [String] = []) -> BitwardenImportPlan {
        BitwardenImport.plan(items: items, existingNames: existing)
    }

    private func names(_ plan: BitwardenImportPlan) -> [String] {
        plan.entries.map(\.name)
    }

    private func secret(of name: String, in plan: BitwardenImportPlan) -> String? {
        plan.entries.first { $0.name == name }?.secret
    }

    @Test func aLoginWithAPasswordBecomesOneEntry() throws {
        let plan = plan([login("GitHub", username: "oriol", password: "hunter2")])
        #expect(names(plan) == ["GitHub (oriol)"])
        let entry = try #require(plan.entries.first)
        #expect(entry.secret == "hunter2")
        #expect(entry.kind == .password)
        #expect(plan.passwords == 1)
        #expect(plan.codes == 0)
    }

    @Test func thePasswordAndTheCodeAreSeparateEntries() throws {
        let plan = plan([login("GitHub", username: "oriol", password: "hunter2", totp: Self.seed)])
        #expect(names(plan) == ["GitHub (oriol)", "GitHub (oriol) (code)"])
        try #require(plan.entries.count == 2)
        #expect(plan.entries[0].kind == .password)
        #expect(plan.entries[1].kind == .totp)
        #expect(plan.entries[1].secret == Self.seed)
    }

    @Test func aLoginWithOnlyASeedStillComesAcross() {
        let plan = plan([login("Bank", totp: Self.seed)])
        #expect(names(plan) == ["Bank (code)"])
        #expect(plan.passwords == 0)
        #expect(plan.codes == 1)
    }

    @Test func aSteamGuardSeedComesAcrossAsACode() {
        let plan = plan([login("Steam", username: "me", password: "pw", totp: "steam://JBSWY3DPEHPK3PXP")])
        #expect(plan.codes == 1)
        #expect(plan.unreadableCodes.isEmpty)
    }

    /// Bitwarden's SDK expects `steam://ABCD123` — with a `1`, which base32
    /// has no letter for — to give N26DF at 2023-01-01T00:00:00Z. The import
    /// has to keep that code working rather than drop the seed as unreadable.
    @Test func aSeedBitwardenReadsDespiteStrayCharactersStillGivesItsCodes() throws {
        let steam = plan([login("Steam", totp: "steam://ABCD123")])
        #expect(steam.unreadableCodes.isEmpty)
        let steamEntry = try #require(steam.entries.first)
        #expect(try Totp.parse(steamEntry.secret).code(at: 1_672_531_200) == "N26DF")

        // The same leniency for an ordinary seed, against the SDK's vector.
        let odd = plan([login("Odd", totp: "KAKFJWOSFJ12NWL")])
        let oddEntry = try #require(odd.entries.first)
        #expect(try Totp.parse(oddEntry.secret).code(at: 1_672_531_200) == "093430")
    }

    @Test func theUsernameIsLeftOffWhenItWouldOnlyRepeatTheName() {
        #expect(names(plan([login("oriol", username: "oriol", password: "x")])) == ["oriol"])
    }

    @Test func anItemWithNoUsernameKeepsItsPlainName() {
        #expect(names(plan([login("Bank", password: "x")])) == ["Bank"])
        #expect(names(plan([login("Bank", username: "   ", password: "x")])) == ["Bank"])
    }

    @Test func twoAccountsOnOneSiteStayTellableApart() {
        let items = [
            login("GitHub", username: "me", password: "a"),
            login("GitHub", username: "work", password: "b")
        ]
        #expect(names(plan(items)) == ["GitHub (me)", "GitHub (work)"])
    }

    @Test func reRunningTheImportAddsNothingAndOverwritesNothing() {
        let items = [login("GitHub", username: "oriol", password: "hunter2", totp: Self.seed)]
        let first = plan(items)

        let second = plan(items, existing: names(first))
        #expect(second.isEmpty, "nothing new the second time")
        #expect(second.alreadyThere == 2)
        #expect(second.empty == 0, "an item already imported is not an empty one")
    }

    @Test func anExistingNameIsMatchedHoweverItWasCapitalised() {
        let plan = plan([login("GitHub", password: "x")], existing: ["  github "])
        #expect(plan.isEmpty)
        #expect(plan.alreadyThere == 1)
    }

    /// Same site, same username, entered twice over the years.
    @Test func twoItemsFoldingToTheSameNameDoNotBothGoIn() {
        let items = [
            login("GitHub", username: "oriol", password: "old"),
            login("github", username: "Oriol", password: "new")
        ]
        let plan = plan(items)
        #expect(plan.entries.count == 1)
        #expect(plan.entries.first?.secret == "old")
        #expect(plan.alreadyThere == 1)
    }

    @Test func aSecureNoteIsItsTextUnderItsOwnName() throws {
        let items = try parse(
            #"[{"type": 2, "name": "Recovery codes", "notes": "aaaa-bbbb\ncccc-dddd", "secureNote": {"type": 0}}]"#
        )
        let plan = plan(items)
        #expect(names(plan) == ["Recovery codes"])
        #expect(plan.entries.first?.secret == "aaaa-bbbb\ncccc-dddd")
        #expect(plan.others == 1)
    }

    @Test func aCardBecomesOneEntryPerDetail() throws {
        let items = try parse(
            #"""
            [{"type": 3, "name": "Visa", "notes": null, "card": {
                "cardholderName": "John Doe", "brand": "Visa", "number": "4111111111111111",
                "expMonth": "1", "expYear": "2032", "code": "123"}}]
            """#
        )
        let plan = plan(items)
        #expect(names(plan) == ["Visa (card number)", "Visa (security code)", "Visa (expiry)", "Visa (cardholder)"])
        #expect(secret(of: "Visa (card number)", in: plan) == "4111111111111111")
        #expect(secret(of: "Visa (security code)", in: plan) == "123")
        #expect(secret(of: "Visa (expiry)", in: plan) == "01/2032")
        #expect(plan.others == 4)
        #expect(plan.passwords == 0)
    }

    @Test func anIdentityKeepsOnlyTheFieldsThatWereFilledIn() throws {
        let items = try parse(
            #"""
            [{"type": 4, "name": "Me", "identity": {
                "title": "Mr", "firstName": "John", "middleName": null, "lastName": "Doe",
                "address1": "1 Main St", "address2": "", "address3": null, "city": "Springfield",
                "state": null, "postalCode": "12345", "country": "US",
                "company": null, "email": "john@example.com", "phone": "555-0100",
                "ssn": "000-00-0000", "username": null, "passportNumber": "X123", "licenseNumber": null}}]
            """#
        )
        let plan = plan(items)
        #expect(names(plan) == [
            "Me (full name)",
            "Me (address)",
            "Me (email)",
            "Me (phone)",
            "Me (social security number)",
            "Me (passport number)"
        ])
        #expect(secret(of: "Me (full name)", in: plan) == "Mr John Doe")
        #expect(secret(of: "Me (address)", in: plan) == "1 Main St, Springfield, 12345, US")
    }

    @Test func anSSHKeyGivesBothHalves() throws {
        let items = try parse(
            #"""
            [{"type": 5, "name": "Server", "sshKey": {
                "privateKey": "-----BEGIN OPENSSH PRIVATE KEY-----\nabc\n-----END OPENSSH PRIVATE KEY-----",
                "publicKey": "ssh-ed25519 AAAA", "keyFingerprint": "SHA256:x"}}]
            """#
        )
        let plan = plan(items)
        #expect(names(plan) == ["Server (private key)", "Server (public key)"])
        let privateKey = try #require(secret(of: "Server (private key)", in: plan))
        #expect(privateKey.contains("\nabc\n"))
    }

    @Test func notesAndCopyableCustomFieldsComeAlongWithAnyItem() throws {
        let items = try parse(
            #"""
            [{"type": 1, "name": "Bank", "notes": "PIN is 1234",
                "login": {"username": "me", "password": "pw", "totp": null},
                "fields": [
                    {"name": "Security answer", "value": "Rex", "type": 1},
                    {"name": "Customer ID", "value": "998877", "type": 0},
                    {"name": "Remember me", "value": "true", "type": 2},
                    {"name": "Linked", "value": null, "type": 3, "linkedId": 101},
                    {"name": null, "value": "anonymous", "type": 0}
                ]}]
            """#
        )
        let plan = plan(items)
        #expect(names(plan) == [
            "Bank (me)",
            "Bank (me) (notes)",
            "Bank (me) (Security answer)",
            "Bank (me) (Customer ID)",
            "Bank (me) (field)"
        ])
        #expect(plan.passwords == 1)
        #expect(plan.others == 4)
    }

    @Test func trashedItemsAreNotResurrectedByTheImport() {
        var deleted = login("Old thing", password: "x")
        deleted.deletedDate = "2026-01-01T00:00:00.000Z"
        let plan = plan([deleted])
        #expect(plan.isEmpty)
        #expect(plan.unsupported == 0)
        #expect(plan.empty == 0)
    }

    @Test func anItemHoldingNothingToCopyIsCountedAsEmpty() {
        let items = [
            login("Just a bookmark", username: "me"),
            login("Nothing", password: "  ", totp: "")
        ]
        let plan = plan(items)
        #expect(plan.isEmpty)
        #expect(plan.empty == 2)
    }

    @Test func anItemTypeFromTheFutureIsCountedRatherThanGuessedAt() throws {
        let plan = plan(try parse(#"[{"type": 9, "name": "Something new", "notes": "x"}]"#))
        #expect(plan.isEmpty)
        #expect(plan.unsupported == 1)
    }

    /// A link asking for a twelve-digit code, which nothing can produce.
    @Test func anUnreadableSeedIsReportedByNameRatherThanStored() {
        let items = [
            login("Weird", password: "hunter2", totp: "otpauth://totp/Weird?secret=JBSWY3DPEHPK3PXP&digits=12")
        ]
        let plan = plan(items)
        // The password still comes across; only the seed is refused.
        #expect(names(plan) == ["Weird"])
        #expect(plan.unreadableCodes == ["Weird"])
        #expect(plan.empty == 0)
    }

    @Test func anOtpauthURIIsAcceptedAsReadilyAsABareSeed() {
        let plan = plan([login("Amazon", totp: "otpauth://totp/Amazon?secret=JBSWY3DPEHPK3PXP")])
        #expect(plan.codes == 1)
    }

    @Test func anItemWithNoNameGetsAPlaceholderRatherThanAnEmptyRow() {
        #expect(names(plan([login("   ", password: "x")])) == ["Untitled"])
    }

    @Test func anItemMissingItsTypeObjectEntirelyDoesNotTrap() throws {
        let items = try parse(
            #"[{"type": 1, "name": "Odd"}, {"type": 3, "name": "Odd card"}, {"type": 4, "name": null}]"#
        )
        let plan = plan(items)
        #expect(plan.isEmpty)
        #expect(plan.empty == 3)
    }

    /// The sentences the confirmation is built from, in the desktop app's
    /// words: the counts first, then a paragraph for each thing left out.
    @Test func theSummarySaysWhatWasFoundAndWhatWillBeLeftAlone() throws {
        var items = [
            login("GitHub", username: "oriol", password: "hunter2", totp: Self.seed),
            login("Weird", password: "x", totp: "otpauth://totp/Weird?secret=JBSWY3DPEHPK3PXP&digits=12"),
            login("Taken", password: "x")
        ]
        items += try parse(#"[{"type": 9, "name": "New"}, {"type": 2, "name": "Note", "notes": "text"}]"#)
        let plan = plan(items, existing: ["taken"])

        #expect(plan.summaryText == """
            Found 2 passwords, 1 authenticator codes and 1 other details, such as card numbers, notes and \
            custom fields, to add.

            1 are already in this vault under the same name and will be left alone.

            1 items are of a kind this version does not know, and will be skipped.

            The authenticator seed could not be read for: Weird. Everything else about those items still \
            comes across.
            """)
        #expect(plan.confirmationText == plan.summaryText + "\n\nAdd them to the vault now?")

        let plain = self.plan([login("GitHub", password: "x")])
        #expect(plain.summaryText == "Found 1 passwords, 0 authenticator codes and 0 other details, "
            + "such as card numbers, notes and custom fields, to add.")
    }

    @Test func anImportThatFindsNothingSaysWhy() throws {
        let alreadyThere = plan([login("GitHub", password: "x")], existing: ["GitHub"])
        #expect(alreadyThere.nothingToImportText
            == "Nothing new to import: all 1 entries found are already in this vault.")

        let unsupported = plan(try parse(#"[{"type": 9, "name": "New"}]"#))
        #expect(unsupported.nothingToImportText
            == "Nothing to import: the 1 items found are of a kind this version does not know.")

        #expect(plan([]).nothingToImportText
            == "Nothing to import: that export holds no passwords, codes or other details to copy.")
    }

    @Test func theResultAnnouncementMentionsFailuresOnlyWhenThereWereSome() {
        #expect(BitwardenImportPlan.resultAnnouncement(added: 12, failed: 0) == "12 added to the vault")
        #expect(BitwardenImportPlan.resultAnnouncement(added: 12, failed: 2)
            == "12 added to the vault 2 could not be saved.")
    }

    /// A plan is the user's whole password list; printing one must not be a
    /// way for it to reach a log.
    @Test func describingAPlannedEntryDoesNotPrintItsSecret() throws {
        let entry = try #require(plan([login("GitHub", password: "hunter2")]).entries.first)
        #expect(!String(describing: entry).contains("hunter2"))
        #expect(!String(reflecting: entry).contains("hunter2"))
    }
}
