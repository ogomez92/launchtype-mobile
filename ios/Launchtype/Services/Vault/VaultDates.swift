import CryptoKit
import Foundation

/// Dates on the vault's files that say nothing about the entries inside them.
///
/// The entries are sealed, but their file dates are not: left alone, the
/// modified and created dates of each `*.enc` say when that entry was added
/// or last changed, and the accessed date says when it was last copied.
/// Anyone looking through the folder could pick out the newest or most used
/// entries without opening a single one.
///
/// So every file the vault writes gets one random date, used as its modified,
/// accessed and created date, and every file it reads has its accessed date
/// put back afterwards. A date is never part of the file's contents, so
/// nothing sealed or hashed is touched.
///
/// The dates fall between 1980 and 2005, as the desktop app's do: before the
/// vault could have existed, so a real date always stands out from a
/// scrambled one, and not before 1980, the earliest date FAT and exFAT drives
/// can hold.
///
/// Dating is best effort: a file whose dates cannot be set is left as it is,
/// never a reason to fail the save or the read that came before.
enum VaultDates {
    /// 1980-01-02 UTC: a day after FAT's earliest date, so no time zone turns
    /// it into 1979.
    static let earliest: UInt64 = 315_619_200

    /// 2006-01-01 UTC. Anything from here on is a real date.
    static let latest: UInt64 = 1_136_073_600

    /// After writing `url`: give it a new random date.
    static func stampWritten(_ url: URL) {
        scramble(url)
    }

    /// After reading `url`: put its accessed date back to its modified one,
    /// and scramble it if it still carries a real date (written before the
    /// vault scrambled dates, or copied in by something else).
    static func stampRead(_ url: URL) {
        let path = url.path(percentEncoded: false)
        guard let modified = (try? FileManager.default.attributesOfItem(atPath: path))?[.modificationDate]
            as? Date else {
            return
        }
        if isReal(modified) {
            scramble(url)
        } else {
            setTimes(path, to: modified)
        }
    }

    static func isReal(_ date: Date) -> Bool {
        date.timeIntervalSince1970 >= TimeInterval(latest)
    }

    static func randomDate() -> Date {
        let random = SymmetricKey(size: .bits128).withUnsafeBytes { $0.loadUnaligned(as: UInt64.self) }
        return Date(timeIntervalSince1970: TimeInterval(earliest + random % (latest - earliest)))
    }

    private static func scramble(_ url: URL) {
        let path = url.path(percentEncoded: false)
        let date = randomDate()
        try? FileManager.default.setAttributes(
            [.creationDate: date, .modificationDate: date],
            ofItemAtPath: path
        )
        setTimes(path, to: date)
    }

    /// Set both the accessed and the modified date, which `FileManager` alone
    /// cannot do: it has no attribute for the first.
    private static func setTimes(_ path: String, to date: Date) {
        let stamp = timeval(tv_sec: Int(date.timeIntervalSince1970), tv_usec: 0)
        var times = [stamp, stamp]
        _ = utimes(path, &times)
    }
}
