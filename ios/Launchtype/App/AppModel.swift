import Foundation
import UserNotifications

/// The root model: current mode, the query, and the per-keystroke pipeline —
/// exact shortcut match beats fuzzy search, sounds and VoiceOver announcements
/// mirror the desktop app.
///
/// The flows that belong to one mode live in extensions of their own: the
/// questions asked in the search field (`AppModel+Queries`), the vault
/// (`AppModel+Vault`), Google Calendar (`AppModel+Calendar`) and "Does it
/// work?" (`AppModel+Check`).
@MainActor
@Observable
final class AppModel {
    var mode: Mode = .commands
    var query = ""

    let settingsStore: SettingsStore
    let sounds: SoundPlayer
    let announcer = Announcer()
    let scheduler: NotificationScheduler
    let commandsStore: CommandsStore
    let snippetsStore: SnippetsStore
    let placeholdersStore: PlaceholdersStore
    let timerStore: TimerStore
    let alarmStore: AlarmStore
    let vault: VaultSession
    let notificationDelegate = NotificationDelegate()

    /// The presented sheet — an editor, one of the vault's password prompts,
    /// or the calendar's setup. Owned here rather than by the view because
    /// the model decides which is due.
    var editor: EditorSheet?

    /// What the system file picker is up for; nil when it is not up.
    var filePick: FilePick?

    /// A failure worth interrupting the user for.
    var alert: AppAlert?

    /// Questions being asked in the search field. While this is set the field
    /// takes an answer rather than searching.
    var pending: PendingQuery?

    /// Bumped when the field has been filled with something to type over — an
    /// event's present title or day — so the view selects all of it.
    var selectAllRequests = 0

    /// A vault entry waiting on the "this cannot be undone" confirmation.
    var pendingVaultDeletion: VaultEntry?

    /// The number of unopenable entry files found when setting up a vault
    /// over the top of them; non-nil while that warning is up.
    var vaultOrphanWarning: Int?

    /// A vault folder that has been read and checked, waiting on confirmation
    /// because writing it would replace the vault already on this device.
    var pendingVaultImport: VaultImport.Candidate?

    /// What a Bitwarden export would add, waiting on "add them now?".
    var bitwardenPlan: BitwardenImportPlan?

    /// A day typed for a calendar event that has already gone by, said out
    /// loud, waiting on "continue or re-enter".
    var pastDayWarning: String?

    /// The next month of the calendar, or where fetching it has got to.
    var calendar: CalendarState = .notSetUp

    /// What "Does it work?" has checked since the app started, newest first.
    var checks: [CheckRecord] = []

    /// True while a file or folder is being encrypted into the vault or
    /// decrypted out of it, which can take a moment.
    var vaultWorking = false

    // State that belongs to a flow in one of the extensions, kept here
    // because stored properties cannot live in an extension.

    /// A new file or folder entry whose form has been filled in, waiting for
    /// the sheet to close so the picker can come up.
    @ObservationIgnored var vaultFileDraft: VaultEntryDraft?
    /// The file or folder entry a destination is being picked for.
    @ObservationIgnored var vaultExportEntry: VaultEntry?
    /// A protected Bitwarden export waiting for its password.
    @ObservationIgnored var protectedExport: BitwardenProtectedExport?
    /// Items read out of a Bitwarden export, waiting for the password sheet
    /// to close before the confirmation can come up.
    @ObservationIgnored var bitwardenItems: [BitwardenItem]?
    /// The file picker to bring up once the sheet in front of it has closed.
    @ObservationIgnored var filePickAfterSheet: FilePick?
    /// A failure to report once the sheet in front of it has closed.
    @ObservationIgnored var alertAfterSheet: AppAlert?
    @ObservationIgnored var calendarTask: Task<Void, Never>?
    @ObservationIgnored var clipboardClearTask: Task<Void, Never>?

    /// Emoji results are capped like the desktop's EMOJI_LIMIT.
    private static let emojiLimit = 200

    /// How often the auto-lock sweep looks at the clock. The deadline is in
    /// minutes, so there is nothing to gain from waking more often.
    private static let lockCheckInterval = Duration.seconds(5)

    @ObservationIgnored private var announceTask: Task<Void, Never>?
    @ObservationIgnored private var lockTask: Task<Void, Never>?
    /// The text the model itself last put in the search field. The change
    /// that follows is not typing, and gets no sound or narration.
    @ObservationIgnored private var expectedQuery: String?

    /// `settings.json` as it stands now.
    var settings: AppSettings { settingsStore.settings }

    init() {
        DataBootstrap.run()
        settingsStore = SettingsStore()
        let settings = settingsStore.settings
        sounds = SoundPlayer(enabled: settings.enableSounds)
        scheduler = NotificationScheduler()
        commandsStore = CommandsStore(
            fileName: settings.commandsFile,
            sortByUses: settings.commandSortByUses
        )
        snippetsStore = SnippetsStore()
        placeholdersStore = PlaceholdersStore()
        commandsStore.placeholders = placeholdersStore.placeholders
        timerStore = TimerStore(sounds: sounds, announcer: announcer, scheduler: scheduler)
        alarmStore = AlarmStore(scheduler: scheduler)
        // Nothing is read or decrypted here: the vault is a locked door until
        // the user goes to `*` mode and gives it the master password.
        vault = VaultSession(lockAfterMinutes: settings.vaultLockMinutes)
        UNUserNotificationCenter.current().delegate = notificationDelegate
        notificationDelegate.onForegroundDelivery = { [weak self] identifier in
            self?.notificationArrivedInForeground(id: identifier)
        }
        startAutoLock()
        sounds.play(.logo)
    }

    /// The rows for the current mode and query. Computed so timer countdown
    /// ticks and store updates flow into the list through observation.
    var results: [ResultItem] {
        // Nothing filters while an answer is being typed: the text is the
        // answer, not a search.
        pending == nil ? buildResults().items : []
    }

    /// What the search field says it is for: the question being asked, or the
    /// mode's own prompt.
    var fieldPrompt: String {
        pending.map(prompt(for:)) ?? mode.fieldPrompt
    }

    /// The clock, the reserved names and the user's own variables, as of now.
    var variables: Variables {
        Variables.standard(placeholders: placeholdersStore.placeholders, now: .now)
    }

    // MARK: - Query pipeline

    /// Put text in the search field without it counting as typing.
    func setQuery(_ text: String) {
        guard query != text else {
            return
        }
        expectedQuery = text
        query = text
    }

    /// Wire this to `onChange(of: query)`. Handles trigger characters, plays
    /// the type/match cue, and schedules the results announcement.
    func queryChanged(from oldValue: String, to newValue: String) {
        let expected = expectedQuery
        expectedQuery = nil
        guard newValue != expected else {
            announceTask?.cancel()
            return
        }
        if pending != nil {
            // An answer may start with any character without switching modes,
            // and has a typing sound of its own so the two can be told apart.
            if !newValue.isEmpty {
                sounds.play(.typeQuery)
            }
            return
        }
        if oldValue.isEmpty, newValue.count == 1, let character = newValue.first,
           let target = Mode.forTrigger(character) {
            if target == mode {
                // Re-announce rather than switch; the char is still consumed.
                setQuery("")
                announcer.say(mode.announcement, high: true)
            } else {
                mode = target
            }
            return
        }
        guard oldValue != newValue, mode.searches else {
            return
        }
        let built = buildResults()
        if !newValue.isEmpty {
            sounds.play(built.exactShortcutHit ? .match : .type)
        }
        scheduleAnnouncement(for: built, immediate: built.exactShortcutHit)
    }

    /// Wire this to `onChange(of: mode)` — from the menu or a trigger char.
    func modeChanged() {
        // A question left unanswered belongs to the mode that asked it.
        pending = nil
        setQuery("")
        announceTask?.cancel()
        announcer.say(mode.announcement, high: true)
        switch mode {
        case .vault: enterVaultMode()
        case .calendar: enterCalendarMode()
        default: break
        }
    }

    // MARK: - Activation

    /// The Return key: answer the question being asked, check what was typed,
    /// or run the first result. Returns a URL for the caller to open.
    func submit() -> URL? {
        if pending != nil {
            return answerPending(query)
        }
        if mode == .check {
            runCheck(query)
            return nil
        }
        guard let first = results.first else {
            return nil
        }
        return activate(first)
    }

    /// Run a row. Returns a URL for the caller to open (commands mode);
    /// everything else completes here. Whatever was typed to find the row has
    /// done its job, so the field is emptied for the next thing.
    func activate(_ item: ResultItem) -> URL? {
        let url = run(item)
        if pending == nil {
            setQuery("")
        }
        return url
    }

    private func run(_ item: ResultItem) -> URL? {
        switch item.kind {
        case .command(let command, _):
            return launch(command)
        case .snippet(let snippet):
            copy(snippet)
        case .variable(let variable):
            // There is nothing to launch here: a variable is used by naming
            // it from a snippet or a command, so activating one edits it.
            editor = .editVariable(variable)
        case .emoji(let entry):
            Pasteboard.copy(entry.emoji)
            sounds.play(.copy)
            announcer.say("\(entry.name) copied", high: true)
        case .timer(let timer):
            if let active = timerStore.toggle(timer.id) {
                sounds.play(.match)
                let name = timer.isStopwatch ? "Stopwatch" : "Timer"
                announcer.say(active ? "\(name) started" : "\(name) stopped", high: true)
            }
        case .alarm(let alarm):
            if let enabled = alarmStore.toggle(alarm.id) {
                sounds.play(.match)
                announcer.say(enabled ? "Alarm on" : "Alarm off", high: true)
            }
        case .calendarEvent:
            // Activating an event reads it out again.
            announcer.say(item.label, high: true)
        case .calendarAction(let action):
            run(action)
        case .check(let record):
            runCheck(record.text)
        case .vaultEntry(let entry):
            copySecret(for: entry)
        case .vaultAction(let action):
            run(action)
        }
        return nil
    }

    // MARK: - Add, edit, delete

    /// The header button: add something to the current mode. The vault has to
    /// be open first, so a locked one asks for the master password instead and
    /// the user presses Add again afterwards. A calendar event is asked for in
    /// the search field rather than in a form.
    func add() {
        switch mode {
        case .vault where !vault.isUnlocked:
            enterVaultMode()
        case .calendar:
            startAddingEvent()
        default:
            editor = EditorSheet.newItem(for: mode)
        }
    }

    /// Edit the thing behind a row. A vault entry is decrypted here, which is
    /// the only reason this is not a pure function of the row.
    func edit(_ item: ResultItem) {
        switch item.kind {
        case .command(let command, _):
            editor = .editCommand(command)
        case .snippet(let snippet):
            editor = .editSnippet(snippet)
        case .variable(let variable):
            editor = .editVariable(variable)
        case .timer(let timer):
            editor = .editTimer(timer)
        case .alarm(let alarm):
            editor = .editAlarm(alarm)
        case .calendarEvent(let event):
            startEditingEvent(event)
        case .vaultEntry(let entry):
            guard vault.isUnlocked else {
                enterVaultMode()
                return
            }
            do {
                editor = .editVaultEntry(try vault.draft(id: entry.id))
            } catch {
                report(error)
            }
        case .emoji, .calendarAction, .check, .vaultAction:
            return
        }
    }

    /// Delete the thing behind a row. A vault entry is the only copy of
    /// whatever it holds, so it goes through a confirmation rather than
    /// straight to the disk.
    func delete(_ item: ResultItem) {
        switch item.kind {
        case .command(let command, _):
            commandsStore.delete(id: command.id)
        case .snippet(let snippet):
            snippetsStore.delete(snippet)
        case .variable(let variable):
            placeholdersStore.forget(variable.name)
            commandsStore.placeholders = placeholdersStore.placeholders
        case .timer(let timer):
            timerStore.delete(id: timer.id)
        case .alarm(let alarm):
            alarmStore.delete(id: alarm.id)
        case .vaultEntry(let entry):
            guard vault.isUnlocked else {
                enterVaultMode()
                return
            }
            pendingVaultDeletion = entry
            return
        case .emoji, .calendarEvent, .calendarAction, .check, .vaultAction:
            return
        }
        sounds.play(.hide)
        announcer.say("\(item.label) deleted", high: true)
    }

    func saveCommand(_ command: Command) {
        commandsStore.upsert(command)
        confirmSave()
    }

    func saveSnippet(shortcut: String, content: String, replacing original: Snippet?) {
        snippetsStore.save(shortcut: shortcut, content: content, replacing: original)
        confirmSave()
    }

    func saveVariable(name: String, text: String, replacing original: PlaceholderEntry?) {
        guard placeholdersStore.define(name, text: text, replacing: original?.name) else {
            sounds.play(.error)
            alert = AppAlert(title: "Substitution variables", message: "Could not save your variables.")
            return
        }
        commandsStore.placeholders = placeholdersStore.placeholders
        confirmSave()
    }

    func saveTimer(_ timer: TimerDef, isNew: Bool) {
        if isNew {
            timerStore.add(timer)
        } else {
            timerStore.update(timer)
        }
        confirmSave()
    }

    func saveAlarm(_ alarm: AlarmDef) {
        alarmStore.upsert(alarm)
        confirmSave()
    }

    private func confirmSave() {
        sounds.play(.match)
        announcer.say("Saved", high: true)
    }

    // MARK: - Sheets and the file picker

    /// Called when the presented sheet has closed. A second presentation —
    /// the file picker for a new file entry, the Bitwarden confirmation —
    /// waits for this, because one asked for while a sheet is still on its
    /// way out is dropped.
    func sheetDismissed() {
        if let pick = filePickAfterSheet {
            filePickAfterSheet = nil
            filePick = pick
        }
        if let failure = alertAfterSheet {
            alertAfterSheet = nil
            sounds.play(.error)
            alert = failure
        }
        if let items = bitwardenItems {
            bitwardenItems = nil
            planBitwardenImport(items)
        }
    }

    /// What the file picker came back with, routed by what it was up for.
    func filePicked(_ result: Result<URL, Error>, for pick: FilePick) {
        guard case .success(let url) = result else {
            // Cancelled: whatever was waiting on the choice is let go.
            vaultFileDraft = nil
            vaultExportEntry = nil
            return
        }
        switch pick {
        case .backup: importBackup(from: url)
        case .vaultFolder: importVault(from: url)
        case .bitwardenExport: importBitwardenExport(from: url)
        case .vaultFile, .vaultFolderContents: storeVaultFile(from: url)
        case .exportDestination: saveVaultCopy(into: url)
        }
    }

    /// Import a backup zip picked in the Files browser: validate, write into
    /// Documents, and reload every store so the new data is live at once —
    /// settings included, so a Google Calendar set up on the desktop is the
    /// one this device talks to from here on.
    func importBackup(from url: URL) {
        let scoped = url.startAccessingSecurityScopedResource()
        defer {
            if scoped {
                url.stopAccessingSecurityScopedResource()
            }
        }
        do {
            let summary = try DataArchive.importZip(at: url)
            DataBootstrap.syncNotificationSounds()
            settingsStore.reload()
            sounds.enabled = settings.enableSounds
            vault.lockAfterMinutes = settings.vaultLockMinutes
            commandsStore.reload(fileName: settings.commandsFile, sortByUses: settings.commandSortByUses)
            snippetsStore.reload()
            placeholdersStore.reload()
            commandsStore.placeholders = placeholdersStore.placeholders
            timerStore.reload()
            alarmStore.reload()
            // The backup may have brought its own vault with it, in which case
            // the key in memory belongs to a vault that is no longer there.
            vault.lock()
            // And its own calendar: what is on screen may belong to the old one.
            calendarTask?.cancel()
            calendar = .notSetUp
            if mode == .calendar {
                enterCalendarMode()
            }
            sounds.play(.match)
            announcer.say(summary.announcement, high: true)
        } catch {
            sounds.play(.hide)
            let message = error.localizedDescription
            announcer.say("Import failed. \(message)", high: true)
            alert = AppAlert(title: "Import failed", message: message)
        }
    }

    /// A failure the user has to be told about, with an alert.
    func report(_ error: Error, title: String = "Vault") {
        sounds.play(.error)
        let message = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        alert = AppAlert(title: title, message: message)
    }

    /// A failure that the sheet the user is looking at will show for itself —
    /// a mistyped master password, above all, which is not worth an alert when
    /// the field to try again in is right there.
    func reportQuietly(_ error: Error) {
        sounds.play(.error)
        let message = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
        announcer.say(message, high: true)
    }

    // MARK: - Background work

    /// Wipe the vault key once the vault has gone unused for long enough.
    ///
    /// This is what makes the timeout real rather than nominal: without it the
    /// key would sit in this process until someone happened to open the vault
    /// again. It locks silently — auto-locking happens while the user is off
    /// doing something else, and interrupting that to report a background
    /// event nobody asked about is worse than saying nothing.
    private func startAutoLock() {
        lockTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: Self.lockCheckInterval)
                guard let self else {
                    return
                }
                // Someone typing a secret into the editor is using the vault,
                // even though nothing has been saved yet: locking under them
                // would throw away what they had typed when they pressed Save.
                if vaultIsInUse {
                    vault.touch()
                } else {
                    vault.expire()
                }
            }
        }
    }

    /// Called when the app comes back to the foreground. Sleeping tasks do not
    /// run while the app is suspended, so the sweep above may have missed the
    /// deadline by hours; this applies the same rule the moment it can matter
    /// again.
    func sceneBecameActive() {
        if !vaultIsInUse {
            vault.expire()
        }
    }

    /// A timer or alarm notification arrived while the app was frontmost: the
    /// system banner is suppressed, so replay the cue and speak it ourselves.
    func notificationArrivedInForeground(id: String) {
        if let alarm = alarmStore.alarm(withId: id) {
            sounds.playAlert(named: alarm.sound, fallback: .alarm)
            let message = alarm.description.isEmpty ? alarm.title : "\(alarm.title): \(alarm.description)"
            announcer.say(message, high: true)
        }
        // Foreground timer fires are already handled by TimerStore's tick loop.
    }

    // MARK: - Building results

    private func buildResults() -> (items: [ResultItem], exactShortcutHit: Bool) {
        let search = query.lowercased()
        switch mode {
        case .commands:
            return commandResults(search: search)
        case .snippets:
            return snippetResults(search: search)
        case .variables:
            return variableResults(search: search)
        case .emoji:
            let entries = EmojiRanker.search(language: settings.emojiLanguage, query: search)
            // The row shows the name only — never the glyph, which a screen
            // reader would speak twice.
            let items = entries.prefix(Self.emojiLimit).map { entry in
                ResultItem(id: entry.emoji, label: entry.name, kind: .emoji(entry))
            }
            return (Array(items), false)
        case .timers:
            _ = timerStore.tickCount
            let timers = SearchScorer.fuzzySearch(search, timerStore.timers) { $0.title }
            let items = timers.map { timer in
                ResultItem(id: timer.id, label: timerStore.label(for: timer), kind: .timer(timer))
            }
            return (items, false)
        case .alarms:
            let alarms = SearchScorer.fuzzySearch(search, alarmStore.alarms) { $0.title }
            let items = alarms.map { alarm in
                ResultItem(id: alarm.id, label: alarm.label, kind: .alarm(alarm))
            }
            return (items, false)
        case .calendar:
            return (calendarResults(search: search), false)
        case .check:
            // Past checks. The field holds the next thing to check rather
            // than a search, so it does not filter them.
            let items = checks.map { record in
                ResultItem(id: "check-\(record.id)", label: record.label, kind: .check(record))
            }
            return (items, false)
        case .vault:
            return vaultResults(search: search)
        }
    }

    private func commandResults(search: String) -> (items: [ResultItem], exactShortcutHit: Bool) {
        let visible = commandsStore.visible
        if let hit = SearchScorer.exactShortcutMatch(search, visible, shortcut: { $0.command.shortcut }) {
            return ([commandItem(hit)], true)
        }
        let matched = SearchScorer.fuzzySearch(search, visible) { $0.command.name }
        return (matched.map(commandItem), false)
    }

    private func commandItem(_ visible: CommandsStore.VisibleCommand) -> ResultItem {
        let shortcut = visible.command.shortcut ?? ""
        let label = shortcut.isEmpty
            ? visible.command.name
            : "\(visible.command.name) (\(shortcut))"
        return ResultItem(id: visible.command.id, label: label, kind: .command(visible.command, visible.url))
    }

    private func snippetResults(search: String) -> (items: [ResultItem], exactShortcutHit: Bool) {
        let snippets = snippetsStore.snippets
        if let hit = SearchScorer.exactShortcutMatch(search, snippets, shortcut: { $0.shortcut }) {
            return ([snippetItem(hit)], true)
        }
        let matched = SearchScorer.fuzzySearch(search, snippets) { $0.searchKey }
        return (matched.map(snippetItem), false)
    }

    private func snippetItem(_ snippet: Snippet) -> ResultItem {
        ResultItem(
            id: snippet.id,
            label: "\(Self.collapsed(snippet.content)) (\(snippet.shortcut))",
            kind: .snippet(snippet)
        )
    }

    /// The user's own variables, searched the way snippets are: an exact name
    /// wins outright, otherwise fuzzy over "name text" so one can be found by
    /// what it says as well as by what it is called.
    private func variableResults(search: String) -> (items: [ResultItem], exactShortcutHit: Bool) {
        let entries = placeholdersStore.placeholders.entries
        func item(_ entry: PlaceholderEntry) -> ResultItem {
            ResultItem(
                id: "variable-\(entry.id)",
                label: "\(Self.collapsed(entry.text)) (\(entry.name))",
                kind: .variable(entry)
            )
        }
        if let hit = SearchScorer.exactShortcutMatch(search, entries, shortcut: { $0.name }) {
            return ([item(hit)], true)
        }
        let matched = SearchScorer.fuzzySearch(search, entries) { "\($0.name) \($0.text)" }
        return (matched.map(item), false)
    }

    /// Text on one line, for a row.
    private static func collapsed(_ text: String) -> String {
        text.replacing("\n", with: " ").trimmingCharacters(in: .whitespaces)
    }

    // MARK: - Announcements

    /// The desktop narration: the first result plus how many more there are.
    /// Debounced so fast typing does not queue a stack of stale speech; an
    /// exact shortcut hit speaks immediately because it is action-ready.
    private func scheduleAnnouncement(for built: (items: [ResultItem], exactShortcutHit: Bool), immediate: Bool) {
        announceTask?.cancel()
        guard !query.isEmpty else {
            return
        }
        let text: String
        if built.items.isEmpty {
            text = "no results"
        } else if built.items.count == 1 {
            text = built.items[0].label
        } else {
            let first = built.items[0].label
            text = "\(first), \(built.items.count) search results shown, use down arrow to access more results"
        }
        if immediate {
            announcer.say(text)
            return
        }
        announceTask = Task {
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled else {
                return
            }
            announcer.say(text)
        }
    }
}
