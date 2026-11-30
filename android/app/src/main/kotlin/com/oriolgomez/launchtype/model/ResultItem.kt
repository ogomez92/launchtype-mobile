package com.oriolgomez.launchtype.model

/**
 * One row of the results list, whatever the mode. The label is computed when
 * the list is built (timer rows need the live countdown), and the kind
 * carries what activating the row needs.
 */
data class ResultItem(
    val id: String,
    val label: String,
    val kind: Kind,
) {
    sealed interface Kind {
        /** A launchable command and the URL it opens. */
        data class Command(val command: com.oriolgomez.launchtype.model.Command, val url: String) : Kind
        data class Snippet(val snippet: com.oriolgomez.launchtype.model.Snippet) : Kind
        data class Emoji(val entry: EmojiEntry) : Kind
        data class Timer(val timer: TimerDef) : Kind
        data class Alarm(val alarm: AlarmDef) : Kind

        /** One entry of the encrypted vault. The secret is deliberately
         * absent: rows are rebuilt on every keystroke and read out loud, so
         * it is decrypted only when the row is activated. */
        data class VaultEntry(val entry: com.oriolgomez.launchtype.model.VaultEntry) : Kind

        /** A vault row that does something rather than holding a secret. */
        data class VaultAction(val action: com.oriolgomez.launchtype.model.VaultAction) : Kind

        /** One event on the user's Google Calendar, carried whole so Edit
         * can say what it is now and tell the calendar which one to change. */
        data class CalendarEvent(val event: com.oriolgomez.launchtype.calendar.CalendarEvent) : Kind

        /** A calendar row that does something: set up, reload, or say that
         * the list is still on its way. */
        data class CalendarAction(val action: com.oriolgomez.launchtype.model.CalendarAction) : Kind
    }

    /** Whether the row offers Edit. The emoji catalog is built in, and an
     * action row is an instruction rather than a thing. */
    val isEditable: Boolean
        get() = when (kind) {
            is Kind.Command, is Kind.Snippet, is Kind.Timer, is Kind.Alarm, is Kind.VaultEntry,
            is Kind.CalendarEvent -> true
            is Kind.Emoji, is Kind.VaultAction, is Kind.CalendarAction -> false
        }

    /** Whether the row offers Delete. A calendar event can be renamed and
     * moved from here, as on the desktop, but deleting one is left to the
     * calendar itself. */
    val isDeletable: Boolean
        get() = isEditable && kind !is Kind.CalendarEvent
}
