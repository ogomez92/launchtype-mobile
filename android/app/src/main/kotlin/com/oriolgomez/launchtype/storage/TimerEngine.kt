package com.oriolgomez.launchtype.storage

import com.oriolgomez.launchtype.model.TimerDef

/**
 * Timer engine: a pure port of the desktop `timers.rs`, countdowns and
 * stopwatches both, with the clock passed in (milliseconds since the epoch)
 * so the semantics are unit-testable. Definitions persist to `timers.json`;
 * live deadlines are in-memory only.
 */
class TimerEngine(timers: List<TimerDef>, now: Long) {
    var timers: List<TimerDef> = timers
        private set

    /** Timer id to next deadline. Absent means inactive. */
    private val nextFire = HashMap<String, Long>()

    /** When each running stopwatch was started, for the elapsed time its
     * label shows and its tick announces. */
    private val started = HashMap<String, Long>()

    init {
        // Repeating countdowns default to on whenever they are loaded.
        for (timer in timers) {
            if (timer.startsByItself) {
                nextFire[timer.id] = now + timer.periodMillis
            }
        }
    }

    val anyActive: Boolean get() = nextFire.isNotEmpty()

    fun isActive(timerId: String): Boolean = nextFire.containsKey(timerId)

    /** Run/toggle a timer. Returns the new active state, or null for an
     * unknown id. Non-repeating countdowns (re)start each run; repeating
     * ones and stopwatches switch on and off. */
    fun toggle(timerId: String, now: Long): Boolean? {
        val timer = timers.firstOrNull { it.id == timerId } ?: return null
        if (timer.isRepeating && isActive(timerId)) {
            nextFire.remove(timerId)
            started.remove(timerId)
            return false
        }
        if (timer.isStopwatch) {
            started[timerId] = now
        }
        nextFire[timerId] = now + timer.periodMillis
        return true
    }

    /** Add a definition. Repeating countdowns activate immediately, matching
     * how they come up on load. */
    fun add(timer: TimerDef, now: Long) {
        timers = timers + timer
        if (timer.startsByItself) {
            nextFire[timer.id] = now + timer.periodMillis
        }
    }

    /** Replace a definition by id, keeping its place. A timer that was
     * running restarts against the new period; a stopped one stays stopped;
     * a running stopwatch keeps counting from when it was started. */
    fun update(timer: TimerDef, now: Long) {
        val index = timers.indexOfFirst { it.id == timer.id }
        if (index < 0) {
            return
        }
        timers = timers.toMutableList().also { it[index] = timer }
        val wasRunning = nextFire.containsKey(timer.id)
        if (wasRunning) {
            nextFire[timer.id] = now + timer.periodMillis
        }
        if (wasRunning && timer.isStopwatch) {
            started.getOrPut(timer.id) { now }
        } else {
            started.remove(timer.id)
        }
    }

    fun remove(timerId: String) {
        timers = timers.filterNot { it.id == timerId }
        nextFire.remove(timerId)
        started.remove(timerId)
    }

    /** Milliseconds until the timer next fires, or null when inactive. */
    fun remainingMillis(timerId: String, now: Long): Long? {
        val deadline = nextFire[timerId] ?: return null
        return maxOf(0L, deadline - now)
    }

    /** Seconds left until the timer next fires, or null when inactive. */
    fun remainingSeconds(timerId: String, now: Long): Int? {
        val deadline = nextFire[timerId] ?: return null
        return maxOf(0L, Math.round((deadline - now) / 1000.0)).toInt()
    }

    /** Seconds since a running stopwatch was started, or null when it is
     * stopped (or is not a stopwatch). */
    fun elapsedSeconds(timerId: String, now: Long): Long? {
        val start = started[timerId] ?: return null
        return maxOf(0L, (now - start) / 1000L)
    }

    /** Timers whose deadline has passed. Repeating countdowns reschedule from
     * [now], one-shot ones deactivate. Stopwatches keep to their marks, so a
     * tick that comes a moment late does not push every later one back and
     * the time they announce stays on whole intervals. */
    fun due(now: Long): List<TimerDef> {
        val fired = ArrayList<TimerDef>()
        for (timer in timers) {
            val deadline = nextFire[timer.id] ?: continue
            if (now < deadline) {
                continue
            }
            fired.add(timer)
            when {
                timer.isStopwatch -> nextFire[timer.id] = nextMark(deadline, timer.periodMillis, now)
                timer.isRepeating -> nextFire[timer.id] = now + timer.periodMillis
                else -> nextFire.remove(timer.id)
            }
        }
        return fired
    }

    /** The desktop's "{title} - {descriptor} ({state})" list label. */
    fun itemLabel(timer: TimerDef, now: Long): String {
        if (timer.isStopwatch) {
            val elapsed = elapsedSeconds(timer.id, now)
            val state = if (elapsed != null) "running, ${formatRemaining(elapsed.toInt())} elapsed" else "stopped"
            val unit = when (timer.unit) {
                TimerDef.UNIT_HOUR -> "h"
                TimerDef.UNIT_MINUTE -> "min"
                else -> "sec"
            }
            return "${timer.title} - stopwatch, sounds every ${timer.every ?: 1} $unit ($state)"
        }
        val remaining = remainingSeconds(timer.id, now)
        val state = if (remaining != null) {
            val verb = if (timer.isRepeating) "until repeat" else "left"
            "running, ${formatRemaining(remaining)} $verb"
        } else {
            "stopped"
        }
        val descriptor = if (timer.isRepeating) {
            "every ${timer.minutes ?: 0} min, repeating"
        } else {
            "${timer.minutes ?: 0} min"
        }
        return "${timer.title} - $descriptor ($state)"
    }

    companion object {
        /** Render remaining seconds as `M:SS` (or `H:MM:SS` past an hour). */
        fun formatRemaining(seconds: Int): String {
            val hours = seconds / 3600
            val minutes = (seconds % 3600) / 60
            val secs = seconds % 60
            val paddedSecs = if (secs < 10) "0$secs" else "$secs"
            if (hours > 0) {
                val paddedMinutes = if (minutes < 10) "0$minutes" else "$minutes"
                return "$hours:$paddedMinutes:$paddedSecs"
            }
            return "$minutes:$paddedSecs"
        }

        /** The first interval mark after [now], counting from [deadline].
         * Marks missed altogether, by a device that was asleep, are skipped
         * rather than made up. */
        fun nextMark(deadline: Long, periodMillis: Long, now: Long): Long {
            val period = maxOf(periodMillis, 1L)
            val missed = (now - deadline) / period
            return deadline + period * (missed + 1)
        }

        /** Seconds in words for the screen reader, which makes a poor job of
         * `1:05:00`: "1 hour, 5 minutes". Parts that are zero are left out. */
        fun spokenDuration(seconds: Long): String {
            val hours = seconds / 3600
            val minutes = (seconds % 3600) / 60
            val secs = seconds % 60
            fun part(count: Long, one: String, many: String) = "$count ${if (count == 1L) one else many}"
            val parts = ArrayList<String>()
            if (hours > 0) parts.add(part(hours, "hour", "hours"))
            if (minutes > 0) parts.add(part(minutes, "minute", "minutes"))
            if (secs > 0 || parts.isEmpty()) parts.add(part(secs, "second", "seconds"))
            return parts.joinToString(", ")
        }

        /** What a stopwatch says each time it sounds: "talk: 5 minutes". */
        fun tickMessage(title: String, elapsedSeconds: Long): String {
            val time = spokenDuration(elapsedSeconds)
            return if (title.isEmpty()) time else "$title: $time"
        }
    }
}
