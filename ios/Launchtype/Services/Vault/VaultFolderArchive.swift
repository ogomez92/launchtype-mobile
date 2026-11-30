import Compression
import Foundation
import zlib

/// Zipping a folder into the vault and unzipping it back out.
///
/// The archive is an ordinary zip — deflated files, directories listed
/// explicitly so empty ones come back out too — which is what the desktop app
/// writes into a folder blob and reads out of one.
enum VaultFolderArchive {
    private enum Walked {
        case directory
        case file(size: UInt64)
    }

    /// One file or directory already written, for the central directory.
    private struct Record {
        var name: Data
        var isDirectory: Bool
        var method: UInt16
        var crc: UInt32
        var compressedSize: UInt32
        var size: UInt32
        var offset: UInt32
    }

    /// The bytes of every regular file under `root`, which is what a folder is
    /// checked against ``VaultBlob/maxBytes`` by before any of it is read.
    static func size(of root: URL, skipping skip: URL?) throws -> UInt64 {
        var total: UInt64 = 0
        try walk(root, relative: "", skipping: skip) { _, _, kind in
            if case .file(let size) = kind {
                total += size
            }
        }
        return total
    }

    /// Zip the contents of `root` (not `root` itself), handing the archive to
    /// `sink` piece by piece.
    static func zip(_ root: URL, skipping skip: URL?, sink: (Data) throws -> Void) throws {
        var records: [Record] = []
        var offset: UInt64 = 0
        func emit(_ data: Data) throws {
            try sink(data)
            offset += UInt64(data.count)
            // Zip64 is never needed: the blob is capped far below 4 GiB.
            guard offset < UInt64(UInt32.max) else {
                throw VaultBlob.BlobError.tooLarge
            }
        }
        try walk(root, relative: "", skipping: skip) { url, name, kind in
            var record: Record
            var body = Data()
            switch kind {
            case .directory:
                record = Record(
                    name: Data("\(name)/".utf8), isDirectory: true, method: 0,
                    crc: 0, compressedSize: 0, size: 0, offset: UInt32(offset)
                )
            case .file:
                let contents = try Data(contentsOf: url)
                guard contents.count < Int(UInt32.max) else {
                    throw VaultBlob.BlobError.tooLarge
                }
                let deflated = deflate(contents)
                body = deflated ?? contents
                record = Record(
                    name: Data(name.utf8), isDirectory: false, method: deflated == nil ? 0 : 8,
                    crc: checksum(contents), compressedSize: UInt32(body.count),
                    size: UInt32(contents.count), offset: UInt32(offset)
                )
            }
            try emit(localHeader(for: record))
            if !body.isEmpty {
                try emit(body)
            }
            records.append(record)
        }

        let directoryOffset = offset
        for record in records {
            try emit(directoryEntry(for: record))
        }
        let directorySize = offset - directoryOffset
        guard records.count < Int(UInt16.max) else {
            throw VaultBlob.BlobError.tooLarge
        }
        var end = Data()
        end.append(littleEndian: UInt32(0x0605_4B50))
        end.append(littleEndian: UInt16(0))
        end.append(littleEndian: UInt16(0))
        end.append(littleEndian: UInt16(records.count))
        end.append(littleEndian: UInt16(records.count))
        end.append(littleEndian: UInt32(directorySize))
        end.append(littleEndian: UInt32(directoryOffset))
        end.append(littleEndian: UInt16(0))
        try emit(end)
    }

    /// Unpack a folder archive into `destination`, which must exist.
    ///
    /// The archive was authenticated on its way out of the vault, so it is one
    /// this app (or the desktop one) wrote. Its names are still checked before
    /// they are joined onto `destination` — nothing absolute, nothing climbing
    /// out with `..` — because "we made it" is a promise about the past and
    /// the cost of checking is nothing.
    static func unzip(_ archive: Data, into destination: URL) throws {
        let reader: ZipReader
        do {
            reader = try ZipReader(data: archive)
        } catch {
            throw VaultBlob.BlobError.damaged
        }
        let fileManager = FileManager.default
        for entry in reader.entries {
            let parts = entry.path.split(separator: "/", omittingEmptySubsequences: true).map(String.init)
            guard !parts.isEmpty, !entry.path.hasPrefix("/"), !entry.path.contains("\\"),
                  !parts.contains(where: { $0 == ".." || $0 == "." }) else {
                throw VaultBlob.BlobError.damaged
            }
            let target = parts.reduce(destination) { $0.appending(path: $1) }
            if entry.isDirectory {
                try fileManager.createDirectory(at: target, withIntermediateDirectories: true)
                continue
            }
            try fileManager.createDirectory(
                at: target.deletingLastPathComponent(),
                withIntermediateDirectories: true
            )
            let contents: Data
            do {
                contents = try reader.contents(of: entry)
            } catch {
                throw VaultBlob.BlobError.damaged
            }
            try contents.write(to: target)
        }
    }

    // MARK: - Walking

    /// Depth-first over `directory`, sorted by name so the same folder always
    /// zips the same way. Links are not followed: a link pointing back up the
    /// tree would otherwise never end, and one pointing out of it would put
    /// files the user did not pick into the vault.
    private static func walk(
        _ directory: URL,
        relative: String,
        skipping skip: URL?,
        visit: (URL, String, Walked) throws -> Void
    ) throws {
        let keys: Set<URLResourceKey> = [.isSymbolicLinkKey, .isDirectoryKey, .isRegularFileKey, .fileSizeKey]
        let children = try FileManager.default
            .contentsOfDirectory(at: directory, includingPropertiesForKeys: Array(keys))
            .sorted { $0.lastPathComponent < $1.lastPathComponent }
        for child in children {
            let values = try child.resourceValues(forKeys: keys)
            if values.isSymbolicLink == true {
                continue
            }
            let name = relative.isEmpty ? child.lastPathComponent : "\(relative)/\(child.lastPathComponent)"
            if values.isDirectory == true {
                if let skip, sameDirectory(child, skip) {
                    continue
                }
                try visit(child, name, .directory)
                try walk(child, relative: name, skipping: skip, visit: visit)
            } else if values.isRegularFile == true {
                try visit(child, name, .file(size: UInt64(values.fileSize ?? 0)))
            }
        }
    }

    private static func sameDirectory(_ first: URL, _ second: URL) -> Bool {
        first.resolvingSymlinksInPath().standardizedFileURL.path(percentEncoded: false)
            == second.resolvingSymlinksInPath().standardizedFileURL.path(percentEncoded: false)
    }

    // MARK: - Zip records

    /// Version 2.0, made on Unix so the mode bits below are read as such.
    private static let versionNeeded: UInt16 = 20
    private static let versionMadeBy: UInt16 = 0x0314
    /// Names are UTF-8.
    private static let flags: UInt16 = 0x0800
    /// 1 January 1980, the earliest date the format has: the vault keeps no
    /// real dates on anything.
    private static let dosDate: UInt16 = 0x0021

    private static func localHeader(for record: Record) -> Data {
        var header = Data()
        header.append(littleEndian: UInt32(0x0403_4B50))
        header.append(littleEndian: versionNeeded)
        header.append(littleEndian: flags)
        header.append(littleEndian: record.method)
        header.append(littleEndian: UInt16(0))
        header.append(littleEndian: dosDate)
        header.append(littleEndian: record.crc)
        header.append(littleEndian: record.compressedSize)
        header.append(littleEndian: record.size)
        header.append(littleEndian: UInt16(record.name.count))
        header.append(littleEndian: UInt16(0))
        header.append(record.name)
        return header
    }

    private static func directoryEntry(for record: Record) -> Data {
        // Unix mode in the high half: a directory (0755) or a regular file
        // (0644); the low byte carries the DOS directory bit.
        let attributes: UInt32 = record.isDirectory ? (0o040755 << 16) | 0x10 : (0o100644 << 16)
        var entry = Data()
        entry.append(littleEndian: UInt32(0x0201_4B50))
        entry.append(littleEndian: versionMadeBy)
        entry.append(littleEndian: versionNeeded)
        entry.append(littleEndian: flags)
        entry.append(littleEndian: record.method)
        entry.append(littleEndian: UInt16(0))
        entry.append(littleEndian: dosDate)
        entry.append(littleEndian: record.crc)
        entry.append(littleEndian: record.compressedSize)
        entry.append(littleEndian: record.size)
        entry.append(littleEndian: UInt16(record.name.count))
        entry.append(littleEndian: UInt16(0))
        entry.append(littleEndian: UInt16(0))
        entry.append(littleEndian: UInt16(0))
        entry.append(littleEndian: UInt16(0))
        entry.append(littleEndian: attributes)
        entry.append(littleEndian: record.offset)
        entry.append(record.name)
        return entry
    }

    private static func checksum(_ data: Data) -> UInt32 {
        data.withUnsafeBytes { raw in
            UInt32(crc32(0, raw.bindMemory(to: UInt8.self).baseAddress, uInt(raw.count)))
        }
    }

    /// Raw deflate, or nil when the data does not get smaller (or is empty),
    /// in which case it is stored as it is.
    private static func deflate(_ data: Data) -> Data? {
        guard !data.isEmpty else {
            return nil
        }
        var output = Data(count: data.count)
        let written = output.withUnsafeMutableBytes { rawOutput in
            data.withUnsafeBytes { rawInput in
                guard let outputBase = rawOutput.bindMemory(to: UInt8.self).baseAddress,
                      let inputBase = rawInput.bindMemory(to: UInt8.self).baseAddress else {
                    return 0
                }
                return compression_encode_buffer(
                    outputBase, data.count,
                    inputBase, data.count,
                    nil, COMPRESSION_ZLIB
                )
            }
        }
        guard written > 0, written < data.count else {
            return nil
        }
        return output.prefix(written)
    }
}

private extension Data {
    mutating func append<T: FixedWidthInteger>(littleEndian value: T) {
        Swift.withUnsafeBytes(of: value.littleEndian) { append(contentsOf: $0) }
    }
}
