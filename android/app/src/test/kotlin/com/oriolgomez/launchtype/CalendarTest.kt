package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.calendar.CalendarDates
import com.oriolgomez.launchtype.calendar.CalendarEvent
import com.oriolgomez.launchtype.calendar.GoogleCalendarClient
import kotlinx.serialization.json.Json
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The desktop's `calendar.rs` and `google_calendar.rs` tests, ported. */
class CalendarTest {
    private fun date(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d)
    private val today = date(2026, 10, 14)
    private fun us(input: String) = CalendarDates.parseDate(input, today, dayFirst = false)
    private fun eu(input: String) = CalendarDates.parseDate(input, today, dayFirst = true)

    @Test
    fun eightDigitsAreAFullDate() {
        assertEquals(date(2027, 9, 25), us("20270925"))
        assertEquals(date(2025, 10, 1), us("20251001"))
        assertEquals(date(2015, 10, 1), eu("20150110"))
        assertEquals(date(2027, 9, 25), eu("20272509"))
    }

    @Test
    fun fourOrThreeDigitsAreMonthAndDayOfThisYear() {
        assertEquals(date(2026, 12, 25), us("1225"))
        assertEquals(date(2026, 9, 25), us("0925"))
        assertEquals(date(2026, 9, 25), us("925"))
        assertEquals(date(2026, 12, 25), eu("2512"))
        assertEquals(date(2026, 9, 1), eu("0109"))
        assertEquals(date(2026, 9, 1), eu("109"))
    }

    @Test
    fun oneOrTwoDigitsAreADayOfThisMonth() {
        assertEquals(date(2026, 10, 25), us("25"))
        assertEquals(date(2026, 10, 5), us("5"))
        assertEquals(date(2026, 10, 5), us(" 05 "))
        assertEquals(date(2026, 10, 25), eu("25"))
    }

    @Test
    fun daysTheCalendarDoesNotHaveAreRefused() {
        for (input in listOf("32", "0231", "1301", "0", "20270229")) {
            assertNull(us(input), input)
        }
        assertNull(eu("0925"))
        assertNull(eu("20260925"))
    }

    @Test
    fun anythingButThoseLengthsOfDigitsIsRefused() {
        for (input in listOf("", "25/09", "tomorrow", "260925", "12345")) {
            assertNull(us(input), input)
        }
    }

    @Test
    fun fullDatesAreWrittenBackInTheChosenOrder() {
        val day = date(2026, 9, 5)
        assertEquals("20260905", CalendarDates.digits(day, false))
        assertEquals("20260509", CalendarDates.digits(day, true))
        for (dayFirst in listOf(false, true)) {
            assertEquals(day, CalendarDates.parseDate(CalendarDates.digits(day, dayFirst), today, dayFirst))
        }
    }

    @Test
    fun theHintShowsTheChosenOrder() {
        assertEquals("a day like 25, a month and day like 0925, or a full date like 20260925", CalendarDates.dateHint(today, false))
        assertEquals("a day like 25, a day and month like 2509, or a full date like 20262509", CalendarDates.dateHint(today, true))
    }

    @Test
    fun nearDaysAreNamedAndFarOnesSpelledOut() {
        assertEquals("today", CalendarDates.dayLabel(today, today))
        assertEquals("tomorrow", CalendarDates.dayLabel(date(2026, 10, 15), today))
        assertEquals("Friday 23 October", CalendarDates.dayLabel(date(2026, 10, 23), today))
        assertEquals("Monday 4 January 2027", CalendarDates.dayLabel(date(2027, 1, 4), today))
    }

    @Test
    fun eventLabelsCarryTheTimeOnlyWhenThereIsOne() {
        val zone = ZoneId.of("Europe/Madrid")
        val at = ZonedDateTime.of(2026, 10, 23, 8, 0, 0, 0, zone)
        val timed = CalendarEvent("", "", "Dentist", at, at.toLocalDate())
        assertEquals("Friday 23 October, 08:00, Dentist", CalendarDates.eventLabel(timed, today))
        val allDay = CalendarEvent("", "", "Holiday", null, date(2026, 10, 15))
        assertEquals("tomorrow, Holiday", CalendarDates.eventLabel(allDay, today))
    }

    @Test
    fun eventsAreReadAsTimedOrAllDay() {
        val zone = ZoneOffset.UTC
        val timed = GoogleCalendarClient.parseEvent(
            Json.parseToJsonElement("""{"id": "abc", "title": "Dentist", "start": "2026-10-23T06:00:00.000Z"}"""),
            zone,
        )!!
        assertEquals("Dentist", timed.title)
        assertEquals("abc", timed.id)
        assertEquals("2026-10-23T06:00:00.000Z", timed.startKey)
        assertEquals(ZonedDateTime.of(2026, 10, 23, 6, 0, 0, 0, zone).toInstant(), timed.at!!.toInstant())

        val allDay = GoogleCalendarClient.parseEvent(
            Json.parseToJsonElement("""{"id": "def", "title": "Holiday", "start": "2026-10-14T22:00:00.000Z", "date": "2026-10-15"}"""),
            zone,
        )!!
        assertTrue(allDay.isAllDay)
        assertEquals(date(2026, 10, 15), allDay.date)

        assertNull(GoogleCalendarClient.parseEvent(Json.parseToJsonElement("""{"id": "x", "title": "No time"}"""), zone))
    }

    @Test
    fun theScriptCarriesTheToken() {
        val script = GoogleCalendarClient.script("const TOKEN = '__TOKEN__';", "s3cret")
        assertEquals("const TOKEN = 's3cret';", script)
    }
}
