import Foundation

/// The encrypted vault's flows: opening it, what activating each kind of
/// entry does, keeping files and folders, and importing from Bitwarden.
extension AppModel {
    /// Arriving in vault mode: open it, or set one up the first time.
    ///
    /// Cancelling the sheet leaves the mode showing its one row, so activating
    /// that row tries again rather than stranding the user.
    func enterVaultMode() {
        guard !vault.isUnlocked else {
            // Arriving counts as using it, so browsing does not run into the
            // idle timeout mid-search.
            vault.touch()
            return
        }
        if vault.isNew {
            // Through `run` rather than straight to the sheet, so setting up
            // over the top of unopenable entry files asks first here too.
            run(.create)
        } else {
            editor = .vaultUnlock
        }
    }

    /// Activate one of the rows that is an instruction rather than an entry.
    func run(_ action: VaultAction) {
        switch action {
        case .create:
            // Encrypted entries with no key file next to them cannot be opened
            // by any password, and a fresh vault would quietly bury them.
            let orphans = vault.orphanCount
            if orphans > 0 {
                vaultOrphanWarning = orphans
            } else {
                editor = .vaultSetup
            }
        case .unlock:
            editor = .vaultUnlock
        case .lock:
            vault.lock()
            sounds.play(.match)
            announcer.say("Vault locked", high: true)
        case .add:
            add()
        case .changePassword:
            editor = .vaultChangePassword
        case .importBitwarden:
            guard vault.isUnlocked else {
                enterVaultMode()
                return
            }
            filePick = .bitwardenExport
        }
    }

    /// Go ahead with a setup that will leave unopenable entry files behind.
    func confirmVaultSetup() {
        vaultOrphanWarning = nil
        editor = .vaultSetup
    }

    /// Open the vault. Returns whether it opened, so the sheet can stay up
    /// with the field ready when the password was wrong — the desktop leaves
    /// its row in place for the same reason.
    func unlockVault(password: String) async -> Bool {
        do {
            try await vault.unlock(password: password)
            sounds.play(.match)
            let count = vault.entries.count
            announcer.say(count == 1 ? "Vault unlocked, 1 entry" : "Vault unlocked, \(count) entries", high: true)
            return true
        } catch {
            reportQuietly(error)
            return false
        }
    }

    /// Create the vault and leave it unlocked.
    func createVault(password: String) async -> Bool {
        do {
            try await vault.create(password: password)
            sounds.play(.match)
            announcer.say("The vault is ready and unlocked.", high: true)
            return true
        } catch {
            report(error)
            return false
        }
    }

    /// Re-wrap the vault key under a new master password. Instant: the entries
    /// were never encrypted with the password itself.
    func changeVaultPassword(current: String, new: String) async -> Bool {
        do {
            try await vault.changePassword(current: current, new: new)
            sounds.play(.match)
            announcer.say("Master password changed", high: true)
            return true
        } catch {
            reportQuietly(error)
            return false
        }
    }

    /// Save an added or edited entry. A new file or folder entry has nothing
    /// to save yet: its contents are picked once the form has closed.
    func saveVaultEntry(_ draft: VaultEntryDraft) {
        if draft.kind.holdsFile {
            guard let id = draft.id else {
                vaultFileDraft = draft
                filePickAfterSheet = draft.kind == .folder ? .vaultFolderContents : .vaultFile
                return
            }
            finishVaultWrite(spoken: "Vault entry saved") {
                try vault.rename(id: id, name: draft.name, shortcut: draft.shortcut)
            }
            return
        }
        finishVaultWrite(spoken: draft.id == nil ? "Added to the vault" : "Vault entry saved") {
            try vault.save(
                id: draft.id,
                name: draft.name,
                shortcut: draft.shortcut,
                secret: draft.secret,
                kind: draft.kind
            )
        }
    }

    private func finishVaultWrite(spoken: String, _ write: () throws -> Void) {
        do {
            try write()
            vault.touch()
            sounds.play(.match)
            announcer.say(spoken, high: true)
        } catch {
            report(error)
        }
    }

    /// Delete the confirmed entry. There is no undo and no other copy.
    func confirmVaultDeletion() {
        guard let entry = pendingVaultDeletion else {
            return
        }
        pendingVaultDeletion = nil
        do {
            try vault.delete(id: entry.id)
            vault.touch()
            sounds.play(.hide)
            announcer.say("Deleted from the vault", high: true)
        } catch {
            report(error)
        }
    }

    /// Activating an entry: put what it holds on the clipboard — the secret,
    /// or the current code of an authenticator seed — or, for a file or a
    /// folder, ask where to save a copy.
    func copySecret(for entry: VaultEntry) {
        // The vault may have auto-locked with this very list still on screen,
        // so this asks for the password and carries on rather than reporting a
        // failure the user can do nothing useful with.
        guard vault.isUnlocked else {
            enterVaultMode()
            return
        }
        do {
            let draft = try vault.draft(id: entry.id)
            let secret: String
            let spoken: String
            switch draft.kind {
            case .file, .folder:
                // Never opened in place: the only unencrypted copy is the one
                // the user chooses to make.
                vaultExportEntry = entry
                filePick = .exportDestination
                announcer.say(
                    "Choose where to save the \(draft.kind == .folder ? "folder" : "file") \(entry.name)",
                    high: true
                )
                return
            case .password:
                secret = draft.secret
                spoken = "\(entry.name) copied"
            case .totp:
                let totp = try Totp.parse(draft.secret)
                let now = Date.now
                secret = totp.code(at: now)
                spoken = "\(entry.name), code \(Self.spelled(secret)), \(totp.secondsRemaining(at: now)) seconds left"
            }
            let seconds = settings.vaultClipboardSeconds
            Pasteboard.copySecret(secret, expiringAfter: seconds)
            scheduleClipboardClear(after: seconds)
            finishVaultUse()
            sounds.play(.copy)
            announcer.say(spoken, high: true)
        } catch {
            report(error)
        }
    }

    /// A code with its characters apart, so VoiceOver reads "1 2 3 4 5 6"
    /// rather than "one hundred and twenty-three thousand…".
    private static func spelled(_ code: String) -> String {
        code.map(String.init).joined(separator: " ")
    }

    /// After a secret has been handed over: push the idle deadline out, or
    /// lock at once when the vault is set to ask every time.
    private func finishVaultUse() {
        vault.touch()
        if vault.locksOnUse {
            vault.lock()
        }
    }

    /// Take the secret back off the clipboard once it has had long enough to
    /// be pasted, unless something else has been copied in the meantime.
    ///
    /// The pasteboard has already been told to expire the secret by itself, so
    /// this is the belt to that pair of braces — it is what clears the secret
    /// promptly while the app is still in the foreground, and it holds the
    /// same "only if it is still ours" rule by comparing the change count
    /// rather than reading the contents back.
    private func scheduleClipboardClear(after seconds: Int) {
        clipboardClearTask?.cancel()
        guard seconds > 0 else {
            return
        }
        let stamp = Pasteboard.changeCount
        clipboardClearTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(seconds))
            guard !Task.isCancelled, self != nil, Pasteboard.changeCount == stamp else {
                return
            }
            Pasteboard.clear()
        }
    }

    /// Whether something that needs the vault open is in front of the user,
    /// so the idle sweep must not lock it out from under them.
    var vaultIsInUse: Bool {
        if filePick == .vaultFile || filePick == .vaultFolderContents || filePick == .exportDestination
            || filePick == .bitwardenExport || bitwardenPlan != nil || vaultWorking {
            return true
        }
        switch editor {
        case .newVaultEntry, .editVaultEntry, .vaultChangePassword, .bitwardenPassword: return true
        default: return false
        }
    }

    // MARK: - Files and folders

    /// The file or folder picked for a new entry: encrypt a copy in.
    func storeVaultFile(from url: URL) {
        guard let draft = vaultFileDraft else {
            return
        }
        vaultFileDraft = nil
        guard vault.isUnlocked else {
            enterVaultMode()
            return
        }
        vaultWorking = true
        announcer.say("Encrypting \(url.lastPathComponent)", high: true)
        Task {
            defer { vaultWorking = false }
            do {
                if draft.kind == .folder {
                    try await vault.addFolder(name: draft.name, shortcut: draft.shortcut, source: url)
                } else {
                    try await vault.addFile(name: draft.name, shortcut: draft.shortcut, source: url)
                }
                vault.touch()
                sounds.play(.match)
                announcer.say("Added to the vault", high: true)
            } catch {
                report(error)
            }
        }
    }

    /// The folder picked to save a file or folder entry into: decrypt a copy
    /// there.
    func saveVaultCopy(into folder: URL) {
        guard let entry = vaultExportEntry else {
            return
        }
        vaultExportEntry = nil
        guard vault.isUnlocked else {
            enterVaultMode()
            return
        }
        vaultWorking = true
        Task {
            defer { vaultWorking = false }
            do {
                let saved = try await vault.export(id: entry.id, into: folder)
                finishVaultUse()
                sounds.play(.match)
                announcer.say("Saved to \(folder.lastPathComponent) as \(saved.lastPathComponent)", high: true)
            } catch {
                report(error)
            }
        }
    }

    // MARK: - Importing a desktop vault

    /// Import a vault folder picked in the Files browser — the `vault` folder
    /// from a desktop install, copied over as it is. Nothing is decrypted:
    /// the same master password opens it here.
    func importVault(from url: URL) {
        do {
            let candidate = try VaultImport.candidate(at: url)
            // Replacing the key file would leave any entries already on this
            // device unopenable, so that case is confirmed rather than done.
            if VaultImport.wouldReplaceExistingVault() {
                pendingVaultImport = candidate
                return
            }
            finishVaultImport(candidate)
        } catch {
            report(error)
        }
    }

    /// Go ahead with an import that replaces the vault on this device.
    func confirmVaultImport() {
        guard let candidate = pendingVaultImport else {
            return
        }
        pendingVaultImport = nil
        finishVaultImport(candidate)
    }

    /// Decline it, and throw away what was staged for it.
    func cancelVaultImport() {
        if let candidate = pendingVaultImport {
            VaultImport.discard(candidate)
        }
        pendingVaultImport = nil
    }

    private func finishVaultImport(_ candidate: VaultImport.Candidate) {
        do {
            let summary = try VaultImport.write(candidate)
            // Whatever was open belonged to the vault that has just been
            // replaced; the imported one needs its own password.
            vault.lock()
            mode = .vault
            sounds.play(.match)
            announcer.say(summary.announcement, high: true)
        } catch {
            VaultImport.discard(candidate)
            report(error)
        }
    }

    // MARK: - Importing from Bitwarden

    private static let bitwardenTitle = "Import a Bitwarden export"

    /// Read a Bitwarden export picked in the Files browser. A protected one
    /// asks for its password first.
    func importBitwardenExport(from url: URL) {
        guard vault.isUnlocked else {
            enterVaultMode()
            return
        }
        let scoped = url.startAccessingSecurityScopedResource()
        defer {
            if scoped {
                url.stopAccessingSecurityScopedResource()
            }
        }
        do {
            var data = try Data(contentsOf: url)
            defer { Zeroize.wipe(&data) }
            switch try BitwardenExport.read(data) {
            case .items(let items):
                planBitwardenImport(items)
            case .passwordProtected(let sealed):
                protectedExport = sealed
                editor = .bitwardenPassword
            }
        } catch {
            report(error, title: Self.bitwardenTitle)
        }
    }

    /// Open the protected export with `password`. Returns whether it opened,
    /// so the sheet can stay up for another try when the password was wrong.
    /// The key stretch runs off the main actor: it takes about a second.
    func unlockBitwardenExport(password: String) async -> Bool {
        guard let sealed = protectedExport else {
            return true
        }
        let outcome = await Task.detached(priority: .userInitiated) { () -> Result<[BitwardenItem], BitwardenExportError> in
            do throws(BitwardenExportError) {
                return .success(try sealed.unlock(password: password))
            } catch {
                return .failure(error)
            }
        }.value
        switch outcome {
        case .success(let items):
            protectedExport = nil
            // The confirmation comes up once this sheet has closed.
            bitwardenItems = items
            return true
        case .failure(.wrongPassword):
            reportQuietly(BitwardenExportError.wrongPassword)
            return false
        case .failure(let error):
            // Not something another password would fix: close the sheet and
            // say why.
            protectedExport = nil
            alertAfterSheet = AppAlert(
                title: Self.bitwardenTitle,
                message: error.errorDescription ?? "That export could not be read."
            )
            return true
        }
    }

    /// Work out what the items would add, and ask before adding any of it.
    func planBitwardenImport(_ items: [BitwardenItem]) {
        guard vault.isUnlocked else {
            enterVaultMode()
            return
        }
        let plan = BitwardenImport.plan(items: items, existingNames: vault.entries.map(\.name))
        guard !plan.isEmpty else {
            sounds.play(.error)
            alert = AppAlert(title: Self.bitwardenTitle, message: plan.nothingToImportText)
            return
        }
        bitwardenPlan = plan
    }

    /// Add everything the confirmed plan holds. Nothing already in the vault
    /// is changed: an entry whose name was taken never made it into the plan.
    func confirmBitwardenImport() {
        guard let plan = bitwardenPlan else {
            return
        }
        bitwardenPlan = nil
        guard vault.isUnlocked else {
            enterVaultMode()
            return
        }
        var added = 0
        var failed = 0
        for entry in plan.entries {
            do {
                try vault.save(id: nil, name: entry.name, shortcut: "", secret: entry.secret, kind: entry.kind)
                added += 1
            } catch {
                failed += 1
            }
        }
        vault.touch()
        sounds.play(.match)
        announcer.say(BitwardenImportPlan.resultAnnouncement(added: added, failed: failed), high: true)
    }

    // MARK: - The list

    /// The encrypted vault: a single row while locked, the entry names once
    /// open.
    ///
    /// Entry rows carry names and shortcuts only — never a secret. Searching
    /// behaves like every other mode (exact shortcut wins, then fuzzy), and
    /// the action rows are appended only when nothing is typed, so they never
    /// come between the user and the entry they are looking for.
    func vaultResults(search: String) -> (items: [ResultItem], exactShortcutHit: Bool) {
        guard vault.isUnlocked else {
            // Nothing to search until the key is in memory, so the typed text
            // is ignored rather than filtering the one row away.
            let action: VaultAction = vault.isNew ? .create : .unlock
            return ([vaultActionItem(action)], false)
        }
        let entries = vault.entries
        if let hit = SearchScorer.exactShortcutMatch(search, entries, shortcut: { $0.shortcut }) {
            return ([vaultItem(hit)], true)
        }
        var items = SearchScorer.fuzzySearch(search, entries) { $0.name }.map(vaultItem)
        if search.isEmpty {
            if entries.isEmpty {
                items.append(vaultActionItem(.add))
            }
            items.append(vaultActionItem(.lock))
            items.append(vaultActionItem(.changePassword))
            items.append(vaultActionItem(.importBitwarden))
        }
        return (items, false)
    }

    private func vaultItem(_ entry: VaultEntry) -> ResultItem {
        ResultItem(id: entry.id, label: entry.label, kind: .vaultEntry(entry))
    }

    private func vaultActionItem(_ action: VaultAction) -> ResultItem {
        ResultItem(id: "action-\(action.id)", label: action.label, kind: .vaultAction(action))
    }
}
