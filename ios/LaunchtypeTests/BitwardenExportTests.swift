import Foundation
import Testing
@testable import Launchtype

/// Reading the files Bitwarden's "Export vault" writes, checked against
/// Bitwarden's own known answers and against an export sealed by something
/// other than this code.
struct BitwardenExportTests {
    private func items(_ text: String) throws -> [BitwardenItem] {
        guard case .items(let items) = try BitwardenExport.read(Data(text.utf8)) else {
            Issue.record("expected items, got a password-protected export")
            return []
        }
        return items
    }

    private func plan(_ items: [BitwardenItem]) -> BitwardenImportPlan {
        BitwardenImport.plan(items: items, existingNames: [])
    }

    private func names(_ items: [BitwardenItem]) -> [String] {
        plan(items).entries.map(\.name)
    }

    private func readError(_ data: Data) -> BitwardenExportError? {
        do {
            _ = try BitwardenExport.read(data)
            return nil
        } catch {
            return error
        }
    }

    private func unlockError(_ export: BitwardenProtectedExport, password: String) -> BitwardenExportError? {
        do {
            _ = try export.unlock(password: password)
            return nil
        } catch {
            return error
        }
    }

    /// The known answers Bitwarden's SDK tests its own KDFs and key stretching
    /// against (`bitwarden-crypto`, `kdf.rs` and `keys/utils.rs`).
    private static let kdfAnswer: [UInt8] = [
        31, 79, 104, 226, 150, 71, 177, 90, 194, 80, 172, 209, 17, 129, 132, 81, 138, 167, 69, 167, 254, 149, 2,
        27, 39, 197, 64, 42, 22, 195, 86, 75
    ]

    @Test func pbkdf2MatchesBitwarden() {
        let key = BitwardenKDF.pbkdf2(iterations: 10_000).derive(password: "67t9b5g67$%Dh89n", salt: "test_key")
        #expect(key == Self.kdfAnswer)
    }

    @Test func argon2idMatchesBitwarden() {
        let kdf = BitwardenKDF.argon2id(iterations: 4, memoryMiB: 32, parallelism: 2)
        let key = kdf.derive(password: "67t9b5g67$%Dh89n", salt: "test_key")
        #expect(key == [
            207, 240, 225, 177, 162, 19, 163, 76, 98, 106, 179, 175, 224, 9, 17, 240, 20, 147, 237, 47, 246,
            150, 141, 184, 62, 225, 131, 242, 51, 53, 225, 242
        ])
    }

    @Test func stretchingMatchesBitwarden() {
        let keys = BitwardenExportKeys(stretching: Self.kdfAnswer)
        #expect(keys.encryption == [
            111, 31, 178, 45, 238, 152, 37, 114, 143, 215, 124, 83, 135, 173, 195, 23, 142, 134, 120, 249, 61,
            132, 163, 182, 113, 197, 189, 204, 188, 21, 237, 96
        ])
        #expect(keys.mac.withUnsafeBytes { Array($0) } == [
            221, 127, 206, 234, 101, 27, 202, 38, 86, 52, 34, 28, 78, 28, 185, 16, 48, 61, 127, 166, 209, 247,
            194, 87, 232, 26, 48, 85, 193, 249, 179, 155
        ])
    }

    /// A password-protected export built outside either app — PBKDF2, HKDF
    /// and HMAC from Python's standard library, AES-256-CBC from OpenSSL —
    /// following Bitwarden's format, so the whole chain is checked against an
    /// implementation that is not this one. Password: "correct horse".
    ///
    /// It is the desktop app's own fixture (`bitwarden-protected.json`),
    /// base64 into this file rather than added as a bundle resource so that
    /// nothing about the test target's packaging can quietly stop it running.
    private static let protectedFixture = """
        ewogICJlbmNyeXB0ZWQiOiB0cnVlLAogICJwYXNzd29yZFByb3RlY3RlZCI6IHRydWUsCiAgInNhbHQiOiAiYTNG\
        Y3N5ZGVNNi9zZ21VeXhyQm1qdz09IiwKICAia2RmVHlwZSI6IDAsCiAgImtkZkl0ZXJhdGlvbnMiOiA1MDAwLAog\
        ICJrZGZNZW1vcnkiOiBudWxsLAogICJrZGZQYXJhbGxlbGlzbSI6IG51bGwsCiAgImVuY0tleVZhbGlkYXRpb25f\
        RE9fTk9UX0VESVQiOiAiMi41TTNweFFpaUN0WnNlblo5c0FnUE1nPT18Q29UOXVyOFVkSENsSnRsVVpSYUYxZUF1\
        WEQ3RGxUZHNZblNpQ1Zod09TNG83TEhwN0FQQmVDU3hOeldXOE81L3w3T2ZaNlNZazh0K25UL1ZhOU5lZzFET0t5\
        UEhvUlpoeDNGamRRaldRU3RFPSIsCiAgImRhdGEiOiAiMi5HTklDS2l2MUlnWXZXT2FBMGJDb2xRPT18V2VlZWY5\
        MjVhVDROYTVGWWJ1R1l5MGZadTFiVlVlSGtZdFNCOE5TbENCcThzNmZ5V0tkMkNZVytSWG15WXhDNEtGUnRRdTlO\
        YU8yNFVhL0V5c2FSUUtZd1BaZHp1TVZpd01HUjFBK2FGK2pDaGJETW1BM01tSTkvUXZOajU2SWQ5S1p2L1MwZFU2\
        a0F0UFBDWlhVNm1GbU9MWSs2R3BBVXhKUG9LY0VIV04ra0ZaYlNHbnRCR3hlL25mVmkxSlVXUmhlYUROK3RXcWYy\
        NkxjNXB6Y2ZCb3MvanFXaHFjRGRFbWdiNGZCQUZESjYrS1JQbzl2S1cyTUlzRTYzRDdBdmE0ZytOUlRkdVdJZURP\
        UDIzT2M1QTBsaDVhdUpuUXZ3Y29VbnI2RStvYmtvOU0xMUhvdGFYcW81NGdXZ0VlekFLRFVycm53b2hsc2JRYklp\
        VXNydkRIR1dpbmViM1FtTWNEZWtySG04R0VtYXcxbkNGVUlUUjlYSW84V2U2S1VyMHYyTDd4VEVJSXl4TG02Z1NB\
        SFRzR0tvWVNuN0JCSzViSFJlaThxQU1YU1NmTTBhZzhtSEVFdS84Q0VpVEltSWo2emVabWo2d2tKZnlBMWZsVFFs\
        ZmttcHZtTnFUandRRzkyTDlDWnJyNE5TeVYrUVkyMGVDSmJLbGkxOFkwbkp8MGFoTml2NXNvcEVEb2xVOFJCWVRD\
        dlZQcEwvSGg1VDZnbWNha1h5VkVLYz0iCn0K
        """

    private func protected() throws -> BitwardenProtectedExport {
        let data = try #require(Data(base64Encoded: Self.protectedFixture))
        guard case .passwordProtected(let export) = try BitwardenExport.read(data) else {
            throw BitwardenExportError.notAnExport
        }
        return export
    }

    @Test func aPasswordProtectedExportOpensWithItsPassword() throws {
        let items = try protected().unlock(password: "correct horse")
        #expect(names(items) == ["GitHub (oriol)", "GitHub (oriol) (code)"])
    }

    @Test func aWrongExportPasswordIsToldApartFromADamagedFile() throws {
        #expect(unlockError(try protected(), password: "wrong horse") == .wrongPassword)
        #expect(unlockError(try protected(), password: "") == .wrongPassword)
    }

    @Test func aTamperedExportIsRefusedRatherThanDecrypted() throws {
        var export = try protected()
        // Flip one character of the ciphertext; the MAC must catch it.
        var data = Array(export.data)
        let index = try #require(data.firstIndex(of: "|")) + 5
        data[index] = data[index] == "A" ? "B" : "A"
        export.data = String(data)
        #expect(unlockError(export, password: "correct horse") == .damaged)
    }

    /// The validation value is what tells the two failures apart, so damage
    /// there reads as a wrong password — the same answer the desktop app
    /// gives, and the reason the prompt is offered again.
    @Test func aDamagedValidationValueReadsAsAWrongPassword() throws {
        var export = try protected()
        export.validation = "2.not|an|encstring"
        #expect(unlockError(export, password: "correct horse") == .wrongPassword)
    }

    @Test func anAccountRestrictedExportIsRecognised() {
        let json = """
            {"encrypted": true, "encKeyValidation_DO_NOT_EDIT": "2.a|b|c",
                "folders": [], "items": [{"type": 1, "name": "2.x|y|z"}]}
            """
        #expect(readError(Data(json.utf8)) == .accountRestricted)
    }

    @Test func absurdKDFSettingsAreRefusedRatherThanObeyed() {
        let json = """
            {"encrypted": true, "passwordProtected": true, "salt": "c2FsdA==",
                "kdfType": 1, "kdfIterations": 3, "kdfMemory": 1000000, "kdfParallelism": 4,
                "encKeyValidation_DO_NOT_EDIT": "2.a|b|c", "data": "2.a|b|c"}
            """
        #expect(readError(Data(json.utf8)) == .unsupportedKDF)
        let unknown = json.replacing(#""kdfType": 1"#, with: #""kdfType": 7"#)
        #expect(readError(Data(unknown.utf8)) == .unsupportedKDF)
    }

    /// A protected export with part of its header gone is damaged, not
    /// something else's file: the flags that say what it is are still there.
    @Test func aProtectedExportMissingPartOfItsHeaderIsDamaged() {
        let json = """
            {"encrypted": true, "passwordProtected": true, "salt": "",
                "kdfType": 0, "kdfIterations": 5000,
                "encKeyValidation_DO_NOT_EDIT": "2.a|b|c", "data": "2.a|b|c"}
            """
        #expect(readError(Data(json.utf8)) == .damaged)
        let noIterations = json.replacing(#""kdfIterations": 5000,"#, with: "")
        #expect(readError(Data(noIterations.utf8)) == .damaged)
    }

    @Test func aZipExportIsRecognised() {
        #expect(readError(Data([0x50, 0x4b, 0x03, 0x04] + Array("rest of a zip".utf8))) == .zip)
    }

    @Test func somethingElseEntirelyIsNotAnExport() {
        let candidates: [Data] = [
            Data(),
            Data("   ".utf8),
            Data(#"{"commands": []}"#.utf8),
            Data("hello,world\n1,2\n".utf8),
            Data([0xff, 0xfe, 0x00])
        ]
        for data in candidates {
            #expect(readError(data) == .notAnExport, "\(Array(data))")
        }
    }

    /// The unencrypted export Bitwarden's SDK writes in its own tests
    /// (`bitwarden-exporters/resources/json_export.json`), cut down to one of
    /// each kind of item and with the fields this module ignores left in.
    @Test func bitwardensOwnJSONExportReads() throws {
        let json = #"""
            {
              "encrypted": false,
              "folders": [{"id": "942e2984-1b9a-453b-b039-b107012713b9", "name": "Important"}],
              "items": [
                {
                  "passwordHistory": null, "revisionDate": "2024-01-30T14:09:33.753Z",
                  "creationDate": "2024-01-30T11:23:54.416Z", "deletedDate": null,
                  "id": "25c8c414-b446-48e9-a1bd-b10700bbd740", "organizationId": null,
                  "folderId": "942e2984-1b9a-453b-b039-b107012713b9", "type": 1, "reprompt": 0,
                  "name": "Bitwarden", "notes": "My note", "favorite": true,
                  "fields": [
                    {"name": "Text", "value": "A", "type": 0, "linkedId": null},
                    {"name": "Hidden", "value": "B", "type": 1, "linkedId": null},
                    {"name": "Boolean (true)", "value": "true", "type": 2, "linkedId": null},
                    {"name": "Linked", "value": null, "type": 3, "linkedId": 101}
                  ],
                  "login": {
                    "fido2Credentials": [],
                    "uris": [{"match": null, "uri": "https://vault.bitwarden.com"}],
                    "username": "test@bitwarden.com", "password": "asdfasdfasdf", "totp": "ABC"
                  },
                  "collectionIds": null
                },
                {
                  "id": "23f0f877-42b1-4820-a850-b10700bc41eb", "type": 2, "name": "My secure note",
                  "notes": "Very secure!", "secureNote": {"type": 0}, "fields": null, "deletedDate": null
                },
                {
                  "id": "3ed8de45-48ee-4e26-a2dc-b10701276c53", "type": 3, "name": "My card", "notes": null,
                  "card": {"cardholderName": "John Doe", "expMonth": "1", "expYear": "2032",
                           "code": "123", "brand": "Visa", "number": "4111111111111111"},
                  "deletedDate": null
                },
                {
                  "id": "41cc3bc1-c3d9-4637-876c-b10701273712", "type": 4, "name": "My identity",
                  "identity": {"title": "Mr", "firstName": "John", "middleName": null, "lastName": "Doe",
                               "address1": null, "address2": null, "address3": null, "city": null,
                               "state": null, "postalCode": null, "country": null, "company": "Bitwarden",
                               "email": null, "phone": null, "ssn": null, "username": "JDoe",
                               "passportNumber": null, "licenseNumber": null},
                  "deletedDate": null
                },
                {
                  "id": "646594a9-a9cb-4082-9d57-0024c3fbcaa9", "type": 5, "name": "My ssh key",
                  "sshKey": {"privateKey": "-----BEGIN OPENSSH PRIVATE KEY-----\nx\n-----END OPENSSH PRIVATE KEY-----",
                             "publicKey": "ssh-ed25519 AAAA", "fingerprint": "SHA256:x"},
                  "deletedDate": null
                }
              ]
            }
            """#
        #expect(names(try items(json)) == [
            "Bitwarden (test@bitwarden.com)",
            "Bitwarden (test@bitwarden.com) (code)",
            "Bitwarden (test@bitwarden.com) (notes)",
            "Bitwarden (test@bitwarden.com) (Text)",
            "Bitwarden (test@bitwarden.com) (Hidden)",
            "My secure note",
            "My card (card number)",
            "My card (security code)",
            "My card (expiry)",
            "My card (cardholder)",
            "My identity (full name)",
            "My identity (company)",
            "My identity (username)",
            "My ssh key (private key)",
            "My ssh key (public key)"
        ])
    }

    @Test func theBareArrayBwListItemsPrintsIsTakenToo() throws {
        let items = try items(#"[{"type": 1, "name": "A", "login": {"password": "x"}}]"#)
        #expect(names(items) == ["A"])
    }

    @Test func aByteOrderMarkDoesNotHideTheJSON() throws {
        let items = try items("\u{feff}{\"encrypted\": false, \"items\": []}")
        #expect(items.isEmpty)
    }

    /// The exact text Bitwarden's SDK expects its CSV exporter to write.
    @Test func bitwardensOwnCSVExportReads() throws {
        let csv = [
            "folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp",
            ",,login,test@bitwarden.com,,,0,https://google.com,test@bitwarden.com,Abc123,",
            "Test Folder B,1,login,Steam Account,,\"Test: v\nHidden: asdfer\",0,https://steampowered.com,"
                + "steam,3Pvb8u7EfbV*nJ,steam://ABCD123",
            ""
        ]
        .joined(separator: "\n")
        let entries = plan(try items(csv)).entries
        #expect(entries.map(\.name) == [
            "test@bitwarden.com",
            "Steam Account (steam)",
            "Steam Account (steam) (code)",
            "Steam Account (steam) (Test)",
            "Steam Account (steam) (Hidden)"
        ])
        #expect(entries.map(\.secret) == [
            "Abc123",
            "3Pvb8u7EfbV*nJ",
            // Stored the way Bitwarden reads it: the stray "1" dropped.
            "steam://ABCD23",
            "v",
            "asdfer"
        ])
    }

    @Test func aCSVNoteWithQuotesCommasAndLineBreaksSurvives() throws {
        let csv = "collections,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\r\n"
            + ",note,Wifi,\"line one, with a comma\r\nline \"\"two\"\"\",,0,,,,\r\n"
        let entries = plan(try items(csv)).entries
        #expect(entries.count == 1)
        #expect(entries.first?.name == "Wifi")
        #expect(entries.first?.secret == "line one, with a comma\r\nline \"two\"")
    }

    /// Custom fields packed into a CSV cell with Windows line endings, and a
    /// name that itself holds a colon: the split is at the last `": "`.
    @Test func csvCustomFieldsSplitAtTheLastColonOnEachLine() {
        let fields = BitwardenCSV.customFields("Note: to self: buy milk\r\nno separator here\r\nPIN: 1234")
        #expect(fields == [
            BitwardenField(name: "Note: to self", value: "buy milk"),
            BitwardenField(name: "PIN", value: "1234")
        ])
    }

    /// The sealed data is ciphertext, but there is no reason for it to reach a
    /// log line either.
    @Test func describingAProtectedExportDoesNotPrintItsContents() throws {
        let export = try protected()
        #expect(!String(describing: export).contains(export.data))
        #expect(!String(reflecting: export).contains(export.data))
    }
}
