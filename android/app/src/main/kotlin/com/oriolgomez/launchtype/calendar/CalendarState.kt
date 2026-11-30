package com.oriolgomez.launchtype.calendar

/** Where the next month of the calendar has got to. */
sealed class CalendarState {
    /** No script URL and secret yet. */
    data object NotSetUp : CalendarState()
    data object Loading : CalendarState()
    data class Loaded(val events: List<CalendarEvent>) : CalendarState()
    data class Failed(val reason: String) : CalendarState()
}
