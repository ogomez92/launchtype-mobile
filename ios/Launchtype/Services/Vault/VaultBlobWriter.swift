import CryptoKit
import Foundation

/// Encrypts everything written to it into a blob file. Nothing is complete
/// until ``finish()`` seals the last chunk: a writer abandoned without it
/// leaves a blob that will never open, which is the point.
final class VaultBlobWriter {
    private let output: FileHandle
    private let key: SymmetricKey
    private let aad: Data
    private let prefix: Data
    private var counter: UInt32 = 0
    /// Plaintext waiting to be sealed.
    private var chunk = Data()

    /// Plaintext bytes written so far.
    private(set) var bytesWritten: UInt64 = 0

    init(output: FileHandle, key: SymmetricKey, aad: Data) throws {
        self.output = output
        self.key = key
        self.aad = aad
        prefix = SymmetricKey(size: SymmetricKeySize(bitCount: VaultBlob.prefixLength * 8))
            .withUnsafeBytes { Data($0) }
        chunk.reserveCapacity(VaultBlob.chunkSize)
        try output.write(contentsOf: VaultFile.blobMagic)
        try output.write(contentsOf: prefix)
    }

    func write(_ data: Data) throws {
        guard bytesWritten + UInt64(data.count) <= VaultBlob.maxBytes else {
            throw VaultBlob.BlobError.tooLarge
        }
        var rest = data[...]
        while !rest.isEmpty {
            // A full chunk is only sealed once more data turns up, because
            // until then it might be the last one.
            if chunk.count == VaultBlob.chunkSize {
                try sealChunk(last: false)
            }
            let take = min(VaultBlob.chunkSize - chunk.count, rest.count)
            chunk.append(rest.prefix(take))
            rest = rest.dropFirst(take)
        }
        bytesWritten += UInt64(data.count)
    }

    /// Seal the last chunk (empty, if nothing was ever written).
    func finish() throws {
        try sealChunk(last: true)
    }

    private func sealChunk(last: Bool) throws {
        let nonce = try VaultBlob.nonce(prefix: prefix, counter: counter, last: last)
        let sealed = try AES.GCM.seal(chunk, using: key, nonce: nonce, authenticating: aad)
        try output.write(contentsOf: sealed.ciphertext)
        try output.write(contentsOf: sealed.tag)
        Zeroize.wipe(&chunk)
        chunk.removeAll(keepingCapacity: true)
        guard counter < UInt32.max else {
            throw VaultBlob.BlobError.tooLarge
        }
        counter += 1
    }
}
