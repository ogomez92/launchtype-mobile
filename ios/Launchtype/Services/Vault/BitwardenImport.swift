import Foundation

/// Turning Bitwarden items into entries for the vault.
///
/// This is the pure half of the import: it takes items in the shape a
/// Bitwarden export holds them — see ``BitwardenExport`` for getting them out
/// of the file — and works out what would be added, without touching the
/// disk. That split is what lets the interesting decisions below be tested
/// without a real export lying around.
///
/// # One entry per thing worth copying
///
/// A vault entry is one name and one secret, and activating it copies the
/// secret. A Bitwarden item is several things at once, so each one that is
/// worth pasting somewhere becomes an entry of its own, named after the item
/// with what it is in brackets:
///
/// * a login's password, named after the item alone;
/// * its authenticator seed, with a "code" marker, stored as
///   ``VaultEntryKind/totp`` so activating it copies the current code rather
///   than the seed. Keeping it apart from the password is what lets the code
///   be pulled on its own when that is all a site is asking for;
/// * a card's number, security code, expiry and cardholder;
/// * each filled-in identity field, with the address lines joined into one;
/// * a secure note's text, named after the note alone;
/// * an SSH key's private and public halves;
/// * any item's notes, and its text and hidden custom fields, named after the
///   field.
///
/// Left behind: website addresses and login usernames, which are not secrets
/// and are already in the entry name; checkbox and linked custom fields, which
/// hold nothing to paste; passkeys, which only work inside a browser talking
/// to the site; and attachments, which a JSON or CSV export does not carry.
///
/// # Why the username ends up in the name
///
/// Two accounts on the same site are very common — a personal and a work
/// GitHub, say. Folding the username into the name ("GitHub (oriol)") is what
/// makes them tellable apart in a list that is often being read aloud rather
/// than looked at.
///
/// # Re-running the import
///
/// Importing twice must not double the vault, so anything whose name is
/// already taken is counted as skipped rather than added. Names are compared
/// case-insensitively, trimmed. This deliberately does not try to *update* an
/// existing entry — a password changed on this device would be silently
/// overwritten by a stale one from an old export, and quietly losing a secret
/// is the one outcome worth designing against.
enum BitwardenImport {
    /// Work out which entries `items` would add to a vault that already holds
    /// `existingNames`.
    ///
    /// `existingNames` is what the caller reads off the unlocked session;
    /// passing it in rather than taking the session keeps this testable and
    /// keeps the vault out of a function that does no I/O.
    static func plan(items: [BitwardenItem], existingNames: [String]) -> BitwardenImportPlan {
        // Names already taken, plus the ones this batch claims as it goes, so
        // two items that fold down to the same name do not both go in.
        var planner = Planner(taken: Set(existingNames.map(foldName)))

        for item in items where item.deletedDate == nil {
            let before = planner.outcomes
            let base: String
            switch item.itemType {
            case BitwardenItem.typeLogin:
                base = planner.login(item)
            case BitwardenItem.typeSecureNote:
                base = planner.secureNote(item)
            case BitwardenItem.typeCard:
                base = planner.card(item)
            case BitwardenItem.typeIdentity:
                base = planner.identity(item)
            case BitwardenItem.typeSSHKey:
                base = planner.sshKey(item)
            default:
                planner.plan.unsupported += 1
                continue
            }
            planner.extras(item, base: base)
            if planner.outcomes == before {
                planner.plan.empty += 1
            }
        }

        return planner.plan
    }

    /// The seed as it should be stored, or nil if no code can come of it.
    ///
    /// Bitwarden is forgiving about seeds: a bare or `steam://` seed with a
    /// stray `1`, `0` or punctuation mark in it still gives codes there,
    /// because its decoder skips anything outside the base32 alphabet.
    /// ``Totp/parse(_:)`` refuses such a seed outright, which is right for one
    /// typed in by hand but would turn a code that works in Bitwarden today
    /// into one that does not come across. So a seed the strict parse rejects
    /// is cleaned the way Bitwarden reads it and stored cleaned, which gives
    /// exactly the codes Bitwarden gives.
    static func readableSeed(_ seed: String) -> String? {
        if parses(seed) {
            return seed
        }
        if Totp.remainder(of: seed, afterScheme: "otpauth:") != nil {
            return nil
        }
        var prefix = ""
        var rest = seed
        if let afterSteam = Totp.remainder(of: seed, afterScheme: "steam://") {
            prefix = "steam://"
            rest = afterSteam
        }
        var kept = String.UnicodeScalarView()
        for scalar in rest.unicodeScalars {
            switch scalar {
            case "A"..."Z", "2"..."7":
                kept.append(scalar)
            case "a"..."z":
                kept.append(contentsOf: String(scalar).uppercased().unicodeScalars)
            default:
                break
            }
        }
        let cleaned = prefix + String(kept)
        return parses(cleaned) ? cleaned : nil
    }

    private static func parses(_ seed: String) -> Bool {
        (try? Totp.parse(seed)) != nil
    }

    /// The name an item becomes: its own, with the username in brackets when
    /// there is one to tell it apart by.
    fileprivate static func entryName(_ itemName: String, username: String?) -> String {
        let trimmed = itemName.trimmingCharacters(in: .whitespacesAndNewlines)
        let base = trimmed.isEmpty ? "Untitled" : trimmed
        // A username that only repeats the item name adds nothing to read out.
        guard let user = nonEmpty(username), !equalIgnoringASCIICase(user, base) else {
            return base
        }
        return "\(base) (\(user))"
    }

    /// `value` trimmed, or nil when that leaves nothing.
    fileprivate static func nonEmpty(_ value: String?) -> String? {
        guard let trimmed = value?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
            return nil
        }
        return trimmed
    }

    /// The non-blank values among `parts`, trimmed and joined, or nil when
    /// every one is blank.
    fileprivate static func joinPresent(_ parts: [String?], separator: String) -> String? {
        let present = parts.compactMap(nonEmpty)
        return present.isEmpty ? nil : present.joined(separator: separator)
    }

    fileprivate static func foldName(_ name: String) -> String {
        name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }

    /// Whether two strings are the same apart from the case of their ASCII
    /// letters — the comparison the desktop app makes, kept so that both apps
    /// name the same item the same way.
    private static func equalIgnoringASCIICase(_ lhs: String, _ rhs: String) -> Bool {
        func folded(_ byte: UInt8) -> UInt8 {
            (0x41...0x5a).contains(byte) ? byte + 0x20 : byte
        }
        return lhs.utf8.count == rhs.utf8.count
            && zip(lhs.utf8, rhs.utf8).allSatisfy { folded($0) == folded($1) }
    }

    /// The plan as it is being built, and the names it has claimed so far.
    private struct Planner {
        var plan = BitwardenImportPlan()
        var taken: Set<String>

        /// Everything an item can lead to, so the caller can tell an item that
        /// produced nothing at all.
        var outcomes: Int {
            plan.entries.count + plan.alreadyThere + plan.unreadableCodes.count
        }

        /// The password under the item's name, the seed beside it. Returns the
        /// name the item's other details hang off.
        mutating func login(_ item: BitwardenItem) -> String {
            let login = item.login ?? BitwardenLogin()
            let base = entryName(item.name, username: login.username)
            if let password = nonEmpty(login.password) {
                push(name: base, secret: password, kind: .password, category: .password)
            }
            if let seed = nonEmpty(login.totp) {
                // Refused here rather than at copy time: an entry that can
                // never produce a code is worse than being told now which item
                // to fix.
                if let readable = readableSeed(seed) {
                    push(name: "\(base) (code)", secret: readable, kind: .totp, category: .code)
                } else {
                    plan.unreadableCodes.append(base)
                }
            }
            return base
        }

        /// A note is its text, so it takes the plain name, and ``extras(_:base:)``
        /// does not add the same text a second time.
        mutating func secureNote(_ item: BitwardenItem) -> String {
            let base = entryName(item.name, username: nil)
            if let text = nonEmpty(item.notes) {
                push(name: base, secret: text, kind: .password, category: .other)
            }
            return base
        }

        mutating func card(_ item: BitwardenItem) -> String {
            let base = entryName(item.name, username: nil)
            let card = item.card ?? BitwardenCard()
            detail(base, "card number", card.number)
            detail(base, "security code", card.code)
            // Written the way it is printed on the card and typed into forms.
            let expiry: String?
            switch (nonEmpty(card.expMonth), nonEmpty(card.expYear)) {
            case let (month?, year?): expiry = "\(twoDigits(month))/\(year)"
            case let (month?, nil): expiry = twoDigits(month)
            case let (nil, year?): expiry = year
            case (nil, nil): expiry = nil
            }
            detail(base, "expiry", expiry)
            detail(base, "cardholder", card.cardholderName)
            return base
        }

        mutating func identity(_ item: BitwardenItem) -> String {
            let base = entryName(item.name, username: nil)
            let identity = item.identity ?? BitwardenIdentity()
            let fullName = joinPresent(
                [identity.title, identity.firstName, identity.middleName, identity.lastName],
                separator: " "
            )
            detail(base, "full name", fullName)
            // One entry for the whole address: it is pasted as a block far
            // more often than a line at a time, and seven entries for one
            // address would bury everything else in the list.
            let address = joinPresent(
                [
                    identity.address1, identity.address2, identity.address3, identity.city,
                    identity.state, identity.postalCode, identity.country
                ],
                separator: ", "
            )
            detail(base, "address", address)
            detail(base, "company", identity.company)
            detail(base, "email", identity.email)
            detail(base, "phone", identity.phone)
            detail(base, "username", identity.username)
            detail(base, "social security number", identity.ssn)
            detail(base, "passport number", identity.passportNumber)
            detail(base, "licence number", identity.licenseNumber)
            return base
        }

        mutating func sshKey(_ item: BitwardenItem) -> String {
            let base = entryName(item.name, username: nil)
            let key = item.sshKey ?? BitwardenSSHKey()
            detail(base, "private key", key.privateKey)
            detail(base, "public key", key.publicKey)
            return base
        }

        /// What any item can carry besides its own fields: notes and custom
        /// fields.
        mutating func extras(_ item: BitwardenItem, base: String) {
            if item.itemType != BitwardenItem.typeSecureNote {
                detail(base, "notes", item.notes)
            }
            for field in item.fields {
                guard field.fieldType == BitwardenField.typeText || field.fieldType == BitwardenField.typeHidden else {
                    continue
                }
                detail(base, nonEmpty(field.name) ?? "field", field.value)
            }
        }

        /// "{base} ({what})", if there is a value to put in it.
        private mutating func detail(_ base: String, _ what: String, _ value: String?) {
            guard let value = nonEmpty(value) else {
                return
            }
            push(name: "\(base) (\(what))", secret: value, kind: .password, category: .other)
        }

        private mutating func push(
            name: String,
            secret: String,
            kind: VaultEntryKind,
            category: BitwardenImportCategory
        ) {
            guard taken.insert(foldName(name)).inserted else {
                plan.alreadyThere += 1
                return
            }
            plan.entries.append(BitwardenPlannedEntry(name: name, secret: secret, kind: kind, category: category))
        }

        /// A month padded to the two digits a card prints it with.
        private func twoDigits(_ month: String) -> String {
            String(repeating: "0", count: max(2 - month.unicodeScalars.count, 0)) + month
        }
    }
}
