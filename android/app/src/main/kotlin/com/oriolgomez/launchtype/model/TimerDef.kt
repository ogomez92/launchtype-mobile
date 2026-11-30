package com.oriolgomez.launchtype.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * One entry of `timers.json`, schema-compatible with the desktop app.
 *
 * Two kinds share the file. A countdown (`"type": "timer"`, or no type at
 * all, as every entry was before stopwatches existed) has `minutes` and
 * `repeating`. A stopwatch (`"type": "stopwatch"`) has no end: it counts up
 * from when it is started and sounds every [every] [unit]s until stopped.
 * Each kind writes only its own fields, so a countdown saves exactly as it
 * always has and the desktop reads either back.
 */
@Serializable
data class TimerDef(
    val id: String = UUID.randomUUID().toString(),
    @SerialName("type") val kind: String = COUNTDOWN_TYPE,
    val title: String,
    val description: String = "",
    val minutes: Long? = null,
    val repeating: Boolean? = null,
    val every: Long? = null,
    val unit: String? = null,
    val sound: String? = null,
) {
    val isStopwatch: Boolean get() = kind == STOPWATCH_TYPE

    /** Whether firing schedules the next fire rather than stopping. A
     * stopwatch always does. */
    val isRepeating: Boolean get() = isStopwatch || repeating == true

    /** A repeating countdown comes up running, as on the desktop. A stopwatch
     * does not: one sounding away the moment the app starts would be noise. */
    val startsByItself: Boolean get() = !isStopwatch && repeating == true

    /** Time from starting (or firing) to the next fire, in milliseconds. */
    val periodMillis: Long
        get() = if (isStopwatch) {
            maxOf(every ?: 1L, 1L) * unitSeconds(unit) * 1_000L
        } else {
            (minutes ?: 0L) * 60_000L
        }

    /** Whether the entry has the fields its kind needs, which the desktop
     * insists on: a file with a broken entry does not load there at all. */
    val isWellFormed: Boolean
        get() = if (isStopwatch) {
            every != null && unit in UNITS
        } else {
            minutes != null
        }

    companion object {
        const val COUNTDOWN_TYPE = "timer"
        const val STOPWATCH_TYPE = "stopwatch"

        const val UNIT_SECOND = "second"
        const val UNIT_MINUTE = "minute"
        const val UNIT_HOUR = "hour"

        /** In the order the editor lists them. */
        val UNITS = listOf(UNIT_SECOND, UNIT_MINUTE, UNIT_HOUR)

        fun unitSeconds(unit: String?): Long = when (unit) {
            UNIT_HOUR -> 3_600L
            UNIT_MINUTE -> 60L
            else -> 1L
        }

        fun countdown(
            id: String = UUID.randomUUID().toString(),
            title: String,
            description: String = "",
            minutes: Long,
            repeating: Boolean = false,
            sound: String? = null,
        ) = TimerDef(
            id = id, kind = COUNTDOWN_TYPE, title = title, description = description,
            minutes = minutes, repeating = repeating, sound = sound,
        )

        fun stopwatch(
            id: String = UUID.randomUUID().toString(),
            title: String,
            description: String = "",
            every: Long,
            unit: String,
            sound: String? = null,
        ) = TimerDef(
            id = id, kind = STOPWATCH_TYPE, title = title, description = description,
            every = every, unit = unit, sound = sound,
        )
    }
}
