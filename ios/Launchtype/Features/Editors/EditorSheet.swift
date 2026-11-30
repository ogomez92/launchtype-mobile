import Foundation

/// What the presented sheet is showing. Emoji has no editor — the catalog is
/// built in — so emoji rows and emoji mode map to nil.
///
/// The vault's password prompts and the calendar's setup are sheets like the
/// editors are, and live here for the same reason: one presentation at a
/// time, driven by one value.
enum EditorSheet: Identifiable {
    case newCommand
    case editCommand(Command)
    case newSnippet
    case editSnippet(Snippet)
    case newVariable
    case editVariable(PlaceholderEntry)
    case newTimer
    case editTimer(TimerDef)
    case newAlarm
    case editAlarm(AlarmDef)
    case newVaultEntry
    /// Editing carries the decrypted entry: the sheet is the only place a
    /// secret is ever shown.
    case editVaultEntry(VaultEntryDraft)
    case vaultUnlock
    case vaultSetup
    case vaultChangePassword
    /// The password a protected Bitwarden export was made with.
    case bitwardenPassword
    /// Deploying the calendar script: the script itself, and the web app URL
    /// stored now, if any.
    case calendarSetup(script: String, token: String, currentURL: String)

    var id: String {
        switch self {
        case .newCommand: "new-command"
        case .editCommand(let command): "command-\(command.id)"
        case .newSnippet: "new-snippet"
        case .editSnippet(let snippet): "snippet-\(snippet.id)"
        case .newVariable: "new-variable"
        case .editVariable(let variable): "variable-\(variable.id)"
        case .newTimer: "new-timer"
        case .editTimer(let timer): "timer-\(timer.id)"
        case .newAlarm: "new-alarm"
        case .editAlarm(let alarm): "alarm-\(alarm.id)"
        case .newVaultEntry: "new-vault-entry"
        case .editVaultEntry(let draft): "vault-entry-\(draft.id ?? "")"
        case .vaultUnlock: "vault-unlock"
        case .vaultSetup: "vault-setup"
        case .vaultChangePassword: "vault-password"
        case .bitwardenPassword: "bitwarden-password"
        case .calendarSetup: "calendar-setup"
        }
    }

    /// The "add new" sheet the header button opens in this mode, for the
    /// modes where adding is a form. The vault's is only reachable once it is
    /// unlocked, and the calendar asks its questions in the search field;
    /// ``AppModel/add()`` sorts both out before this is consulted.
    static func newItem(for mode: Mode) -> EditorSheet? {
        switch mode {
        case .commands: .newCommand
        case .snippets: .newSnippet
        case .variables: .newVariable
        case .timers: .newTimer
        case .alarms: .newAlarm
        case .vault: .newVaultEntry
        case .emoji, .calendar, .check: nil
        }
    }
}
