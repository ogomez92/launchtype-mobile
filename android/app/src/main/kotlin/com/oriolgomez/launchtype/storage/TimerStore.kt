package com.oriolgomez.launchtype.storage

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.oriolgomez.launchtype.model.TimerDef
import com.oriolgomez.launchtype.services.Announcer
import com.oriolgomez.launchtype.services.Cue
import com.oriolgomez.launchtype.services.NotificationScheduler
import com.oriolgomez.launchtype.services.SoundPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import java.io.File

/**
 * Timers: persistence, the live tick loop, and firing. Wraps [TimerEngine]
 * (the pure ported semantics) with `timers.json` persistence, sounds,
 * announcements, and exact-alarm scheduling for background firing.
 */
class TimerStore(
    documents: File,
    private val sounds: SoundPlayer,
    private val announcer: Announcer,
    private val scheduler: NotificationScheduler,
    private val scope: CoroutineScope,
    /** Whether the app is on screen. A timer that fires while it is not is
     * the notification's to announce, so the tick loop stays quiet then. */
    private val isForeground: () -> Boolean,
) {
    private val file = File(documents, "timers.json")
    private var engine: TimerEngine

    /** Bumped every second while a countdown runs, so timer row labels
     * rebuilt from computed results stay live. */
    var tickCount: Int by mutableIntStateOf(0)
        private set

    private var ticker: Job? = null

    init {
        val defs = AtomicJson.load(ListSerializer(TimerDef.serializer()), file, emptyList())
        engine = TimerEngine(defs, System.currentTimeMillis())
        // Repeating timers woke up active; cover their background firing too.
        for (timer in engine.timers) {
            if (engine.isActive(timer.id)) {
                scheduler.scheduleTimer(timer, timer.periodMillis)
            }
        }
        ensureTicking()
    }

    /** What a stopwatch tick that fired with the app off screen should say,
     * or null when that stopwatch is no longer running here (it was stopped,
     * deleted, or the process was restarted and lost its start time), in
     * which case the tick should neither show nor re-arm. */
    fun backgroundTickMessage(timerId: String): String? {
        val timer = engine.timers.firstOrNull { it.id == timerId } ?: return null
        if (!timer.isStopwatch) {
            return null
        }
        val elapsed = engine.elapsedSeconds(timerId, System.currentTimeMillis()) ?: return null
        // The tick loop may be frozen with the app in the background; keep
        // the engine's next mark in step with the alarm that just rang.
        engine.due(System.currentTimeMillis())
        return TimerEngine.tickMessage(timer.title, roundToMark(elapsed, timer))
    }

    /** Elapsed time said at a whole interval: a tick that rings a moment
     * late still announces "5 minutes", not "5 minutes, 1 second". */
    private fun roundToMark(elapsedSeconds: Long, timer: TimerDef): Long {
        val period = timer.periodMillis / 1000L
        if (period <= 0) {
            return elapsedSeconds
        }
        return Math.round(elapsedSeconds.toDouble() / period) * period
    }

    val timers: List<TimerDef> get() = engine.timers

    /** Whether the engine is counting this timer down right now. */
    fun isActive(timerId: String): Boolean = engine.isActive(timerId)

    /** Rebuild from disk, after a backup import replaced `timers.json`. All
     * pending alarms are rescheduled to match the new definitions. */
    fun reload() {
        for (timer in engine.timers) {
            scheduler.cancelTimer(timer.id)
        }
        val defs = AtomicJson.load(ListSerializer(TimerDef.serializer()), file, emptyList())
        engine = TimerEngine(defs, System.currentTimeMillis())
        for (timer in engine.timers) {
            if (engine.isActive(timer.id)) {
                scheduler.scheduleTimer(timer, timer.periodMillis)
            }
        }
        ensureTicking()
        tickCount += 1
    }

    fun label(timer: TimerDef): String = engine.itemLabel(timer, System.currentTimeMillis())

    fun add(timer: TimerDef) {
        engine.add(timer, System.currentTimeMillis())
        if (engine.isActive(timer.id)) {
            scheduler.scheduleTimer(timer, timer.periodMillis)
            ensureTicking()
        }
        save()
    }

    fun update(timer: TimerDef) {
        scheduler.cancelTimer(timer.id)
        engine.update(timer, System.currentTimeMillis())
        if (engine.isActive(timer.id)) {
            scheduler.scheduleTimer(timer, timer.periodMillis)
            ensureTicking()
        }
        save()
    }

    fun delete(id: String) {
        scheduler.cancelTimer(id)
        engine.remove(id)
        save()
    }

    /** Persist the definitions and poke [tickCount] so the computed results
     * list rebuilds: the engine itself is not observable. */
    private fun save() {
        AtomicJson.save(ListSerializer(TimerDef.serializer()), engine.timers, file)
        tickCount += 1
    }

    /** Toggle a timer and return its new active state. */
    fun toggle(timerId: String): Boolean? {
        val timer = engine.timers.firstOrNull { it.id == timerId } ?: return null
        val active = engine.toggle(timerId, System.currentTimeMillis()) ?: return null
        if (active) {
            scheduler.scheduleTimer(timer, timer.periodMillis)
            ensureTicking()
        } else {
            scheduler.cancelTimer(timerId)
        }
        tickCount += 1
        return active
    }

    private fun ensureTicking() {
        if (ticker != null || !engine.anyActive) {
            return
        }
        ticker = scope.launch {
            while (isActive && engine.anyActive) {
                delay(1_000)
                tick()
            }
            ticker = null
        }
    }

    private fun tick() {
        val now = System.currentTimeMillis()
        val fired = engine.due(now)
        for (timer in fired) {
            if (isForeground()) {
                sounds.playAlert(timer.sound, Cue.TIMER)
                val message = if (timer.isStopwatch) {
                    // Its title and how long it has been going, not its
                    // description, as on the desktop.
                    TimerEngine.tickMessage(timer.title, roundToMark(engine.elapsedSeconds(timer.id, now) ?: 0L, timer))
                } else if (timer.description.isEmpty()) {
                    timer.title
                } else {
                    "${timer.title}: ${timer.description}"
                }
                announcer.say(message, high = true)
            }
            if (!timer.isRepeating) {
                scheduler.cancelTimer(timer.id)
            }
        }
        tickCount += 1
    }
}
