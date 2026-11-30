import Foundation

/// Bitwarden's CSV export: a header row naming the columns, then one row per
/// login or note. The organisation export swaps `folder` for `collections`;
/// neither is read, so both work.
enum BitwardenCSV {
    /// Read the items out of `text`, or nil if it is not Bitwarden's CSV.
    static func items(in text: String) -> [BitwardenItem]? {
        let rows = parse(text)
        guard let header = rows.first else {
            return nil
        }
        func column(_ name: String) -> Int? {
            header.firstIndex { $0.trimmingCharacters(in: .whitespacesAndNewlines) == name }
        }
        guard let name = column("name"), let kind = column("type") else {
            return nil
        }
        // Without these it is somebody else's CSV that happens to have a name
        // and a type column, and reading it as Bitwarden's would import
        // nonsense.
        let password = column("login_password")
        let totp = column("login_totp")
        guard password != nil || totp != nil else {
            return nil
        }
        let notes = column("notes")
        let fields = column("fields")
        let username = column("login_username")

        func cell(_ row: [String], _ index: Int?) -> String? {
            guard let index, row.indices.contains(index), !row[index].isEmpty else {
                return nil
            }
            return row[index]
        }

        return rows.dropFirst()
            .filter { row in row.contains { !$0.isEmpty } }
            .map { row in
                let itemType: UInt8
                switch cell(row, kind)?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
                case "login": itemType = BitwardenItem.typeLogin
                case "note": itemType = BitwardenItem.typeSecureNote
                // Counted by the planner as a kind it does not know.
                default: itemType = 0
                }
                var item = BitwardenItem(
                    name: row.indices.contains(name) ? row[name] : "",
                    itemType: itemType,
                    notes: cell(row, notes),
                    fields: cell(row, fields).map(customFields) ?? []
                )
                if itemType == BitwardenItem.typeLogin {
                    item.login = BitwardenLogin(
                        username: cell(row, username),
                        password: cell(row, password),
                        totp: cell(row, totp)
                    )
                }
                return item
            }
    }

    /// Custom fields in a CSV are packed into one cell as `name: value` lines.
    /// Split at the *last* `": "`, the way Bitwarden's own importer reads them
    /// back, and skip lines without one.
    static func customFields(_ cell: String) -> [BitwardenField] {
        // Bytes rather than characters throughout: Swift reads "\r\n" as one
        // character, which would hide the line break from a split on "\n".
        cell.utf8.split(separator: UInt8(ascii: "\n"), omittingEmptySubsequences: false).compactMap { rawLine in
            var line = Array(rawLine)
            if line.last == UInt8(ascii: "\r") {
                line.removeLast()
            }
            guard line.count >= 2 else {
                return nil
            }
            for start in stride(from: line.count - 2, through: 0, by: -1)
            where line[start] == UInt8(ascii: ":") && line[start + 1] == UInt8(ascii: " ") {
                // Cut either side of two ASCII bytes, so both halves are still
                // whole UTF-8.
                return BitwardenField(
                    name: String(decoding: line[..<start], as: UTF8.self),
                    value: String(decoding: line[(start + 2)...], as: UTF8.self),
                    fieldType: BitwardenField.typeText
                )
            }
            return nil
        }
    }

    /// RFC 4180: commas between cells, double quotes around any cell holding a
    /// comma, quote or line break, and a quote inside one written twice. Notes
    /// and fields routinely span lines, so a line-at-a-time split would not
    /// do.
    static func parse(_ text: String) -> [[String]] {
        var rows: [[String]] = []
        var row: [String] = []
        var cell = String.UnicodeScalarView()
        var quoted = false

        func finished(_ cell: inout String.UnicodeScalarView) -> String {
            defer {
                cell = String.UnicodeScalarView()
            }
            return String(cell)
        }

        // Scalars rather than characters, for the same "\r\n" reason as above.
        let scalars = Array(text.unicodeScalars)
        var index = 0
        while index < scalars.count {
            let scalar = scalars[index]
            let next = index + 1 < scalars.count ? scalars[index + 1] : nil
            index += 1

            if quoted {
                if scalar == "\"", next == "\"" {
                    cell.append(scalar)
                    index += 1
                } else if scalar == "\"" {
                    quoted = false
                } else {
                    cell.append(scalar)
                }
                continue
            }
            switch scalar {
            case "\"":
                quoted = true
            case ",":
                row.append(finished(&cell))
            case "\r" where next == "\n":
                // The "\n" that follows ends the row.
                break
            case "\n", "\r":
                row.append(finished(&cell))
                rows.append(row)
                row = []
            default:
                cell.append(scalar)
            }
        }
        if !cell.isEmpty || !row.isEmpty {
            row.append(finished(&cell))
            rows.append(row)
        }
        return rows
    }
}
