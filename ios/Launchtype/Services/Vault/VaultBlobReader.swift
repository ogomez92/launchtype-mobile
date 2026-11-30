import CryptoKit
import Foundation

/// Decrypts a blob chunk by chunk. Every chunk it hands out has had its tag
/// checked, and it reports the end only after the chunk sealed as the last
/// one, so a truncated blob is an error rather than a short file.
final class VaultBlobReader {
    private let input: FileHandle
    private let key: SymmetricKey
    private let aad: Data
    private let prefix: Data
    private var counter: UInt32 = 0
    /// The byte read past the end of the previous frame, proving it was not
    /// the last.
    private var carry: Data?
    private var done = false

    init(input: FileHandle, key: SymmetricKey, aad: Data) throws {
        self.input = input
        self.key = key
        self.aad = aad
        let headerLength = VaultFile.blobMagic.count + VaultBlob.prefixLength
        let header = try Self.readFull(input, count: headerLength)
        guard header.count == headerLength, header.prefix(VaultFile.blobMagic.count) == VaultFile.blobMagic else {
            try? input.close()
            throw VaultBlob.BlobError.damaged
        }
        prefix = Data(header.dropFirst(VaultFile.blobMagic.count))
    }

    func close() {
        try? input.close()
    }

    /// The next chunk of plaintext, or nil once the last one has been handed
    /// out.
    func nextChunk() throws -> Data? {
        guard !done else {
            return nil
        }
        // One byte more than a frame is asked for, to look past its end:
        // getting it is what says this frame is not the last.
        var frame = carry ?? Data()
        carry = nil
        frame.append(try Self.readFull(input, count: VaultBlob.frameSize + 1 - frame.count))
        let last = frame.count <= VaultBlob.frameSize
        if !last {
            carry = frame.suffix(1)
            frame.removeLast()
        }
        guard frame.count >= VaultBlob.tagLength else {
            throw VaultBlob.BlobError.damaged
        }
        let nonce = try VaultBlob.nonce(prefix: prefix, counter: counter, last: last)
        guard let box = try? AES.GCM.SealedBox(
            nonce: nonce,
            ciphertext: frame.dropLast(VaultBlob.tagLength),
            tag: frame.suffix(VaultBlob.tagLength)
        ), let plain = try? AES.GCM.open(box, using: key, authenticating: aad) else {
            throw VaultBlob.BlobError.damaged
        }
        guard counter < UInt32.max else {
            throw VaultBlob.BlobError.damaged
        }
        counter += 1
        done = last
        return plain
    }

    /// Read until `count` bytes are in hand or the file runs dry.
    private static func readFull(_ input: FileHandle, count: Int) throws -> Data {
        var filled = Data()
        while filled.count < count {
            guard let piece = try input.read(upToCount: count - filled.count), !piece.isEmpty else {
                break
            }
            filled.append(piece)
        }
        return filled
    }
}
