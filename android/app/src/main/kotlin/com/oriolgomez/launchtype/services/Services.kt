package com.oriolgomez.launchtype.services

import com.oriolgomez.launchtype.model.AlarmDef
import com.oriolgomez.launchtype.model.TimerDef

/**
 * Screen reader speech. High priority interrupts current speech: used for
 * mode switches, action confirmations, and timer/alarm fires; result
 * narration stays at default priority because it is already debounced.
 */
interface Announcer {
    fun say(text: String, high: Boolean = false)
}

/** The desktop app's sound cues. */
enum class Cue(val fileName: String) {
    LOGO("logo.wav"),
    SHOW("show.wav"),
    HIDE("hide.wav"),
    TYPE("type.wav"),
    MATCH("match.wav"),
    RUN("run.wav"),
    COPY("copy.wav"),
    TIMER("timer.wav"),
    /** Ships as flac, like the desktop's. */
    ALARM("alarm.flac"),
    /** Something was refused: a wrong master password, a vault file that
     * will not open. */
    ERROR("error.wav"),
}

interface SoundPlayer {
    var enabled: Boolean

    fun play(cue: Cue)

    /** A timer/alarm alert: the definition's own sound file when set,
     * otherwise the given cue. */
    fun playAlert(name: String?, fallback: Cue)
}

/** The system clipboard, with the extra care a vault secret deserves. */
interface Pasteboard {
    fun copy(text: String)

    /** Copy a vault secret, flagged as sensitive so the system keeps it out
     * of clipboard previews and sync. */
    fun copySecret(secret: String)

    /** Take the secret back off the clipboard, unless something else has
     * been copied in the meantime. */
    fun clearSecretIfStillPresent()
}

/**
 * Exact alarms for timers and alarms, so they ring with the app in the
 * background. Permission to post notifications is requested lazily, the
 * first time a timer starts or an alarm is enabled, never during launch,
 * where a surprise permission dialog would steal focus from the search field.
 */
interface NotificationScheduler {
    fun scheduleTimer(timer: TimerDef, remainingMillis: Long)
    fun cancelTimer(id: String)
    fun scheduleAlarm(alarm: AlarmDef)
    fun cancelAlarm(id: String)
}

/** Stand-ins for tests and for the parts of the app that run with no UI. */
object NoopAnnouncer : Announcer {
    override fun say(text: String, high: Boolean) = Unit
}

object NoopSoundPlayer : SoundPlayer {
    override var enabled: Boolean = false
    override fun play(cue: Cue) = Unit
    override fun playAlert(name: String?, fallback: Cue) = Unit
}

object NoopScheduler : NotificationScheduler {
    override fun scheduleTimer(timer: TimerDef, remainingMillis: Long) = Unit
    override fun cancelTimer(id: String) = Unit
    override fun scheduleAlarm(alarm: AlarmDef) = Unit
    override fun cancelAlarm(id: String) = Unit
}
