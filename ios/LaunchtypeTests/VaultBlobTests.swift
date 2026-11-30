import CryptoKit
import Foundation
import Testing
@testable import Launchtype

/// The sealed contents of file and folder entries: that what goes in comes
/// back out, and that a blob which has been cut short, altered, or moved to
/// another entry is refused rather than half-read.
struct VaultBlobTests {
    private let key = SymmetricKey(size: .bits256)
    private let aad = Data("3f2b6c1e-entry".utf8)

    private func scratch() throws -> URL {
        let directory = FileManager.default.temporaryDirectory.appending(path: "BlobTest-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        return directory
    }

    private func pattern(_ count: Int) -> Data {
        Data((0..<count).map { UInt8(truncatingIfNeeded: $0 &* 31 &+ 7) })
    }

    @Test(arguments: [0, 1, 1000, 65_535, 65_536, 65_537, 131_072, 200_001])
    func contentsOfEveryAwkwardLengthRoundTrip(length: Int) throws {
        let directory = try scratch()
        defer { try? FileManager.default.removeItem(at: directory) }
        let source = directory.appending(path: "in")
        let blob = directory.appending(path: "x.blob")
        let output = directory.appending(path: "out")
        let contents = pattern(length)
        try contents.write(to: source)

        let written = try VaultBlob.seal(file: source, into: blob, key: key, aad: aad)
        #expect(written == UInt64(length))
        // Magic, prefix, and a tag for each chunk — at least one, even empty.
        let chunks = max(1, (length + VaultBlob.chunkSize - 1) / VaultBlob.chunkSize)
        #expect(try Data(contentsOf: blob).count == 4 + 7 + length + 16 * chunks)

        try VaultBlob.open(blob, to: output, key: key, aad: aad)
        #expect(try Data(contentsOf: output) == contents)
        #expect(try VaultBlob.readAll(blob, expected: UInt64(length), key: key, aad: aad) == contents)
    }

    @Test func aBlobOpensOnlyUnderItsOwnKeyAndEntry() throws {
        let directory = try scratch()
        defer { try? FileManager.default.removeItem(at: directory) }
        let source = directory.appending(path: "in")
        let blob = directory.appending(path: "x.blob")
        try pattern(5000).write(to: source)
        _ = try VaultBlob.seal(file: source, into: blob, key: key, aad: aad)

        #expect(throws: VaultBlob.BlobError.damaged) {
            try VaultBlob.readAll(blob, expected: 5000, key: SymmetricKey(size: .bits256), aad: aad)
        }
        #expect(throws: VaultBlob.BlobError.damaged) {
            try VaultBlob.readAll(blob, expected: 5000, key: key, aad: Data("another-entry".utf8))
        }
        // More in the blob than the entry says there should be.
        #expect(throws: VaultBlob.BlobError.damaged) {
            try VaultBlob.readAll(blob, expected: 4999, key: key, aad: aad)
        }
    }

    @Test func aBlobCutShortOrAlteredIsRefused() throws {
        let directory = try scratch()
        defer { try? FileManager.default.removeItem(at: directory) }
        let source = directory.appending(path: "in")
        let blob = directory.appending(path: "x.blob")
        let length = VaultBlob.chunkSize * 2 + 100
        try pattern(length).write(to: source)
        _ = try VaultBlob.seal(file: source, into: blob, key: key, aad: aad)
        let sealed = try Data(contentsOf: blob)
        let header = 4 + 7

        func refused(_ altered: Data, _ comment: Comment) throws {
            let copy = directory.appending(path: "\(UUID().uuidString).blob")
            try altered.write(to: copy)
            #expect(throws: VaultBlob.BlobError.damaged, comment) {
                try VaultBlob.readAll(copy, expected: UInt64(length), key: key, aad: aad)
            }
        }

        // Cut at a chunk boundary: every remaining chunk is intact, but the
        // one now last was not sealed as the last.
        try refused(sealed.prefix(header + VaultBlob.frameSize), "cut after the first chunk")
        try refused(sealed.prefix(header + VaultBlob.frameSize * 2), "cut after the second chunk")
        try refused(sealed.dropLast(1), "one byte short")
        try refused(sealed.prefix(header), "nothing but the header")
        try refused(Data("LTB1".utf8), "not even a whole header")

        // The first two chunks swapped.
        var swapped = sealed
        let first = header..<(header + VaultBlob.frameSize)
        let second = (header + VaultBlob.frameSize)..<(header + VaultBlob.frameSize * 2)
        swapped.replaceSubrange(first, with: sealed[second])
        swapped.replaceSubrange(second, with: sealed[first])
        try refused(swapped, "chunks reordered")

        var flipped = sealed
        flipped[header + 10] ^= 0x01
        try refused(flipped, "one bit changed")

        var wrongMagic = sealed
        wrongMagic[0] = 0x58
        try refused(wrongMagic, "not a blob")
    }

    @Test func aMissingBlobIsReportedAsDamage() throws {
        let nowhere = FileManager.default.temporaryDirectory.appending(path: "\(UUID().uuidString).blob")
        #expect(throws: VaultBlob.BlobError.damaged) {
            try VaultBlob.readAll(nowhere, expected: 1, key: key, aad: aad)
        }
    }

    @Test func aFolderComesBackOutAsItWentIn() throws {
        let directory = try scratch()
        defer { try? FileManager.default.removeItem(at: directory) }
        let fileManager = FileManager.default
        let source = directory.appending(path: "taxes")
        try fileManager.createDirectory(at: source.appending(path: "2025/empty"), withIntermediateDirectories: true)
        try Data("declaración 2025\n".utf8).write(to: source.appending(path: "return.txt"))
        try Data("42 euros".utf8).write(to: source.appending(path: "2025/receipt.txt"))
        try Data().write(to: source.appending(path: "2025/nothing.txt"))
        // Compresses well, so this one is deflated rather than stored.
        try Data(repeating: 0x41, count: 100_000).write(to: source.appending(path: "añadido.txt"))
        // A link is not followed, and not stored.
        try fileManager.createSymbolicLink(at: source.appending(path: "link"), withDestinationURL: directory)
        // The vault folder, were it inside, is left out.
        let vault = source.appending(path: "vault")
        try fileManager.createDirectory(at: vault, withIntermediateDirectories: true)
        try Data("meta".utf8).write(to: vault.appending(path: "vault.meta"))

        #expect(try VaultFolderArchive.size(of: source, skipping: vault) == UInt64(18 + 8 + 100_000))

        var archive = Data()
        try VaultFolderArchive.zip(source, skipping: vault) { archive.append($0) }
        #expect(archive.count < 20_000, "the repetitive file was deflated")

        let reader = try ZipReader(data: archive)
        #expect(Set(reader.entries.map(\.path)) == [
            "2025/", "2025/empty/", "2025/nothing.txt", "2025/receipt.txt", "añadido.txt", "return.txt",
        ])

        let output = directory.appending(path: "out")
        try fileManager.createDirectory(at: output, withIntermediateDirectories: true)
        try VaultFolderArchive.unzip(archive, into: output)
        #expect(try Data(contentsOf: output.appending(path: "return.txt")) == Data("declaración 2025\n".utf8))
        #expect(try Data(contentsOf: output.appending(path: "2025/receipt.txt")) == Data("42 euros".utf8))
        #expect(try Data(contentsOf: output.appending(path: "2025/nothing.txt")).isEmpty)
        #expect(try Data(contentsOf: output.appending(path: "añadido.txt")) == Data(repeating: 0x41, count: 100_000))
        var isDirectory: ObjCBool = false
        #expect(fileManager.fileExists(atPath: output.appending(path: "2025/empty").path(percentEncoded: false), isDirectory: &isDirectory))
        #expect(isDirectory.boolValue, "empty folders come back out too")
        #expect(!fileManager.fileExists(atPath: output.appending(path: "link").path(percentEncoded: false)))
        #expect(!fileManager.fileExists(atPath: output.appending(path: "vault").path(percentEncoded: false)))
    }

    @Test func randomDatesFallBeforeTheVaultCouldHaveExisted() {
        for _ in 0..<200 {
            let stamp = UInt64(VaultDates.randomDate().timeIntervalSince1970)
            #expect(stamp >= VaultDates.earliest && stamp < VaultDates.latest)
            #expect(!VaultDates.isReal(VaultDates.randomDate()))
        }
        #expect(VaultDates.isReal(.now))
    }
}
