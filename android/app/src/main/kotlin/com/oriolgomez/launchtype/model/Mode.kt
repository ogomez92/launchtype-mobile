package com.oriolgomez.launchtype.model

/**
 * The launcher modes, in tab order. Each mirrors a desktop Launchtype
 * mode and keeps its trigger character: typing that character alone in an
 * empty search field switches mode, exactly like the desktop app.
 */
enum class Mode(
    /** The character that switches to this mode when typed into an empty
     * field. `.` returns to commands, matching the desktop app. */
    val triggerChar: Char,
    /** Tab label. */
    val title: String,
    /** The singular noun for one item of this mode, for "Add command"-style
     * button labels. */
    val itemName: String,
    /** What the screen reader announces on entering the mode: the desktop
     * phrases. */
    val announcement: String,
) {
    COMMANDS('.', "Commands", "command", "commands mode"),
    SNIPPETS('-', "Snippets", "snippet", "snippet mode"),
    EMOJI(':', "Emoji", "emoji", "emoji mode, type a description and press enter to copy"),
    TIMERS('[', "Timers", "timer", "timers mode"),
    ALARMS(']', "Alarms", "alarm", "alarms mode"),
    VAULT('*', "Vault", "vault entry", "encrypted vault mode"),
    CALENDAR('%', "Calendar", "event", "Google Calendar mode");

    companion object {
        fun forTrigger(character: Char): Mode? = entries.firstOrNull { it.triggerChar == character }
    }
}
