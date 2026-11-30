import Foundation
import Testing
@testable import Launchtype

/// Files and folders kept in the vault, through the session's own API: a
/// copy is encrypted in, comes back out only to a place that was chosen, and
/// goes when its entry goes.
@MainActor
struct VaultFilesTests {
    private static let password = "correct horse battery"

    private func openVault() async throws -> (session: VaultSession, scratch: URL) {
        let scratch = FileManager.default.temporaryDirectory.appending(path: "VaultFiles-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: scratch, withIntermediateDirectories: true)
        let session = VaultSession(directory: scratch.appending(path: "vault"), lockAfterMinutes: 5, kdf: .weak)
        try await session.create(password: Self.password)
        return (session, scratch)
    }

    private func files(in directory: URL, withExtension fileExtension: String) -> [URL] {
        ((try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil)) ?? [])
            .filter { $0.pathExtension == fileExtension }
    }

    @Test func aFileGoesInAndComesBackOut() async throws {
        let (session, scratch) = try await openVault()
        defer { try? FileManager.default.removeItem(at: scratch) }
        let source = scratch.appending(path: "passport scan.pdf")
        let contents = Data((0..<90_000).map { UInt8($0 % 249) })
        try contents.write(to: source)

        let id = try await session.addFile(name: "passport", shortcut: "PP ", source: source)
        #expect(session.entries.map(\.label) == ["passport, file (pp)"])
        #expect(FileManager.default.fileExists(atPath: source.path(percentEncoded: false)), "the original is left where it was")
        #expect(try session.originalName(id: id) == "passport scan.pdf")

        // Nothing about the document is readable in the vault folder.
        let vault = scratch.appending(path: "vault")
        let blob = try #require(files(in: vault, withExtension: "blob").first)
        #expect(blob.deletingPathExtension().lastPathComponent == id)
        let sealed = try Data(contentsOf: blob)
        #expect(VaultFile.looksLikeBlob(sealed))
        #expect(sealed.range(of: contents.prefix(64)) == nil)
        #expect(files(in: vault, withExtension: "tmp").isEmpty)

        session.lock()
        try await session.unlock(password: Self.password)
        let out = scratch.appending(path: "out")
        try FileManager.default.createDirectory(at: out, withIntermediateDirectories: true)
        let saved = try await session.export(id: id, into: out)
        #expect(saved.lastPathComponent == "passport scan.pdf")
        #expect(try Data(contentsOf: saved) == contents)
        // Only the one finished copy: nothing temporary is left beside it.
        #expect(try FileManager.default.contentsOfDirectory(atPath: out.path(percentEncoded: false)) == ["passport scan.pdf"])
    }

    @Test func anEmptyNameTakesTheFilesOwn() async throws {
        let (session, scratch) = try await openVault()
        defer { try? FileManager.default.removeItem(at: scratch) }
        let source = scratch.appending(path: "notes.txt")
        try Data("x".utf8).write(to: source)
        try await session.addFile(name: "  ", shortcut: "", source: source)
        #expect(session.entries.map(\.name) == ["notes.txt"])
    }

    @Test func aFolderGoesInAndComesBackOut() async throws {
        let (session, scratch) = try await openVault()
        defer { try? FileManager.default.removeItem(at: scratch) }
        let source = scratch.appending(path: "taxes")
        try FileManager.default.createDirectory(at: source.appending(path: "2025/empty"), withIntermediateDirectories: true)
        try Data("declaración\n".utf8).write(to: source.appending(path: "return.txt"))
        try Data(repeating: 7, count: 70_000).write(to: source.appending(path: "2025/scan.bin"))

        let id = try await session.addFolder(name: "taxes", shortcut: "", source: source)
        #expect(session.entries.first?.kind == .folder)

        let out = scratch.appending(path: "out")
        try FileManager.default.createDirectory(at: out, withIntermediateDirectories: true)
        let saved = try await session.export(id: id, into: out)
        #expect(try Data(contentsOf: saved.appending(path: "return.txt")) == Data("declaración\n".utf8))
        #expect(try Data(contentsOf: saved.appending(path: "2025/scan.bin")) == Data(repeating: 7, count: 70_000))
        #expect(FileManager.default.fileExists(atPath: saved.appending(path: "2025/empty").path(percentEncoded: false)))
    }

    @Test func theVaultCannotHoldItself() async throws {
        let (session, scratch) = try await openVault()
        defer { try? FileManager.default.removeItem(at: scratch) }
        let vault = scratch.appending(path: "vault")
        await #expect(throws: VaultError.insideVault) {
            try await session.addFolder(name: "oops", shortcut: "", source: vault)
        }
        #expect(session.entries.isEmpty)
        #expect(files(in: vault, withExtension: "blob").isEmpty)
        #expect(files(in: vault, withExtension: "tmp").isEmpty)
    }

    @Test func deletingAnEntryTakesItsContentsWithIt() async throws {
        let (session, scratch) = try await openVault()
        defer { try? FileManager.default.removeItem(at: scratch) }
        let source = scratch.appending(path: "a.txt")
        try Data("aaa".utf8).write(to: source)
        let id = try await session.addFile(name: "a", shortcut: "", source: source)
        let vault = scratch.appending(path: "vault")
        #expect(files(in: vault, withExtension: "blob").count == 1)
        try session.delete(id: id)
        #expect(files(in: vault, withExtension: "blob").isEmpty)
        #expect(files(in: vault, withExtension: "enc").isEmpty)
    }

    @Test func anEntryWhoseContentsAreGoneSaysSoRatherThanSavingNothing() async throws {
        let (session, scratch) = try await openVault()
        defer { try? FileManager.default.removeItem(at: scratch) }
        let source = scratch.appending(path: "a.txt")
        try Data("aaa".utf8).write(to: source)
        let id = try await session.addFile(name: "a", shortcut: "", source: source)
        let vault = scratch.appending(path: "vault")
        try FileManager.default.removeItem(at: try #require(files(in: vault, withExtension: "blob").first))

        let out = scratch.appending(path: "out")
        try FileManager.default.createDirectory(at: out, withIntermediateDirectories: true)
        await #expect(throws: VaultError.damaged) {
            _ = try await session.export(id: id, into: out)
        }
        #expect(try FileManager.default.contentsOfDirectory(atPath: out.path(percentEncoded: false)).isEmpty)
    }

    @Test func aLockedVaultTakesNothingIn() async throws {
        let (session, scratch) = try await openVault()
        defer { try? FileManager.default.removeItem(at: scratch) }
        let source = scratch.appending(path: "a.txt")
        try Data("aaa".utf8).write(to: source)
        session.lock()
        await #expect(throws: VaultError.locked) {
            try await session.addFile(name: "a", shortcut: "", source: source)
        }
    }

    @Test func theVaultsFilesCarryDatesThatSayNothing() async throws {
        let (session, scratch) = try await openVault()
        defer { try? FileManager.default.removeItem(at: scratch) }
        let source = scratch.appending(path: "a.txt")
        try Data("aaa".utf8).write(to: source)
        try await session.addFile(name: "a", shortcut: "", source: source)
        try session.save(id: nil, name: "github", shortcut: "", secret: "hunter2", kind: .password)

        let vault = scratch.appending(path: "vault")
        let written = try FileManager.default.contentsOfDirectory(at: vault, includingPropertiesForKeys: nil)
        #expect(written.count == 4, "the key file, two entries and a blob")
        for file in written {
            let attributes = try FileManager.default.attributesOfItem(atPath: file.path(percentEncoded: false))
            let modified = try #require(attributes[.modificationDate] as? Date)
            let created = try #require(attributes[.creationDate] as? Date)
            #expect(!VaultDates.isReal(modified), "\(file.lastPathComponent) modified \(modified)")
            #expect(!VaultDates.isReal(created), "\(file.lastPathComponent) created \(created)")
        }
    }

    @Test func aNameIsNeverAPathOnTheWayOut() {
        #expect(VaultSession.bareName("manual.txt") == "manual.txt")
        #expect(VaultSession.bareName("../../etc/passwd") == "passwd")
        #expect(VaultSession.bareName(#"C:\Users\me\scan.pdf"#) == "scan.pdf")
        #expect(VaultSession.bareName("..") == "vault item")
        #expect(VaultSession.bareName("") == "vault item")
    }

    @Test func entriesKeepTheirKindAndOldOnesReadAsPasswords() throws {
        let old = try JSONDecoder().decode(
            VaultFile.EntryData.self,
            from: Data(#"{"name": "bank", "secret": "1234"}"#.utf8)
        )
        #expect(old.kind == .password)
        #expect(old.shortcut.isEmpty)
        #expect(old.file == nil)

        // A password entry seals to the shape it always did, plus its kind.
        let written = try JSONEncoder().encode(VaultFile.EntryData(name: "bank", shortcut: "", secret: "1234"))
        let object = try #require(try JSONSerialization.jsonObject(with: written) as? [String: Any])
        #expect(Set(object.keys) == ["name", "shortcut", "secret", "kind"])
        #expect(object["kind"] as? String == "password")

        // A kind from a newer version is not shown as something it is not.
        #expect(throws: (any Error).self) {
            try JSONDecoder().decode(
                VaultFile.EntryData.self,
                from: Data(#"{"name": "x", "secret": "", "kind": "passkey"}"#.utf8)
            )
        }
    }

    /// Leaves a vault behind for the desktop app's own code to open — the
    /// other half of the interoperability claim, checked from outside this
    /// suite. The path is printed so it can be found.
    @Test func writesAVaultForTheDesktopAppToOpen() async throws {
        let scratch = FileManager.default.temporaryDirectory.appending(path: "LaunchtypeInteropVault")
        try? FileManager.default.removeItem(at: scratch)
        try FileManager.default.createDirectory(at: scratch, withIntermediateDirectories: true)
        let session = VaultSession(directory: scratch.appending(path: "vault"), lockAfterMinutes: 5, kdf: .weak)
        try await session.create(password: Self.password)

        let source = scratch.appending(path: "src")
        try FileManager.default.createDirectory(at: source.appending(path: "taxes/2025/empty"), withIntermediateDirectories: true)
        try Data((0..<70_000).map { UInt8($0 % 251) }).write(to: source.appending(path: "big.bin"))
        try Data("declaración 2025\n".utf8).write(to: source.appending(path: "taxes/return.txt"))
        try Data(repeating: 0x41, count: 100_000).write(to: source.appending(path: "taxes/2025/long.txt"))

        try session.save(id: nil, name: "github", shortcut: "gh", secret: "hunter2", kind: .password)
        try session.save(id: nil, name: "github (code)", shortcut: "", secret: "JBSWY3DPEHPK3PXP", kind: .totp)
        try await session.addFile(name: "big", shortcut: "", source: source.appending(path: "big.bin"))
        try await session.addFolder(name: "taxes", shortcut: "", source: source.appending(path: "taxes"))
        #expect(session.entries.count == 4)
        print("LAUNCHTYPE_INTEROP_VAULT=\(scratch.path(percentEncoded: false))")
    }
}
