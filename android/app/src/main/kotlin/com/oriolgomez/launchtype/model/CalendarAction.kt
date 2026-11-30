package com.oriolgomez.launchtype.model

/** What a calendar row that is not an event does when activated. */
enum class CalendarAction {
    /** Copy the script and ask for its web app URL. */
    SETUP,

    /** Fetch the events again. */
    REFRESH,

    /** The fetch is still running; activating says so. */
    LOADING,
}
