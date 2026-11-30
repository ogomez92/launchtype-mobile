package com.oriolgomez.launchtype.model

/**
 * What the presented sheet is showing. Emoji has no editor (the catalog is
 * built in), so emoji rows and emoji mode map to null.
 *
 * The vault's password prompts are sheets like the editors are, and live here
 * for the same reason: one presentation at a time, driven by one value.
 */
/** What the answers to [EditorSheet.Questions] go into. */
sealed interface QuestionTarget {
    data class Command(val command: com.oriolgomez.launchtype.model.Command) : QuestionTarget
    data class Snippet(val snippet: com.oriolgomez.launchtype.model.Snippet) : QuestionTarget
}

sealed class EditorSheet {
    data object NewCommand : EditorSheet()
    data class EditCommand(val command: Command) : EditorSheet()
    data object NewSnippet : EditorSheet()
    data class EditSnippet(val snippet: Snippet) : EditorSheet()
    data object NewTimer : EditorSheet()
    data class EditTimer(val timer: TimerDef) : EditorSheet()
    data object NewAlarm : EditorSheet()
    data class EditAlarm(val alarm: AlarmDef) : EditorSheet()
    data object NewVaultEntry : EditorSheet()

    /** Editing carries the decrypted entry: the sheet is the only place a
     * secret is ever shown. */
    data class EditVaultEntry(val draft: VaultEntryDraft) : EditorSheet()
    data object VaultUnlock : EditorSheet()
    data object VaultSetup : EditorSheet()
    data object VaultChangePassword : EditorSheet()

    /** The text a command's `{{query}}` or a snippet's unknown `{{name}}`
     * asks for before it can run or be copied, one field per question. */
    data class Questions(val title: String, val labels: List<String>, val target: QuestionTarget) : EditorSheet()

    /** Copy the calendar script and paste back the web app URL. */
    data object CalendarSetup : EditorSheet()
    data object NewCalendarEvent : EditorSheet()
    data class EditCalendarEvent(val event: com.oriolgomez.launchtype.calendar.CalendarEvent) : EditorSheet()

    companion object {
        /** The "add new" sheet the header button opens in this mode. The
         * vault's is only reachable once it is unlocked, which `AppModel.add`
         * sorts out before this is consulted. */
        fun newItem(mode: Mode): EditorSheet? = when (mode) {
            Mode.COMMANDS -> NewCommand
            Mode.SNIPPETS -> NewSnippet
            Mode.EMOJI -> null
            Mode.TIMERS -> NewTimer
            Mode.ALARMS -> NewAlarm
            Mode.VAULT -> NewVaultEntry
            Mode.CALENDAR -> NewCalendarEvent
        }
    }
}
