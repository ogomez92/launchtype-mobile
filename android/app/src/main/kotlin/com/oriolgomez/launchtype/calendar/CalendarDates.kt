package com.oriolgomez.launchtype.calendar

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * Google Calendar mode (`%`): the parts with no I/O in them, ported from the
 * desktop's `calendar.rs` — reading the date the user types, and turning an
 * event into the sentence the list shows.
 */
object CalendarDates {
    /** How far ahead the list looks, counting today. */
    const val DAYS_AHEAD = 30L

    /** The hour every new event starts at: early enough that the calendar's
     * reminder arrives at the start of the day. */
    const val EVENT_HOUR = 8

    /**
     * Read a typed date. The year always leads; [dayFirst] says whether the
     * day comes before the month (the European order, `20150110` for 1
     * October) or after it (the US one, `20251001`). In the US order
     * `20260925` is a full date, `0925` (or `925`) a month and day of this
     * year, and `25` (or `5`) a day of this month; the European order swaps
     * the day and the month in the first two. Anything that is not all
     * digits, or names a day the calendar does not have, is null.
     */
    fun parseDate(input: String, today: LocalDate, dayFirst: Boolean): LocalDate? {
        val digits = input.trim()
        if (digits.isEmpty() || !digits.all { it in '0'..'9' }) {
            return null
        }
        fun number(from: Int, to: Int): Int? = digits.substring(from, to).toIntOrNull()
        val year: Int
        val first: Int
        val second: Int
        when (digits.length) {
            1, 2 -> {
                val day = number(0, digits.length) ?: return null
                return dateOrNull(today.year, today.monthValue, day)
            }
            3 -> {
                year = today.year
                first = number(0, 1) ?: return null
                second = number(1, 3) ?: return null
            }
            4 -> {
                year = today.year
                first = number(0, 2) ?: return null
                second = number(2, 4) ?: return null
            }
            8 -> {
                year = number(0, 4) ?: return null
                first = number(4, 6) ?: return null
                second = number(6, 8) ?: return null
            }
            else -> return null
        }
        return if (dayFirst) dateOrNull(year, second, first) else dateOrNull(year, first, second)
    }

    private fun dateOrNull(year: Int, month: Int, day: Int): LocalDate? = try {
        LocalDate.of(year, month, day)
    } catch (error: DateTimeException) {
        null
    }

    /** [date] written the way [parseDate] reads a full one. */
    fun digits(date: LocalDate, dayFirst: Boolean): String {
        val year = date.year.toString().padStart(4, '0')
        val month = date.monthValue.toString().padStart(2, '0')
        val day = date.dayOfMonth.toString().padStart(2, '0')
        return if (dayFirst) "$year$day$month" else "$year$month$day"
    }

    /** How to type a day, said out loud: what the short and full forms look
     * like in the order the user has chosen, using 25 September of this year. */
    fun dateHint(today: LocalDate, dayFirst: Boolean): String {
        val full = digits(LocalDate.of(today.year, 9, 25), dayFirst)
        val pair = if (dayFirst) "a day and month" else "a month and day"
        return "a day like 25, $pair like ${full.substring(4)}, or a full date like $full"
    }

    private fun weekdayName(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "Monday"
        DayOfWeek.TUESDAY -> "Tuesday"
        DayOfWeek.WEDNESDAY -> "Wednesday"
        DayOfWeek.THURSDAY -> "Thursday"
        DayOfWeek.FRIDAY -> "Friday"
        DayOfWeek.SATURDAY -> "Saturday"
        DayOfWeek.SUNDAY -> "Sunday"
    }

    private val MONTHS = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )

    /** A day the way it is said: "today", "tomorrow", or "Friday 25
     * September", with the year only when it is not this one. */
    fun dayLabel(date: LocalDate, today: LocalDate): String {
        if (date == today) {
            return "today"
        }
        if (date == today.plusDays(1)) {
            return "tomorrow"
        }
        val day = "${weekdayName(date.dayOfWeek)} ${date.dayOfMonth} ${MONTHS[date.monthValue - 1]}"
        return if (date.year == today.year) day else "$day ${date.year}"
    }

    /** One row of the list: the day first, since that is what the list is in
     * order of, then the time for events that have one, then the title. */
    fun eventLabel(event: CalendarEvent, today: LocalDate): String {
        val day = dayLabel(event.date, today)
        return when (val at = event.at) {
            null -> "$day, ${event.title}"
            else -> {
                val hour = at.hour.toString().padStart(2, '0')
                val minute = at.minute.toString().padStart(2, '0')
                "$day, $hour:$minute, ${event.title}"
            }
        }
    }
}

/**
 * One event as the calendar script reports it.
 *
 * [id] is the calendar's id. A repeating event's occurrences all share one,
 * so it is [startKey] — the instant the script said the event starts at,
 * exactly as it said it — that tells them apart and lets the script find
 * the right occurrence again to change it.
 */
data class CalendarEvent(
    val id: String,
    val startKey: String,
    val title: String,
    /** The start in local time; null for an all-day event. */
    val at: ZonedDateTime?,
    /** The day it falls on (for an all-day event, the day the script named). */
    val date: LocalDate,
) {
    val isAllDay: Boolean get() = at == null
}
