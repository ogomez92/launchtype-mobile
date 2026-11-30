package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.calendar.GoogleCalendarClient
import com.oriolgomez.launchtype.storage.SettingsStore
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Reads the real calendar through the script a desktop `settings.json`
 * points at. Off unless `LAUNCHTYPE_LIVE_SETTINGS_DIR` names the folder that
 * holds that file; read-only (a `list` call), and it prints the number of
 * events only, never what they are.
 */
class LiveCalendarTest {
    @Test
    fun listsTheRealCalendar() {
        val dir = System.getenv("LAUNCHTYPE_LIVE_SETTINGS_DIR")
        assumeTrue(dir != null)
        val settings = SettingsStore.load(File(dir!!))
        assumeTrue(settings.googleCalendarConfigured)
        val events = GoogleCalendarClient(settings.googleCalendarUrl, settings.googleCalendarToken).upcoming()
        println("LIVE CALENDAR: ${events.size} events in the next 30 days, ${events.count { it.isAllDay }} all-day")
    }
}
