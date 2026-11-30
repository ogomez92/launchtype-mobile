import CryptoKit
import Foundation

/// The contents of a file or folder kept in the vault: `vault/<uuid>.blob`.
///
/// An entry file has to stay small — every one of them is decrypted on unlock
/// just to read its name — so a document's bytes live next to it in a blob of
/// their own, sealed under a random key that exists nowhere but inside that
/// entry's sealed payload.
///
/// # Format
///
/// The desktop app's, byte for byte. `LTB1`, a 7-byte random nonce prefix,
/// then the contents cut into 64 KiB chunks, each sealed with AES-256-GCM and
/// followed by its tag. The nonce of a chunk is the prefix, its big-endian
/// counter and a flag byte that is 1 on the last chunk only (the STREAM
/// construction), and the entry's uuid is the associated data of every chunk.
/// So:
///
/// - chunks cannot be reordered, dropped, or taken from another blob;
/// - cutting a blob short is caught, because whatever chunk ends up last was
///   not sealed as the last one;
/// - memory stays at one chunk however big the file is.
///
/// A folder is a zip of it, written straight into the cipher, so the zip never
/// exists in the clear on disk; on the way out it is decrypted into memory (it
/// is capped at ``maxBytes``) and unpacked from there.
enum VaultBlob {
    /// The most a blob may hold. A vault is a folder that gets copied and
    /// synced around; this stops a stray disk image from landing in it by
    /// accident, and it bounds the memory a folder takes on the way out.
    static let maxBytes: UInt64 = 200 * 1024 * 1024

    static let prefixLength = 7
    static let tagLength = 16
    /// Plaintext bytes per chunk.
    static let chunkSize = 64 * 1024
    /// One sealed chunk on disk: the ciphertext and its tag.
    static let frameSize = chunkSize + tagLength

    enum BlobError: Error, Equatable {
        /// A blob that is not one, or has been altered.
        case damaged
        case tooLarge
    }

    static func nonce(prefix: Data, counter: UInt32, last: Bool) throws -> AES.GCM.Nonce {
        var bytes = Data(prefix)
        withUnsafeBytes(of: counter.bigEndian) { bytes.append(contentsOf: $0) }
        bytes.append(last ? 1 : 0)
        guard let nonce = try? AES.GCM.Nonce(data: bytes) else {
            throw BlobError.damaged
        }
        return nonce
    }

    // MARK: - Whole-blob operations

    /// Seal a copy of the file at `source` into a new blob at `destination`,
    /// and return how many plaintext bytes went in.
    static func seal(file source: URL, into destination: URL, key: SymmetricKey, aad: Data) throws -> UInt64 {
        try write(to: destination, key: key, aad: aad) { blob in
            let input = try FileHandle(forReadingFrom: source)
            defer { try? input.close() }
            while let piece = try input.read(upToCount: chunkSize), !piece.isEmpty {
                try blob.write(piece)
            }
        }
    }

    /// Seal a zip of everything inside `root` into a new blob at
    /// `destination`, and return how many plaintext bytes the zip came to.
    static func seal(
        folder root: URL,
        skipping skip: URL?,
        into destination: URL,
        key: SymmetricKey,
        aad: Data
    ) throws -> UInt64 {
        try write(to: destination, key: key, aad: aad) { blob in
            try VaultFolderArchive.zip(root, skipping: skip) { piece in
                try blob.write(piece)
            }
        }
    }

    /// Make the blob file, fill it, and seal its last chunk. A blob that could
    /// not be finished is removed rather than left half-written.
    private static func write(
        to destination: URL,
        key: SymmetricKey,
        aad: Data,
        fill: (VaultBlobWriter) throws -> Void
    ) throws -> UInt64 {
        let fileManager = FileManager.default
        guard fileManager.createFile(
            atPath: destination.path(percentEncoded: false),
            contents: nil,
            attributes: [.protectionKey: FileProtectionType.complete]
        ) else {
            throw CocoaError(.fileWriteUnknown)
        }
        do {
            let output = try FileHandle(forWritingTo: destination)
            defer { try? output.close() }
            let blob = try VaultBlobWriter(output: output, key: key, aad: aad)
            try fill(blob)
            try blob.finish()
            try output.synchronize()
            return blob.bytesWritten
        } catch {
            try? fileManager.removeItem(at: destination)
            throw error
        }
    }

    /// Decrypt the blob at `source` to a new file at `destination`. Every
    /// byte written comes from a chunk whose tag has already checked out.
    static func open(_ source: URL, to destination: URL, key: SymmetricKey, aad: Data) throws {
        let reader = try VaultBlobReader(input: try handle(for: source), key: key, aad: aad)
        defer { reader.close() }
        guard FileManager.default.createFile(atPath: destination.path(percentEncoded: false), contents: nil) else {
            throw CocoaError(.fileWriteUnknown)
        }
        let output = try FileHandle(forWritingTo: destination)
        defer { try? output.close() }
        while let chunk = try reader.nextChunk() {
            try output.write(contentsOf: chunk)
        }
        try output.synchronize()
    }

    /// Decrypt a whole blob into memory, refusing anything bigger than
    /// `expected`.
    static func readAll(_ source: URL, expected: UInt64, key: SymmetricKey, aad: Data) throws -> Data {
        guard expected <= maxBytes else {
            throw BlobError.damaged
        }
        let reader = try VaultBlobReader(input: try handle(for: source), key: key, aad: aad)
        defer { reader.close() }
        var contents = Data(capacity: Int(expected))
        while let chunk = try reader.nextChunk() {
            guard UInt64(contents.count + chunk.count) <= expected else {
                throw BlobError.damaged
            }
            contents.append(chunk)
        }
        return contents
    }

    /// An entry whose blob is missing is as broken as one whose blob is
    /// altered, and is reported the same way.
    private static func handle(for source: URL) throws -> FileHandle {
        do {
            return try FileHandle(forReadingFrom: source)
        } catch let error as CocoaError where error.code == .fileReadNoSuchFile || error.code == .fileNoSuchFile {
            throw BlobError.damaged
        }
    }
}
