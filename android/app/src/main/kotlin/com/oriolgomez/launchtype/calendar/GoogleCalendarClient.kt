package com.oriolgomez.launchtype.calendar

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * Google Calendar client for `%` mode, ported from the desktop's
 * `google_calendar.rs`. It talks to the Apps Script the user deployed as a
 * web app (the very one the desktop set up: the URL and secret travel in
 * `settings.json`), not to Google's Calendar API: the script runs as the
 * user, so there is no Cloud project, OAuth client or token refresh to look
 * after.
 *
 * Apps Script answers a POST with a redirect to the response body, which has
 * to be fetched with a GET; that hop is made here by hand rather than left to
 * [HttpURLConnection], whose handling of a redirected POST varies.
 *
 * Every call blocks: run them off the main thread.
 */
class GoogleCalendarClient(
    private val url: String,
    private val token: String,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    class CalendarException(
        message: String,
        /** The script turned the secret down, so the stored one is no use. */
        val unauthorized: Boolean = false,
    ) : Exception(message)

    /** The events from the start of today to [CalendarDates.DAYS_AHEAD] days
     * later, soonest first, all-day events ahead of the timed ones on their
     * day. */
    fun upcoming(today: LocalDate = LocalDate.now(zone)): List<CalendarEvent> {
        val from = today.atStartOfDay(zone)
        val to = today.plusDays(CalendarDates.DAYS_AHEAD).atStartOfDay(zone)
        val body = call(
            buildJsonObject {
                put("action", "list")
                put("from", from.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
                put("to", to.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            },
        )
        val events = (body["events"] as? JsonArray)?.mapNotNull { parseEvent(it, zone) } ?: emptyList()
        return events.sortedWith(compareBy<CalendarEvent> { it.date }.thenBy { it.at?.toInstant() })
    }

    /** Put [title] on the calendar at [CalendarDates.EVENT_HOUR] on [date],
     * local time. */
    fun add(title: String, date: LocalDate) {
        val start = date.atTime(CalendarDates.EVENT_HOUR, 0).atZone(zone)
        call(
            buildJsonObject {
                put("action", "add")
                put("title", title)
                put("start", start.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            },
        )
    }

    /** Rename [event] and move it to [date]. A timed event keeps its time of
     * day and its length; an all-day one stays all-day. */
    fun update(event: CalendarEvent, title: String, date: LocalDate) {
        call(
            buildJsonObject {
                put("action", "update")
                put("id", event.id)
                put("at", event.startKey)
                put("title", title)
                val at = event.at
                if (at == null) {
                    put("date", date.toString())
                } else {
                    val start = date.atTime(at.toLocalTime() ?: LocalTime.MIDNIGHT).atZone(zone)
                    put("start", start.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
                }
            },
        )
    }

    /** Send one request to the script and hand back its JSON answer. */
    private fun call(request: JsonObject): JsonObject {
        val withToken = JsonObject(request + ("token" to JsonPrimitive(token)))
        val text = try {
            post(url.trim(), withToken.toString())
        } catch (error: CalendarException) {
            throw error
        } catch (error: IOException) {
            throw CalendarException("Network error: ${error.message ?: error.javaClass.simpleName}")
        } catch (error: IllegalArgumentException) {
            throw CalendarException("Network error: ${error.message ?: "bad URL"}")
        }
        // A deployment that is not open to "Anyone" answers with Google's
        // sign-in page rather than an error status, so anything that is not
        // JSON lands here.
        val body = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (error: Exception) {
            null
        } ?: throw CalendarException(
            "The calendar script did not answer. Check it is deployed as a web app that executes as you and that anyone can access.",
        )
        when (val error = (body["error"] as? JsonPrimitive)?.contentOrNull) {
            null -> return body
            "unauthorized" -> throw CalendarException(
                "The calendar script refused the secret. Set Google Calendar up again.",
                unauthorized = true,
            )
            "not found" -> throw CalendarException(
                "That event is no longer on the calendar. It may have been moved or deleted.",
            )
            else -> throw CalendarException(error)
        }
    }

    /** POST [json] to [address], follow the redirect to the answer with a
     * GET, and return the answer's text. */
    private fun post(address: String, json: String): String {
        var connection = open(address)
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
        var hops = 0
        while (true) {
            val status = connection.responseCode
            if (status in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location == null || ++hops > MAX_REDIRECTS) {
                    throw CalendarException("The calendar script answered with status $status. Check its web app URL.")
                }
                connection = open(URL(URL(address), location).toString())
                connection.requestMethod = "GET"
                continue
            }
            if (status !in 200..299) {
                connection.disconnect()
                throw CalendarException("The calendar script answered with status $status. Check its web app URL.")
            }
            return try {
                connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun open(address: String): HttpURLConnection {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = TIMEOUT_MILLIS
        connection.readTimeout = TIMEOUT_MILLIS
        connection.setRequestProperty("User-Agent", "Launchtype")
        return connection
    }

    companion object {
        private const val TIMEOUT_MILLIS = 20_000
        private const val MAX_REDIRECTS = 5

        /** Where a new Apps Script project starts, for the setup dialog. */
        const val APPS_SCRIPT_NEW_PROJECT = "https://script.google.com/create"

        /** The start of every web app URL Apps Script hands out. */
        const val WEB_APP_PREFIX = "https://script.google.com/"

        /** One event from the script's list, or null when it is missing a
         * field or its times do not parse. */
        fun parseEvent(value: JsonElement, zone: ZoneId): CalendarEvent? {
            val row = value as? JsonObject ?: return null
            fun text(key: String): String? = (row[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            val id = text("id") ?: return null
            val title = text("title") ?: return null
            val start = text("start") ?: return null
            return try {
                val allDay = text("date")
                if (allDay != null) {
                    CalendarEvent(id, start, title, at = null, date = LocalDate.parse(allDay))
                } else {
                    val at: ZonedDateTime = OffsetDateTime.parse(start).atZoneSameInstant(zone)
                    CalendarEvent(id, start, title, at = at, date = at.toLocalDate())
                }
            } catch (error: DateTimeParseException) {
                null
            }
        }

        /** The Apps Script to paste into script.google.com, carrying [token]
         * as the secret every request has to present. [template] is the
         * desktop's `google-calendar.gs`, shipped unchanged as an asset so a
         * script deployed from either app is the same script. */
        fun script(template: String, token: String): String = template.replace("__TOKEN__", token)
    }
}
