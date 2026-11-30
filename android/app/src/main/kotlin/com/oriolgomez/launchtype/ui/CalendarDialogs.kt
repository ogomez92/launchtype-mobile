package com.oriolgomez.launchtype.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.oriolgomez.launchtype.calendar.CalendarDates
import com.oriolgomez.launchtype.calendar.CalendarEvent
import com.oriolgomez.launchtype.calendar.GoogleCalendarClient
import java.time.LocalDate

/**
 * Setting Google Calendar up: the script is already on the clipboard, the
 * steps say where to paste it, and the web app URL Google gives back goes in
 * the field. Only needed when no backup brought the desktop's setup along.
 */
@Composable
fun CalendarSetupDialog(
    currentUrl: String,
    onCopyScript: () -> Unit,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var url by remember { mutableStateOf(currentUrl) }
    val uriHandler = LocalUriHandler.current
    val isValid = url.trim().startsWith(GoogleCalendarClient.WEB_APP_PREFIX)

    FormDialog(
        title = "Set up Google Calendar",
        confirmLabel = "Save",
        confirmEnabled = isValid,
        onConfirm = { onSave(url.trim()) },
        onDismiss = onDismiss,
    ) {
        Text(
            "Launchtype reaches your calendar through a small script that runs under your own Google " +
                "account, so no Google Cloud project is needed. The script has been copied to the clipboard.",
        )
        Text("1. Open Apps Script with the button below, signed in to Google. A new project opens.")
        Text("2. Select everything in its editor and paste the script over it, then save.")
        Text("3. Choose Deploy, New deployment, select type Web app. Execute as: Me. Who has access: Anyone. Deploy.")
        Text(
            "4. Authorize it when Google asks. Google warns that the app is not verified because it is your own " +
                "script: choose Advanced, then go to the project.",
        )
        Text("5. Copy the web app URL Google shows, and paste it below.")
        OutlinedButton(onClick = {
            try {
                uriHandler.openUri(GoogleCalendarClient.APPS_SCRIPT_NEW_PROJECT)
            } catch (error: Exception) {
                // No browser: the steps still say where to go.
            }
        }) { Text("Open Apps Script") }
        OutlinedButton(onClick = onCopyScript) { Text("Copy the script again") }
        PlainField(
            url, { url = it }, "Web app URL",
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Done,
            onImeAction = { if (isValid) onSave(url.trim()) },
        )
        if (url.isNotBlank() && !isValid) {
            Text(
                "Paste the web app URL from Apps Script. It starts with ${GoogleCalendarClient.WEB_APP_PREFIX}",
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/**
 * Add an event, or rename and move one. Two questions, as on the desktop:
 * the title, and the day typed as digits in the order the settings choose
 * (the hint under the field says which). An event being changed starts out
 * with what it has now. A day that has already gone by is confirmed first,
 * since the calendar would never remind anyone of it.
 */
@Composable
fun CalendarEventEditor(
    original: CalendarEvent?,
    dayFirst: Boolean,
    onSave: (title: String, date: LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val today = remember { LocalDate.now() }
    var title by remember { mutableStateOf(original?.title ?: "") }
    var day by remember { mutableStateOf(original?.let { CalendarDates.digits(it.date, dayFirst) } ?: "") }
    var pastDay by remember { mutableStateOf<LocalDate?>(null) }
    val first = rememberInitialFocus()

    val hint = CalendarDates.dateHint(today, dayFirst)
    val date = CalendarDates.parseDate(day, today, dayFirst)
    val isValid = title.isNotBlank() && date != null

    fun submit() {
        val chosen = date ?: return
        if (title.isBlank()) {
            return
        }
        if (chosen.isBefore(today)) {
            pastDay = chosen
        } else {
            onSave(title.trim(), chosen)
        }
    }

    FormDialog(
        title = if (original == null) "Add an Event" else "Change the Event",
        confirmLabel = "Save",
        confirmEnabled = isValid,
        onConfirm = ::submit,
        onDismiss = onDismiss,
    ) {
        PlainField(
            title, { title = it },
            if (original == null) "Event title" else "Title, now ${original.title}",
            Modifier.initialFocus(first),
            capitalization = KeyboardCapitalization.Sentences,
        )
        PlainField(
            day, { day = it },
            if (original == null) "Event day" else "Day, now ${CalendarDates.dayLabel(original.date, today)}",
            keyboardType = KeyboardType.Number,
            imeAction = ImeAction.Done,
            onImeAction = ::submit,
        )
        Text("Type $hint.", style = MaterialTheme.typography.bodySmall)
        when {
            day.isNotBlank() && date == null ->
                Text("That is not a day. Type $hint.", color = MaterialTheme.colorScheme.error)
            date != null -> Text(CalendarDates.dayLabel(date, today).replaceFirstChar { it.uppercase() })
        }
        if (original == null) {
            Text("New events start at 8:00, so the calendar's own reminder arrives at the start of the day.", style = MaterialTheme.typography.bodySmall)
        }
    }

    pastDay?.let { chosen ->
        AlertDialog(
            onDismissRequest = { pastDay = null },
            title = { Text("That day has already passed", modifier = Modifier.semantics { heading() }) },
            text = {
                Text(
                    "${CalendarDates.dayLabel(chosen, today).replaceFirstChar { it.uppercase() }} has already passed, " +
                        "so Google Calendar will not remind you of this event.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pastDay = null
                    onSave(title.trim(), chosen)
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { pastDay = null }) { Text("Re-enter date") }
            },
        )
    }
}
