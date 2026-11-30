package com.oriolgomez.launchtype.ui

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.oriolgomez.launchtype.commands.CommandUrl
import com.oriolgomez.launchtype.model.AlarmDef
import com.oriolgomez.launchtype.model.Command
import com.oriolgomez.launchtype.model.Snippet
import com.oriolgomez.launchtype.model.TimerDef
import com.oriolgomez.launchtype.model.VaultEntryDraft
import com.oriolgomez.launchtype.model.VaultEntryKind
import com.oriolgomez.launchtype.vault.Totp
import java.util.UUID

/**
 * Add/edit form for a command. On a phone a command is a URL, so Save stays
 * disabled until the URL field resolves to something the app can open. New
 * commands get a `{{browser}}` path so the desktop app runs them the same
 * way; edits keep the original path and unknown keys untouched.
 */
@Composable
fun CommandEditor(original: Command?, onSave: (Command) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(original?.name ?: "") }
    var shortcut by remember { mutableStateOf(original?.shortcut ?: "") }
    var url by remember { mutableStateOf(original?.args ?: "") }
    val first = rememberInitialFocus()

    fun built(id: String): Command {
        val base = original ?: Command(path = "{{browser}}", name = "", id = id)
        val trimmedShortcut = shortcut.trim().lowercase()
        return base.copy(
            name = name.trim(),
            shortcut = trimmedShortcut.ifEmpty { null },
            args = url.trim(),
        )
    }

    val isValid = name.trim().isNotEmpty() && CommandUrl.launchUrl(built("preview")) != null

    FormDialog(
        title = if (original == null) "New Command" else "Edit Command",
        confirmLabel = "Save",
        confirmEnabled = isValid,
        onConfirm = { onSave(built(original?.id ?: UUID.randomUUID().toString())) },
        onDismiss = onDismiss,
    ) {
        PlainField(name, { name = it }, "Name", Modifier.initialFocus(first), capitalization = KeyboardCapitalization.Sentences)
        PlainField(shortcut, { shortcut = it }, "Shortcut (optional)")
        PlainField(
            url, { url = it }, "URL",
            keyboardType = KeyboardType.Uri,
            imeAction = ImeAction.Done,
            onImeAction = { if (isValid) onSave(built(original?.id ?: UUID.randomUUID().toString())) },
        )
    }
}

/**
 * Add/edit form for a snippet. The shortcut becomes the file name, so it
 * cannot contain dots or slashes and must not collide with another snippet,
 * which would silently overwrite the other file.
 */
@Composable
fun SnippetEditor(
    original: Snippet?,
    isShortcutTaken: (String) -> Boolean,
    onSave: (shortcut: String, content: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var shortcut by remember { mutableStateOf(original?.shortcut ?: "") }
    var content by remember { mutableStateOf(original?.content ?: "") }
    val first = rememberInitialFocus()

    val trimmedShortcut = shortcut.trim().lowercase()
    val isValid = trimmedShortcut.isNotEmpty() &&
        !trimmedShortcut.contains('.') &&
        !trimmedShortcut.contains('/') &&
        content.isNotEmpty() &&
        !isShortcutTaken(trimmedShortcut)

    FormDialog(
        title = if (original == null) "New Snippet" else "Edit Snippet",
        confirmLabel = "Save",
        confirmEnabled = isValid,
        onConfirm = { onSave(trimmedShortcut, content) },
        onDismiss = onDismiss,
    ) {
        PlainField(shortcut, { shortcut = it }, "Shortcut", Modifier.initialFocus(first))
        PlainField(
            content, { content = it }, "Content",
            singleLine = false,
            minLines = 4,
            imeAction = ImeAction.Default,
            capitalization = KeyboardCapitalization.Sentences,
        )
        if (trimmedShortcut.isNotEmpty() && isShortcutTaken(trimmedShortcut)) {
            Text("Another snippet already uses this shortcut.", color = MaterialTheme.colorScheme.error)
        }
    }
}

/** Add/edit form for a timer: a countdown (minutes, optionally repeating)
 * or a stopwatch (sounds every so many seconds, minutes or hours until it is
 * stopped), and the sound it plays. Numbers are plain fields: faster than a
 * stepper under a screen reader for large values. */
@Composable
fun TimerEditor(
    original: TimerDef?,
    countdownSounds: List<String>,
    stopwatchSounds: List<String>,
    onPreviewSound: (sound: String?, stopwatch: Boolean) -> Unit,
    onSave: (TimerDef) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf(original?.title ?: "") }
    var description by remember { mutableStateOf(original?.description ?: "") }
    var stopwatch by remember { mutableStateOf(original?.isStopwatch ?: false) }
    var minutes by remember { mutableStateOf((original?.minutes ?: 5L).toString()) }
    var repeating by remember { mutableStateOf(original?.repeating ?: false) }
    var every by remember { mutableStateOf((original?.every ?: 1L).toString()) }
    var unit by remember { mutableStateOf(original?.unit ?: TimerDef.UNIT_MINUTE) }
    var sound by remember { mutableStateOf(original?.sound) }
    val first = rememberInitialFocus()

    val minuteValue = minutes.trim().toLongOrNull()
    val everyValue = every.trim().toLongOrNull()
    val numberValid = if (stopwatch) everyValue != null && everyValue >= 1 else minuteValue != null && minuteValue >= 1
    val isValid = title.trim().isNotEmpty() && numberValid

    fun built(): TimerDef {
        val id = original?.id ?: UUID.randomUUID().toString()
        return if (stopwatch) {
            TimerDef.stopwatch(id = id, title = title.trim(), description = description.trim(), every = everyValue ?: 1, unit = unit, sound = sound)
        } else {
            TimerDef.countdown(id = id, title = title.trim(), description = description.trim(), minutes = minuteValue ?: 1, repeating = repeating, sound = sound)
        }
    }

    FormDialog(
        title = if (original == null) "New Timer" else "Edit Timer",
        confirmLabel = "Save",
        confirmEnabled = isValid,
        onConfirm = { onSave(built()) },
        onDismiss = onDismiss,
    ) {
        PlainField(title, { title = it }, "Title", Modifier.initialFocus(first), capitalization = KeyboardCapitalization.Sentences)
        PlainField(description, { description = it }, "Description (optional)", capitalization = KeyboardCapitalization.Sentences)
        RadioGroup("Type", listOf(false to "Countdown", true to "Stopwatch"), stopwatch) { chosen ->
            // Each kind has its own folder of sounds; one from the other
            // folder would be the wrong length for the job.
            val catalog = if (chosen) stopwatchSounds else countdownSounds
            if (chosen != stopwatch && sound != null && sound !in catalog) {
                sound = null
            }
            stopwatch = chosen
        }
        if (stopwatch) {
            PlainField(
                every, { every = it }, "Sound every",
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
                onImeAction = { if (isValid) onSave(built()) },
            )
            RadioGroup(
                "Unit",
                listOf(TimerDef.UNIT_SECOND to "Seconds", TimerDef.UNIT_MINUTE to "Minutes", TimerDef.UNIT_HOUR to "Hours"),
                unit,
            ) { unit = it }
        } else {
            PlainField(
                minutes, { minutes = it }, "Minutes",
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
                onImeAction = { if (isValid) onSave(built()) },
            )
            CheckboxRow("Repeating", repeating) { repeating = it }
        }
        SoundPicker(
            catalog = if (stopwatch) stopwatchSounds else countdownSounds,
            selected = sound,
            defaultLabel = "Default",
            onSelect = { sound = it },
            onPreview = { onPreviewSound(it, stopwatch) },
        )
    }
}

/** Add/edit form for an alarm: title, optional description, the time as
 * hour and minute fields, and the enabled toggle. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmEditor(
    original: AlarmDef?,
    alarmSounds: List<String>,
    onPreviewSound: (String?) -> Unit,
    onSave: (AlarmDef) -> Unit,
    onDismiss: () -> Unit,
) {
    var sound by remember { mutableStateOf(original?.sound) }
    var title by remember { mutableStateOf(original?.title ?: "") }
    var description by remember { mutableStateOf(original?.description ?: "") }
    var enabled by remember { mutableStateOf(original?.enabled ?: true) }
    val time = rememberTimePickerState(
        initialHour = original?.hour ?: 8,
        initialMinute = original?.minute ?: 0,
        is24Hour = true,
    )
    val first = rememberInitialFocus()

    val isValid = title.trim().isNotEmpty()

    fun built() = AlarmDef(
        id = original?.id ?: UUID.randomUUID().toString(),
        title = title.trim(),
        description = description.trim(),
        hour = time.hour,
        minute = time.minute,
        sound = sound,
        enabled = enabled,
    )

    FormDialog(
        title = if (original == null) "New Alarm" else "Edit Alarm",
        confirmLabel = "Save",
        confirmEnabled = isValid,
        onConfirm = { onSave(built()) },
        onDismiss = onDismiss,
    ) {
        PlainField(title, { title = it }, "Title", Modifier.initialFocus(first), capitalization = KeyboardCapitalization.Sentences)
        PlainField(description, { description = it }, "Description (optional)", capitalization = KeyboardCapitalization.Sentences)
        Text("Time", style = MaterialTheme.typography.labelLarge)
        TimeInput(state = time)
        CheckboxRow("Enabled", enabled) { enabled = it }
        SoundPicker(alarmSounds, sound, "Default", { sound = it }, onPreviewSound)
    }
}

/**
 * Add or edit a vault entry: a password (or any secret text), an
 * authenticator seed (activating it copies the current code), or, when
 * adding, a file (the document is picked once the name is saved). A file or
 * folder entry already in the vault can only be renamed here: its contents
 * are not text.
 *
 * The secret is shown in the clear rather than masked. A masked field is
 * read out by a screen reader as nothing at all, which would leave no way to
 * check what was typed or what is stored, and the vault is already open by
 * the time this sheet is up, so masking here would buy shoulder-surfing
 * cover and nothing else. It is multi-line so recovery codes and keys fit.
 */
@Composable
fun VaultEntryEditor(original: VaultEntryDraft?, onSave: (VaultEntryDraft) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(original?.name ?: "") }
    var shortcut by remember { mutableStateOf(original?.shortcut ?: "") }
    var secret by remember { mutableStateOf(original?.secret ?: "") }
    var kind by remember { mutableStateOf(original?.kind ?: VaultEntryKind.PASSWORD) }
    val first = rememberInitialFocus()

    val holdsFile = kind.holdsFile
    // An authenticator seed is checked as it is typed, so a mistyped one is
    // caught here rather than the first time a code is needed.
    val seedError = if (kind == VaultEntryKind.TOTP && secret.isNotBlank()) {
        try {
            Totp.parse(secret)
            null
        } catch (error: Totp.TotpError) {
            error.message
        }
    } else {
        null
    }
    val isValid = name.trim().isNotEmpty() && (holdsFile || (secret.isNotEmpty() && seedError == null))

    FormDialog(
        title = when {
            original == null -> "Add to the Vault"
            holdsFile -> "Rename Vault Entry"
            else -> "Edit Vault Entry"
        },
        confirmLabel = if (original == null && kind == VaultEntryKind.FILE) "Choose the file" else "Save",
        confirmEnabled = isValid,
        onConfirm = {
            onSave(
                VaultEntryDraft(
                    id = original?.id,
                    name = name.trim(),
                    shortcut = shortcut.trim().lowercase(),
                    secret = if (holdsFile) "" else secret,
                    kind = kind,
                ),
            )
        },
        onDismiss = onDismiss,
    ) {
        PlainField(name, { name = it }, "Name", Modifier.initialFocus(first))
        PlainField(shortcut, { shortcut = it }, "Shortcut (optional)")
        if (original == null) {
            RadioGroup(
                "Kind",
                listOf(
                    VaultEntryKind.PASSWORD to "A password or other secret text",
                    VaultEntryKind.TOTP to "An authenticator seed (activating it copies the current code)",
                    VaultEntryKind.FILE to "A file",
                ),
                kind,
            ) { kind = it }
        }
        if (!holdsFile) {
            PlainField(
                secret, { secret = it }, if (kind == VaultEntryKind.TOTP) "Authenticator seed or otpauth link" else "Secret",
                singleLine = false,
                minLines = 3,
                imeAction = ImeAction.Default,
                keyboardType = KeyboardType.Password,
            )
            seedError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        Text(
            "Encrypted before it reaches the disk. It is never written anywhere in the clear.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
