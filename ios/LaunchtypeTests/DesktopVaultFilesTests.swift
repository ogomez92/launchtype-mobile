import Foundation
import Testing
@testable import Launchtype

/// A vault written by the desktop app, with one entry of every kind, opens
/// here: the password, the authenticator seed, a small file, a file longer
/// than one chunk, and a folder.
///
/// The fixture in `Fixtures/DesktopVault` was produced by `launchtype-core`'s
/// own `VaultSession` (`add_file`, `add_folder`) at its test-only Argon2
/// cost. If the entry or blob format ever drifts on either side, this is what
/// fails.
@MainActor
struct DesktopVaultFilesTests {
    private static let password = "correct horse battery"
    private static let passwordID = "13134314-5f2c-4ec4-a6b4-24f3d15f1349"
    private static let codeID = "b44cd7a9-13e4-4393-af24-c4ec3e23fbbe"
    private static let manualID = "e3af5997-9edb-4dac-a8e1-f2c33950cb32"
    private static let bigID = "538758b5-0a86-4921-b954-d8c851ab8c42"
    private static let taxesID = "be44236d-85bb-41d9-b4d4-fdeffccbce12"

    /// A scratch copy of the fixture — unlocking re-dates the files it reads,
    /// which must not happen to the bundle — and a folder to export into.
    private func openFixture() async throws -> (session: VaultSession, scratch: URL) {
        let fixture = try #require(
            Bundle(for: FixtureAnchor.self).url(forResource: "DesktopVault", withExtension: nil),
            "the desktop vault fixture is missing from the test bundle"
        )
        let fileManager = FileManager.default
        let scratch = fileManager.temporaryDirectory.appending(path: "DesktopVault-\(UUID().uuidString)")
        try fileManager.createDirectory(at: scratch, withIntermediateDirectories: true)
        let vault = scratch.appending(path: "vault")
        try fileManager.copyItem(at: fixture, to: vault)
        let session = VaultSession(directory: vault, lockAfterMinutes: 5, kdf: .weak)
        try await session.unlock(password: Self.password)
        return (session, scratch)
    }

    @Test func everyKindOfEntryIsListedAsWhatItIs() async throws {
        let (session, scratch) = try await openFixture()
        defer { try? FileManager.default.removeItem(at: scratch) }
        let kinds = Dictionary(uniqueKeysWithValues: session.entries.map { ($0.id, $0.kind) })
        #expect(kinds == [
            Self.passwordID: .password,
            Self.codeID: .totp,
            Self.manualID: .file,
            Self.bigID: .file,
            Self.taxesID: .folder,
        ])
        #expect(session.entries.map(\.label) == [
            "big, file", "github (gh)", "github (code)", "printer manual, file (pm)", "taxes, folder",
        ])
        #expect(try session.secret(id: Self.passwordID) == "hunter2")
        #expect(try session.originalName(id: Self.manualID) == "manual.txt")
        #expect(try session.originalName(id: Self.taxesID) == "taxes")
        #expect(throws: VaultError.wrongKind) { try session.originalName(id: Self.passwordID) }
    }

    @Test func theAuthenticatorSeedGivesTheCodeTheDesktopWould() async throws {
        let (session, scratch) = try await openFixture()
        defer { try? FileManager.default.removeItem(at: scratch) }
        let totp = try Totp.parse(try session.secret(id: Self.codeID))
        // RFC 6238 arithmetic for the seed JBSWY3DPEHPK3PXP at a fixed time.
        #expect(totp.code(at: Int64(1_700_000_000)) == "324550")
        #expect(totp.secondsRemaining(at: Int64(1_700_000_000)) == 10)
    }

    @Test func desktopFilesComeBackOutByteForByte() async throws {
        let (session, scratch) = try await openFixture()
        defer { try? FileManager.default.removeItem(at: scratch) }
        let manual = try await session.export(id: Self.manualID, into: scratch)
        #expect(manual.lastPathComponent == "manual.txt")
        #expect(try Data(contentsOf: manual) == Data("how to change the toner\n".utf8))

        // 70,000 bytes: a full first chunk, then the last.
        let big = try await session.export(id: Self.bigID, into: scratch)
        #expect(try Data(contentsOf: big) == Data((0..<70_000).map { UInt8($0 % 251) }))

        // Saved again, it does not replace the first copy.
        let again = try await session.export(id: Self.manualID, into: scratch)
        #expect(again.lastPathComponent == "manual (2).txt")
    }

    @Test func aDesktopFolderComesBackOutWhole() async throws {
        let (session, scratch) = try await openFixture()
        defer { try? FileManager.default.removeItem(at: scratch) }
        let taxes = try await session.export(id: Self.taxesID, into: scratch)
        #expect(taxes.lastPathComponent == "taxes")
        #expect(try Data(contentsOf: taxes.appending(path: "return.txt")) == Data("declaración 2025\n".utf8))
        #expect(try Data(contentsOf: taxes.appending(path: "2025/receipt.txt")) == Data("42 euros".utf8))
        var isDirectory: ObjCBool = false
        #expect(FileManager.default.fileExists(
            atPath: taxes.appending(path: "2025/empty").path(percentEncoded: false),
            isDirectory: &isDirectory
        ))
        #expect(isDirectory.boolValue)

        // A second copy goes beside the first, never into it.
        let again = try await session.export(id: Self.taxesID, into: scratch)
        #expect(again.lastPathComponent == "taxes (2)")
    }

    @Test func editingADesktopEntryKeepsWhatKindItIs() async throws {
        let (session, scratch) = try await openFixture()
        defer { try? FileManager.default.removeItem(at: scratch) }
        // The code entry, edited the way the form does it.
        var draft = try session.draft(id: Self.codeID)
        #expect(draft.kind == .totp)
        draft.shortcut = "ghc"
        try session.save(id: draft.id, name: draft.name, shortcut: draft.shortcut, secret: draft.secret, kind: draft.kind)

        // A file entry can be renamed, and still opens afterwards.
        try session.rename(id: Self.manualID, name: "manual", shortcut: "m")
        // But never saved over as text, which would strand its blob.
        #expect(throws: VaultError.wrongKind) {
            try session.save(id: Self.manualID, name: "x", shortcut: "", secret: "y")
        }

        session.lock()
        try await session.unlock(password: Self.password)
        let entries = Dictionary(uniqueKeysWithValues: session.entries.map { ($0.id, $0) })
        #expect(entries[Self.codeID]?.kind == .totp)
        #expect(entries[Self.codeID]?.shortcut == "ghc")
        #expect(entries[Self.manualID]?.label == "manual, file (m)")
        let manual = try await session.export(id: Self.manualID, into: scratch)
        #expect(try Data(contentsOf: manual) == Data("how to change the toner\n".utf8))
    }
}

/// Something to find the test bundle by.
private final class FixtureAnchor {}
