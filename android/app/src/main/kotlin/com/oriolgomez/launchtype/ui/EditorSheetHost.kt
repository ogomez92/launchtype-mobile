package com.oriolgomez.launchtype.ui

import androidx.compose.runtime.Composable
import com.oriolgomez.launchtype.AppModel
import com.oriolgomez.launchtype.model.EditorSheet
import androidx.compose.runtime.remember
import com.oriolgomez.launchtype.model.AlarmDef
import com.oriolgomez.launchtype.model.Snippet
import com.oriolgomez.launchtype.model.TimerDef
import com.oriolgomez.launchtype.services.Cue
import com.oriolgomez.launchtype.services.SoundFiles

/** Routes the presented [EditorSheet] to its concrete dialog. */
@Composable
fun EditorSheetHost(model: AppModel) {
    val dismiss = { model.editor = null }
    when (val sheet = model.editor) {
        null -> Unit
        is EditorSheet.NewCommand -> CommandEditor(null, { model.saveCommand(it); dismiss() }, dismiss)
        is EditorSheet.EditCommand -> CommandEditor(sheet.command, { model.saveCommand(it); dismiss() }, dismiss)
        is EditorSheet.NewSnippet -> SnippetDialog(model, null, dismiss)
        is EditorSheet.EditSnippet -> SnippetDialog(model, sheet.snippet, dismiss)
        is EditorSheet.NewTimer -> TimerDialog(model, null, dismiss)
        is EditorSheet.EditTimer -> TimerDialog(model, sheet.timer, dismiss)
        is EditorSheet.NewAlarm -> AlarmDialog(model, null, dismiss)
        is EditorSheet.EditAlarm -> AlarmDialog(model, sheet.alarm, dismiss)
        is EditorSheet.NewVaultEntry -> VaultEntryEditor(null, { model.saveVaultEntry(it); dismiss() }, dismiss)
        is EditorSheet.EditVaultEntry -> VaultEntryEditor(sheet.draft, { model.saveVaultEntry(it); dismiss() }, dismiss)
        is EditorSheet.VaultUnlock -> VaultUnlockDialog({ model.unlockVault(it) }, dismiss)
        is EditorSheet.VaultSetup -> VaultPasswordDialog(
            PasswordPurpose.SETUP,
            { _, new -> model.createVault(new) },
            dismiss,
        )
        is EditorSheet.VaultChangePassword -> VaultPasswordDialog(
            PasswordPurpose.CHANGE,
            { current, new -> model.changeVaultPassword(current, new) },
            dismiss,
        )
        is EditorSheet.Questions -> QuestionsDialog(
            title = sheet.title,
            labels = sheet.labels,
            onAnswer = { answers -> dismiss(); model.answerQuestions(sheet.target, answers) },
            onDismiss = dismiss,
        )
        is EditorSheet.CalendarSetup -> CalendarSetupDialog(
            currentUrl = model.settings.googleCalendarUrl,
            onCopyScript = { model.copyCalendarScript() },
            onSave = { dismiss(); model.finishCalendarSetup(it) },
            onDismiss = dismiss,
        )
        is EditorSheet.NewCalendarEvent -> CalendarEventEditor(
            original = null,
            dayFirst = model.settings.dayFirst,
            onSave = { title, date -> dismiss(); model.saveCalendarEvent(null, title, date) },
            onDismiss = dismiss,
        )
        is EditorSheet.EditCalendarEvent -> CalendarEventEditor(
            original = sheet.event,
            dayFirst = model.settings.dayFirst,
            onSave = { title, date -> dismiss(); model.saveCalendarEvent(sheet.event, title, date) },
            onDismiss = dismiss,
        )
    }
}

@Composable
private fun TimerDialog(model: AppModel, original: TimerDef?, dismiss: () -> Unit) {
    val sounds = model.directories.sounds
    val countdown = remember { SoundFiles.catalog(sounds, "timers") }
    val stopwatch = remember { SoundFiles.catalog(sounds, "stopwatch") }
    TimerEditor(
        original = original,
        countdownSounds = countdown,
        stopwatchSounds = stopwatch,
        onPreviewSound = { sound, _ -> model.sounds.playAlert(sound, Cue.TIMER) },
        onSave = { model.saveTimer(it, isNew = original == null); dismiss() },
        onDismiss = dismiss,
    )
}

@Composable
private fun AlarmDialog(model: AppModel, original: AlarmDef?, dismiss: () -> Unit) {
    val alarms = remember { SoundFiles.catalog(model.directories.sounds, "alarms") }
    AlarmEditor(
        original = original,
        alarmSounds = alarms,
        onPreviewSound = { model.sounds.playAlert(it, Cue.ALARM) },
        onSave = { model.saveAlarm(it); dismiss() },
        onDismiss = dismiss,
    )
}

@Composable
private fun SnippetDialog(model: AppModel, original: Snippet?, dismiss: () -> Unit) {
    SnippetEditor(
        original = original,
        isShortcutTaken = { model.snippetsStore.isShortcutTaken(it, original) },
        onSave = { shortcut, content ->
            model.saveSnippet(shortcut, content, original)
            dismiss()
        },
        onDismiss = dismiss,
    )
}
