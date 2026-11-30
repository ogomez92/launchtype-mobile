package com.oriolgomez.launchtype

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oriolgomez.launchtype.model.AlarmDef
import com.oriolgomez.launchtype.model.AppSettings
import com.oriolgomez.launchtype.model.Command
import com.oriolgomez.launchtype.model.EditorSheet
import com.oriolgomez.launchtype.model.Mode
import com.oriolgomez.launchtype.model.ResultItem
import com.oriolgomez.launchtype.model.Snippet
import com.oriolgomez.launchtype.model.TimerDef
import com.oriolgomez.launchtype.model.VaultAction
import com.oriolgomez.launchtype.model.VaultEntry
import com.oriolgomez.launchtype.model.VaultEntryDraft
import com.oriolgomez.launchtype.model.VaultEntryKind
import com.oriolgomez.launchtype.model.VaultSaveRequest
import com.oriolgomez.launchtype.vault.Totp
import com.oriolgomez.launchtype.search.EmojiRanker
import com.oriolgomez.launchtype.search.SearchScorer
import com.oriolgomez.launchtype.services.Announcer
import com.oriolgomez.launchtype.services.Cue
import com.oriolgomez.launchtype.services.Pasteboard
import com.oriolgomez.launchtype.services.SoundPlayer
import com.oriolgomez.launchtype.storage.AlarmStore
import com.oriolgomez.launchtype.storage.AppDirectories
import com.oriolgomez.launchtype.storage.CommandsStore
import com.oriolgomez.launchtype.storage.DataArchive
import com.oriolgomez.launchtype.storage.SnippetsStore
import com.oriolgomez.launchtype.storage.TimerStore
import com.oriolgomez.launchtype.vault.VaultError
import com.oriolgomez.launchtype.vault.VaultFolder
import com.oriolgomez.launchtype.vault.VaultImport
import com.oriolgomez.launchtype.vault.VaultSession
import com.oriolgomez.launchtype.calendar.CalendarDates
import com.oriolgomez.launchtype.calendar.CalendarEvent
import com.oriolgomez.launchtype.calendar.CalendarState
import com.oriolgomez.launchtype.calendar.GoogleCalendarClient
import com.oriolgomez.launchtype.model.CalendarAction
import com.oriolgomez.launchtype.model.QuestionTarget
import com.oriolgomez.launchtype.commands.CommandUrl
import com.oriolgomez.launchtype.vars.PlaceholdersFile
import com.oriolgomez.launchtype.vars.SnippetVars
import com.oriolgomez.launchtype.storage.SettingsStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.util.UUID

/**
 * The root model: current mode, the query, and the per-keystroke pipeline.
 * Exact shortcut match beats fuzzy search, and sounds and screen reader
 * announcements mirror the desktop app.
 */
class AppModel(
    initialSettings: AppSettings,
    val directories: AppDirectories,
    val sounds: SoundPlayer,
    val announcer: Announcer,
    private val pasteboard: Pasteboard,
    val commandsStore: CommandsStore,
    val snippetsStore: SnippetsStore,
    val timerStore: TimerStore,
    val alarmStore: AlarmStore,
    val vault: VaultSession,
    private val emojiRanker: EmojiRanker,
    private val emojiLanguage: String,
    private val scope: CoroutineScope,
    /** Called after every import so the stores reread what changed. */
    private val afterImport: () -> Unit = {},
    /** The desktop's `google-calendar.gs`, with its secret still to fill in. */
    private val calendarScriptTemplate: () -> String = { "" },
    /** Where the calendar's network calls run. */
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** `settings.json` as last read: at launch, after a backup import, and
     * after Google Calendar is set up here. */
    var settings: AppSettings by mutableStateOf(initialSettings)
        private set

    var mode: Mode by mutableStateOf(Mode.COMMANDS)
        private set

    /** The next month of Google Calendar, fetched on entering `%`. */
    var calendar: CalendarState by mutableStateOf(
        if (initialSettings.googleCalendarConfigured) CalendarState.Loading else CalendarState.NotSetUp,
    )
        private set

    /** A URL to open that was not the direct result of [activate]: a
     * command whose `{{query}}` answers have just come in. The screen opens
     * it and clears it. */
    var pendingUrl: String? by mutableStateOf(null)

    /** A calendar change that failed, for an alert: its title and why. */
    var calendarAlert: Pair<String, String>? by mutableStateOf(null)

    /** The secret a setup in progress has written into the script it copied.
     * Kept until the URL comes back, so the script on the clipboard and the
     * secret saved with its URL are the same one. */
    private var pendingCalendarToken: String? = null

    private var calendarJob: Job? = null

    var query: String by mutableStateOf("")
        private set

    /** The presented sheet: an editor, or one of the vault's password
     * prompts. Owned here rather than by the view because the vault decides
     * which prompt is due (unlock, or set up the first time). */
    var editor: EditorSheet? by mutableStateOf(null)

    /** A file or folder entry whose contents are to be saved out: the screen
     * asks the system for a place to save [VaultSaveRequest.fileName] and
     * hands the stream to [exportVaultFile]. */
    var pendingVaultSave: VaultSaveRequest? by mutableStateOf(null)

    /** A file entry being added: the name and shortcut are known, and the
     * screen asks the system for the document to put in it, then hands it
     * to [addVaultFile]. */
    var pendingVaultFileAdd: VaultEntryDraft? by mutableStateOf(null)

    /** A vault entry waiting on the "this cannot be undone" confirmation. */
    var pendingVaultDeletion: VaultEntry? by mutableStateOf(null)

    /** The number of unopenable entry files found when setting up a vault
     * over the top of them; non-null while that warning is up. */
    var vaultOrphanWarning: Int? by mutableStateOf(null)

    /** A vault folder that has been read and checked, waiting on confirmation
     * because writing it would replace the vault already on this device. */
    var pendingVaultImport: VaultImport.Candidate? by mutableStateOf(null)

    /** A vault failure worth interrupting the user for. A mistyped master
     * password is not one of these: that is answered in the unlock sheet. */
    var vaultErrorMessage: String? by mutableStateOf(null)

    /** A backup import or export that failed, for an alert. */
    var backupErrorMessage: String? by mutableStateOf(null)

    /** Bumped whenever the search field should take the keyboard back, after
     * something that is not a sheet (a file picker, say) has closed. */
    var focusSignal: Int by mutableIntStateOf(0)
        private set

    private var announceJob: Job? = null
    private var clipboardClearJob: Job? = null

    init {
        startAutoLock()
    }

    /** The rows for the current mode and query. Computed so timer countdown
     * ticks and store updates flow into the list through observation. */
    val results: List<ResultItem>
        get() = buildResults().items

    /** The launcher came on screen. The process may have been started
     * earlier by an alarm with nothing to show, so the greeting cue waits
     * for this rather than playing from a background start. */
    fun appOpened() {
        sounds.play(Cue.LOGO)
    }

    fun requestSearchFocus() {
        focusSignal += 1
    }

    /** A timer's exact alarm went off while the app was on screen. Normally
     * the tick loop has already rung it; after the process was restarted the
     * engine no longer knows the deadline, so this rings it instead. */
    fun timerFiredInForeground(id: String) {
        if (timerStore.isActive(id)) {
            return
        }
        val timer = timerStore.timers.firstOrNull { it.id == id } ?: return
        sounds.playAlert(timer.sound, Cue.TIMER)
        val message = if (timer.description.isEmpty()) timer.title else "${timer.title}: ${timer.description}"
        announcer.say(message, high = true)
    }

    // Query pipeline

    /** Every edit of the search field comes through here. Handles trigger
     * characters, plays the type/match cue, and schedules the results
     * announcement. */
    fun updateQuery(newValue: String) {
        val oldValue = query
        if (oldValue == newValue) {
            return
        }
        query = newValue
        if (oldValue.isEmpty() && newValue.length == 1) {
            val target = Mode.forTrigger(newValue[0])
            if (target != null) {
                if (target == mode) {
                    // Re-announce rather than switch; the char is still consumed.
                    query = ""
                    announcer.say(mode.announcement, high = true)
                } else {
                    selectMode(target)
                }
                return
            }
        }
        val built = buildResults()
        if (newValue.isNotEmpty()) {
            sounds.play(if (built.exactShortcutHit) Cue.MATCH else Cue.TYPE)
        }
        scheduleAnnouncement(built, immediate = built.exactShortcutHit)
    }

    /** From the tabs or a trigger char. */
    fun selectMode(target: Mode) {
        if (target == mode) {
            return
        }
        mode = target
        query = ""
        announceJob?.cancel()
        announcer.say(mode.announcement, high = true)
        if (mode == Mode.VAULT) {
            enterVaultMode()
        }
        if (mode == Mode.CALENDAR) {
            enterCalendarMode()
        }
    }

    // Activation

    /** Run a row. Returns a URL for the caller to open (commands mode);
     * everything else completes here. */
    fun activate(item: ResultItem): String? {
        when (val kind = item.kind) {
            is ResultItem.Kind.Command -> {
                val count = CommandUrl.queryCount(kind.command)
                if (count > 0) {
                    // The words for a search and the like are asked for each
                    // time, then filled in (encoded where they land in a URL).
                    sounds.play(Cue.TYPE)
                    editor = EditorSheet.Questions(
                        title = kind.command.name,
                        labels = (1..count).map { "Query parameter $it" },
                        target = QuestionTarget.Command(kind.command),
                    )
                    return null
                }
                sounds.play(Cue.RUN)
                commandsStore.recordRun(kind.command.id)
                return kind.url
            }
            is ResultItem.Kind.Snippet -> {
                val placeholders = userPlaceholders()
                val questions = SnippetVars.questions(kind.snippet.content, placeholders)
                if (questions.isNotEmpty()) {
                    sounds.play(Cue.TYPE)
                    editor = EditorSheet.Questions(
                        title = kind.snippet.shortcut,
                        labels = questions.map { it.ask.name ?: "Query parameter ${it.number}" },
                        target = QuestionTarget.Snippet(kind.snippet),
                    )
                    return null
                }
                copySnippet(kind.snippet, SnippetVars.fill(kind.snippet.content, emptyList(), placeholders))
            }
            is ResultItem.Kind.Emoji -> {
                pasteboard.copy(kind.entry.emoji)
                sounds.play(Cue.COPY)
                announcer.say("${kind.entry.name} copied", high = true)
            }
            is ResultItem.Kind.Timer -> {
                timerStore.toggle(kind.timer.id)?.let { active ->
                    sounds.play(Cue.MATCH)
                    announcer.say(if (active) "Timer started" else "Timer stopped", high = true)
                }
            }
            is ResultItem.Kind.Alarm -> {
                alarmStore.toggle(kind.alarm.id)?.let { enabled ->
                    sounds.play(Cue.MATCH)
                    announcer.say(if (enabled) "Alarm on" else "Alarm off", high = true)
                }
            }
            is ResultItem.Kind.VaultEntry -> copySecret(kind.entry)
            is ResultItem.Kind.VaultAction -> run(kind.action)
            // Nothing to launch: the row is read out again, as on the desktop.
            is ResultItem.Kind.CalendarEvent -> announcer.say(item.label, high = true)
            is ResultItem.Kind.CalendarAction -> run(kind.action)
        }
        return null
    }

    /** The answers to a command's or snippet's questions have come in. */
    fun answerQuestions(target: QuestionTarget, answers: List<String>) {
        when (target) {
            is QuestionTarget.Command -> {
                val url = CommandUrl.launchUrl(target.command, answers)
                if (url == null) {
                    sounds.play(Cue.ERROR)
                    announcer.say("That does not make an address that can be opened", high = true)
                    return
                }
                sounds.play(Cue.RUN)
                commandsStore.recordRun(target.command.id)
                pendingUrl = url
            }
            is QuestionTarget.Snippet ->
                copySnippet(target.snippet, SnippetVars.fill(target.snippet.content, answers, userPlaceholders()))
        }
    }

    private fun copySnippet(snippet: Snippet, text: String) {
        pasteboard.copy(text)
        sounds.play(Cue.COPY)
        announcer.say("${snippet.shortcut} copied", high = true)
    }

    /** The user's own named variables, `snippets/placeholders.json`. Read on
     * every use: it is small, and a backup import may have just replaced it. */
    private fun userPlaceholders(): Map<String, String> =
        PlaceholdersFile.read(PlaceholdersFile.file(directories.snippets))

    /** Return-key handling: run the first result. */
    fun activateFirst(): String? {
        val first = results.firstOrNull() ?: return null
        return activate(first)
    }

    /** Opening a command's URL failed: there is no app for it. */
    fun reportOpenFailure(url: String) {
        sounds.play(Cue.ERROR)
        announcer.say("Nothing on this device can open $url", high = true)
    }

    // Add, edit, delete, export

    /** The header button: add something to the current mode. The vault has to
     * be open first, so a locked one asks for the master password instead and
     * the user presses Add again afterwards. */
    fun add() {
        if (mode == Mode.VAULT && !vault.isUnlocked) {
            enterVaultMode()
            return
        }
        if (mode == Mode.CALENDAR && !settings.googleCalendarConfigured) {
            run(CalendarAction.SETUP)
            return
        }
        editor = EditorSheet.newItem(mode)
    }

    /** Edit the thing behind a row. A vault entry is decrypted here, which is
     * the only reason this is not a pure function of the row. */
    fun edit(item: ResultItem) {
        when (val kind = item.kind) {
            is ResultItem.Kind.Command -> editor = EditorSheet.EditCommand(kind.command)
            is ResultItem.Kind.Snippet -> editor = EditorSheet.EditSnippet(kind.snippet)
            is ResultItem.Kind.Timer -> editor = EditorSheet.EditTimer(kind.timer)
            is ResultItem.Kind.Alarm -> editor = EditorSheet.EditAlarm(kind.alarm)
            is ResultItem.Kind.VaultEntry -> {
                if (!vault.isUnlocked) {
                    enterVaultMode()
                    return
                }
                try {
                    editor = EditorSheet.EditVaultEntry(vault.draft(kind.entry.id))
                } catch (error: VaultError) {
                    report(error)
                }
            }
            is ResultItem.Kind.CalendarEvent -> editor = EditorSheet.EditCalendarEvent(kind.event)
            is ResultItem.Kind.Emoji, is ResultItem.Kind.VaultAction, is ResultItem.Kind.CalendarAction -> return
        }
    }

    /** Delete the thing behind a row. Emoji rows are the built-in catalog and
     * cannot be deleted; a vault entry is the only copy of whatever it holds,
     * so it goes through a confirmation rather than straight to the disk. */
    fun delete(item: ResultItem) {
        when (val kind = item.kind) {
            is ResultItem.Kind.Command -> commandsStore.delete(kind.command.id)
            is ResultItem.Kind.Snippet -> snippetsStore.delete(kind.snippet)
            is ResultItem.Kind.Timer -> timerStore.delete(kind.timer.id)
            is ResultItem.Kind.Alarm -> alarmStore.delete(kind.alarm.id)
            is ResultItem.Kind.VaultEntry -> {
                if (!vault.isUnlocked) {
                    enterVaultMode()
                    return
                }
                pendingVaultDeletion = kind.entry
                return
            }
            is ResultItem.Kind.Emoji, is ResultItem.Kind.VaultAction,
            is ResultItem.Kind.CalendarEvent, is ResultItem.Kind.CalendarAction -> return
        }
        sounds.play(Cue.HIDE)
        announcer.say("${item.label} deleted", high = true)
    }

    fun saveCommand(command: Command) {
        commandsStore.upsert(command)
        confirmSave()
    }

    fun saveSnippet(shortcut: String, content: String, original: Snippet?) {
        snippetsStore.save(shortcut, content, original)
        confirmSave()
    }

    fun saveTimer(timer: TimerDef, isNew: Boolean) {
        if (isNew) {
            timerStore.add(timer)
        } else {
            timerStore.update(timer)
        }
        confirmSave()
    }

    fun saveAlarm(alarm: AlarmDef) {
        alarmStore.upsert(alarm)
        confirmSave()
    }

    private fun confirmSave() {
        sounds.play(Cue.MATCH)
        announcer.say("Saved", high = true)
    }

    /** Write the backup zip. Returns an error message for the caller to
     * alert, or null on success. */
    fun exportBackup(output: OutputStream): String? {
        return try {
            output.use { DataArchive.exportZip(directories.documents, it) }
            sounds.play(Cue.MATCH)
            announcer.say("Backup exported", high = true)
            null
        } catch (error: Exception) {
            sounds.play(Cue.HIDE)
            val message = error.message ?: "The backup could not be created."
            announcer.say("Export failed. $message", high = true)
            backupErrorMessage = message
            message
        }
    }

    /** Import a backup zip picked in the file browser: validate, write into
     * Documents, and reload every store so the new data is live at once.
     * Returns an error message for the caller to alert, or null on success. */
    fun importBackup(input: InputStream): String? {
        val staging = File(directories.cache, "import-${System.currentTimeMillis()}.zip")
        try {
            staging.parentFile?.mkdirs()
            input.use { source -> staging.outputStream().use { source.copyTo(it) } }
            val summary = DataArchive.importZip(directories.documents, staging)
            afterImport()
            // The backup's settings.json may carry a Google Calendar setup
            // (or a different one), and the vault and date settings with it.
            settings = SettingsStore.load(directories.documents)
            sounds.enabled = settings.enableSounds
            calendar = if (settings.googleCalendarConfigured) CalendarState.Loading else CalendarState.NotSetUp
            if (mode == Mode.CALENDAR && settings.googleCalendarConfigured) {
                refreshCalendar(announce = false)
            }
            commandsStore.reload()
            snippetsStore.reload()
            timerStore.reload()
            alarmStore.reload()
            // The backup may have brought its own vault with it, in which case
            // the key in memory belongs to a vault that is no longer there.
            vault.lock()
            sounds.play(Cue.MATCH)
            announcer.say(summary.announcement, high = true)
            return null
        } catch (error: Exception) {
            sounds.play(Cue.HIDE)
            val message = error.message ?: "The file could not be read."
            announcer.say("Import failed. $message", high = true)
            backupErrorMessage = message
            return message
        } finally {
            staging.delete()
        }
    }

    // The vault

    /** Arriving in vault mode: open it, or set one up the first time.
     *
     * Cancelling the sheet leaves the mode showing its one row, so activating
     * that row tries again rather than stranding the user. */
    fun enterVaultMode() {
        if (vault.isUnlocked) {
            // Arriving counts as using it, so browsing does not run into the
            // idle timeout mid-search.
            vault.touch()
            return
        }
        if (vault.isNew) {
            // Through `run` rather than straight to the sheet, so setting up
            // over the top of unopenable entry files asks first here too.
            run(VaultAction.CREATE)
        } else {
            editor = EditorSheet.VaultUnlock
        }
    }

    /** Activate one of the rows that is an instruction rather than an entry. */
    fun run(action: VaultAction) {
        when (action) {
            VaultAction.CREATE -> {
                // Encrypted entries with no key file next to them cannot be
                // opened by any password, and a fresh vault would quietly
                // bury them.
                val orphans = vault.orphanCount
                if (orphans > 0) {
                    vaultOrphanWarning = orphans
                } else {
                    editor = EditorSheet.VaultSetup
                }
            }
            VaultAction.UNLOCK -> editor = EditorSheet.VaultUnlock
            VaultAction.LOCK -> {
                vault.lock()
                sounds.play(Cue.MATCH)
                announcer.say("Vault locked", high = true)
            }
            VaultAction.ADD -> add()
            VaultAction.CHANGE_PASSWORD -> editor = EditorSheet.VaultChangePassword
        }
    }

    /** Go ahead with a setup that will leave unopenable entry files behind. */
    fun confirmVaultSetup() {
        vaultOrphanWarning = null
        editor = EditorSheet.VaultSetup
    }

    /** Open the vault. Returns whether it opened, so the sheet can stay up
     * with the field ready when the password was wrong. */
    suspend fun unlockVault(password: String): Boolean {
        return try {
            vault.unlock(password)
            sounds.play(Cue.MATCH)
            val count = vault.entries.size
            announcer.say(if (count == 1) "Vault unlocked, 1 entry" else "Vault unlocked, $count entries", high = true)
            true
        } catch (error: VaultError) {
            reportQuietly(error)
            false
        }
    }

    /** Create the vault and leave it unlocked. */
    suspend fun createVault(password: String): Boolean {
        return try {
            vault.create(password)
            sounds.play(Cue.MATCH)
            announcer.say("The vault is ready and unlocked.", high = true)
            true
        } catch (error: VaultError) {
            report(error)
            false
        }
    }

    /** Re-wrap the vault key under a new master password. Instant: the
     * entries were never encrypted with the password itself. */
    suspend fun changeVaultPassword(current: String, new: String): Boolean {
        return try {
            vault.changePassword(current, new)
            sounds.play(Cue.MATCH)
            announcer.say("Master password changed", high = true)
            true
        } catch (error: VaultError) {
            reportQuietly(error)
            false
        }
    }

    /** Save an added or edited entry. */
    fun saveVaultEntry(draft: VaultEntryDraft) {
        if (draft.id == null && draft.kind == VaultEntryKind.FILE) {
            // The document comes next, from the system's picker.
            pendingVaultFileAdd = draft
            return
        }
        try {
            when {
                // A file or folder entry is renamed, never rewritten: its
                // blob's key lives in the entry and must not be dropped.
                draft.id != null && draft.kind.holdsFile -> vault.rename(draft.id, draft.name, draft.shortcut)
                // An edit keeps the entry's kind; a new entry takes the one
                // chosen in the sheet.
                draft.id != null -> vault.save(id = draft.id, name = draft.name, shortcut = draft.shortcut, secret = draft.secret)
                else -> vault.save(id = null, name = draft.name, shortcut = draft.shortcut, secret = draft.secret, kind = draft.kind)
            }
            vault.touch()
            sounds.play(Cue.MATCH)
            announcer.say(if (draft.id == null) "Added to the vault" else "Vault entry saved", high = true)
        } catch (error: VaultError) {
            report(error)
        }
    }

    /** Delete the confirmed entry. There is no undo and no other copy. */
    fun confirmVaultDeletion() {
        val entry = pendingVaultDeletion ?: return
        pendingVaultDeletion = null
        try {
            vault.delete(entry.id)
            vault.touch()
            sounds.play(Cue.HIDE)
            announcer.say("Deleted from the vault", high = true)
        } catch (error: VaultError) {
            report(error)
        }
    }

    /** Activating an entry: decrypt it, put it on the clipboard, and get out
     * of the way so it can be pasted. */
    private fun copySecret(entry: VaultEntry) {
        // The vault may have auto-locked with this very list still on screen,
        // so this asks for the password and carries on rather than reporting
        // a failure the user can do nothing useful with.
        if (!vault.isUnlocked) {
            enterVaultMode()
            return
        }
        if (entry.kind.holdsFile) {
            // Not copied but saved somewhere the user picks; nothing is ever
            // decrypted into a temporary file.
            try {
                val original = vault.originalName(entry.id)
                val fileName = if (entry.kind == VaultEntryKind.FOLDER) "$original.zip" else original
                vault.touch()
                pendingVaultSave = VaultSaveRequest(entry, fileName)
            } catch (error: VaultError) {
                report(error)
            }
            return
        }
        try {
            // Worked out before the clipboard is touched, so a seed that will
            // not parse leaves the clipboard alone.
            val (secret, spoken) = if (entry.kind == VaultEntryKind.TOTP) {
                val code = vault.totpCode(entry.id)
                // The countdown is the point of saying anything at all: a code
                // with four seconds left is one to wait out rather than paste.
                code.code to "${entry.name}, code ${code.code.toList().joinToString(" ")}, ${code.secondsRemaining} seconds left"
            } else {
                vault.secret(entry.id) to "${entry.name} copied"
            }
            pasteboard.copySecret(secret)
            scheduleClipboardClear(settings.vaultClipboardSeconds)
            vault.touch()
            if (vault.locksOnUse) {
                vault.lock()
            }
            sounds.play(Cue.COPY)
            announcer.say(spoken, high = true)
        } catch (error: VaultError) {
            report(error)
        } catch (error: Totp.TotpError) {
            report(error)
        }
    }

    /** Write a file entry's contents (a folder entry's as a zip) to the
     * place the user picked. Returns false when it failed, so the caller can
     * remove the half-written document. */
    fun exportVaultFile(request: VaultSaveRequest, output: OutputStream): Boolean {
        pendingVaultSave = null
        if (!vault.isUnlocked) {
            enterVaultMode()
            return false
        }
        return try {
            output.use { vault.exportFile(request.entry.id, it) }
            vault.touch()
            sounds.play(Cue.MATCH)
            announcer.say("${request.fileName} saved", high = true)
            true
        } catch (error: Exception) {
            report(error)
            false
        }
    }

    /** Encrypt the picked document into the vault as a file entry under the
     * name and shortcut given in the sheet. The original stays where it is. */
    fun addVaultFile(draft: VaultEntryDraft, originalName: String, input: InputStream, length: Long?) {
        pendingVaultFileAdd = null
        if (!vault.isUnlocked) {
            enterVaultMode()
            return
        }
        try {
            input.use { vault.addFile(draft.name, draft.shortcut, originalName, it, length) }
            vault.touch()
            sounds.play(Cue.MATCH)
            announcer.say("$originalName added to the vault", high = true)
        } catch (error: Exception) {
            report(error)
        }
    }

    /** Take the secret back off the clipboard once it has had long enough to
     * be pasted, unless something else has been copied in the meantime. */
    private fun scheduleClipboardClear(seconds: Int) {
        clipboardClearJob?.cancel()
        if (seconds <= 0) {
            return
        }
        clipboardClearJob = scope.launch {
            delay(seconds * 1_000L)
            if (isActive) {
                pasteboard.clearSecretIfStillPresent()
            }
        }
    }

    /** Wipe the key once the vault has gone unused for long enough.
     *
     * This is what makes the timeout real rather than nominal: without it the
     * key would sit in this process until someone happened to open the vault
     * again. It locks silently: auto-locking happens while the user is off
     * doing something else, and interrupting that to report a background
     * event nobody asked about is worse than saying nothing. */
    private fun startAutoLock() {
        scope.launch {
            while (isActive) {
                delay(LOCK_CHECK_INTERVAL_MILLIS)
                // Someone typing a secret into the editor is using the vault,
                // even though nothing has been saved yet: locking under them
                // would throw away what they had typed when they pressed Save.
                if (vaultSheetIsOpen) {
                    vault.touch()
                } else {
                    vault.expire()
                }
            }
        }
    }

    /** Whether a sheet that needs the vault open is up. */
    private val vaultSheetIsOpen: Boolean
        get() = when (editor) {
            is EditorSheet.NewVaultEntry, is EditorSheet.EditVaultEntry, is EditorSheet.VaultChangePassword -> true
            else -> false
        }

    /** Called when the app comes back to the foreground. The sweep above
     * may have been throttled while the app was in the background; this
     * applies the same rule the moment it can matter again. */
    fun sceneBecameActive() {
        vault.expire()
    }

    /** Import a vault folder picked in the folder picker: the `vault` folder
     * from a desktop install, copied over as it is. Nothing is decrypted:
     * the same master password opens it here. */
    fun importVault(folder: VaultFolder) {
        try {
            val candidate = VaultImport.candidate(folder)
            // Replacing the key file would leave any entries already on this
            // device unopenable, so that case is confirmed rather than done.
            if (VaultImport.wouldReplaceExistingVault(directories.vault)) {
                pendingVaultImport = candidate
                return
            }
            finishVaultImport(candidate)
        } catch (error: Exception) {
            report(error)
        }
    }

    /** Go ahead with an import that replaces the vault on this device. */
    fun confirmVaultImport() {
        val candidate = pendingVaultImport ?: return
        pendingVaultImport = null
        finishVaultImport(candidate)
    }

    private fun finishVaultImport(candidate: VaultImport.Candidate) {
        try {
            val summary = VaultImport.write(candidate, directories.vault)
            // Whatever was open belonged to the vault that has just been
            // replaced; the imported one needs its own password.
            vault.lock()
            selectMode(Mode.VAULT)
            sounds.play(Cue.MATCH)
            announcer.say(summary.announcement, high = true)
        } catch (error: Exception) {
            report(error)
        }
    }

    /** A vault failure the user has to be told about, with an alert. */
    private fun report(error: Exception) {
        sounds.play(Cue.ERROR)
        vaultErrorMessage = error.message ?: "Something went wrong with the vault."
    }

    /** A vault failure that the sheet the user is looking at will show for
     * itself: a mistyped master password, above all, which is not worth an
     * alert when the field to try again in is right there. */
    private fun reportQuietly(error: Exception) {
        sounds.play(Cue.ERROR)
        announcer.say(error.message ?: "Something went wrong with the vault.", high = true)
    }

    /** An alarm rang while the app was on screen: the system notification is
     * held back, so replay the cue and speak it ourselves. Foreground timer
     * fires are already handled by the timer store's tick loop. */
    fun notificationArrivedInForeground(id: String) {
        val alarm = alarmStore.alarm(id) ?: return
        sounds.playAlert(alarm.sound, Cue.ALARM)
        val message = if (alarm.description.isEmpty()) alarm.title else "${alarm.title}: ${alarm.description}"
        announcer.say(message, high = true)
    }

    // Google Calendar

    /** Arriving in `%` mode: fetch the events, setting the script up first if
     * there is none yet. Cancelling the setup leaves the mode's "Set up
     * Google Calendar" row there to try again. */
    fun enterCalendarMode() {
        if (!settings.googleCalendarConfigured) {
            calendar = CalendarState.NotSetUp
            run(CalendarAction.SETUP)
            return
        }
        refreshCalendar(announce = true)
    }

    fun run(action: CalendarAction) {
        when (action) {
            CalendarAction.SETUP -> {
                // The script goes to the clipboard straight away, so the
                // steps in the sheet can start with pasting it.
                copyCalendarScript(announce = false)
                editor = EditorSheet.CalendarSetup
            }
            CalendarAction.REFRESH -> refreshCalendar(announce = true)
            CalendarAction.LOADING -> announcer.say("Still loading the calendar", high = true)
        }
    }

    /** The script to paste into Apps Script, carrying the secret this app
     * will present: the one already saved, so a script that is deployed
     * goes on working when only the URL is being corrected, or else a new
     * one. */
    fun calendarScript(): String {
        val token = settings.googleCalendarToken.ifEmpty {
            pendingCalendarToken ?: UUID.randomUUID().toString().replace("-", "").also { pendingCalendarToken = it }
        }
        return GoogleCalendarClient.script(calendarScriptTemplate(), token)
    }

    fun copyCalendarScript(announce: Boolean = true) {
        pasteboard.copy(calendarScript())
        if (announce) {
            sounds.play(Cue.COPY)
            announcer.say("Script copied", high = true)
        }
    }

    /** The web app URL came back from the setup sheet: keep it, with the
     * secret written into the script, and fetch the calendar. */
    fun finishCalendarSetup(url: String) {
        val token = settings.googleCalendarToken.ifEmpty {
            pendingCalendarToken ?: UUID.randomUUID().toString().replace("-", "")
        }
        try {
            settings = SettingsStore.update(
                directories.documents,
                mapOf(
                    AppSettings.KEY_GOOGLE_CALENDAR_URL to url.trim(),
                    AppSettings.KEY_GOOGLE_CALENDAR_TOKEN to token,
                ),
            )
            pendingCalendarToken = null
        } catch (error: Exception) {
            sounds.play(Cue.ERROR)
            calendarAlert = "Google Calendar" to "The settings could not be saved: ${error.message ?: "unknown error"}"
            return
        }
        refreshCalendar(announce = true)
    }

    private fun calendarClient(): GoogleCalendarClient =
        GoogleCalendarClient(settings.googleCalendarUrl, settings.googleCalendarToken)

    /** Fetch the events again in the background. The list says it is loading
     * meanwhile, and the result is announced when it lands (if [announce]),
     * unless the user has moved on to another mode, in which case it is only
     * kept for next time. */
    fun refreshCalendar(announce: Boolean) {
        if (!settings.googleCalendarConfigured) {
            calendar = CalendarState.NotSetUp
            return
        }
        calendarJob?.cancel()
        calendar = CalendarState.Loading
        val client = calendarClient()
        calendarJob = scope.launch {
            val result = try {
                CalendarState.Loaded(withContext(ioDispatcher) { client.upcoming() })
            } catch (error: GoogleCalendarClient.CalendarException) {
                CalendarState.Failed(error.message ?: "Unknown error.")
            }
            calendar = result
            // A title or day being typed owns the user's attention; the list
            // catches up quietly underneath.
            val busy = editor is EditorSheet.NewCalendarEvent || editor is EditorSheet.EditCalendarEvent
            if (!announce || mode != Mode.CALENDAR || busy) {
                return@launch
            }
            when (result) {
                is CalendarState.Loaded -> announcer.say(
                    "${result.events.size} events in the next ${CalendarDates.DAYS_AHEAD} days",
                    high = true,
                )
                is CalendarState.Failed -> {
                    sounds.play(Cue.ERROR)
                    announcer.say(result.reason, high = true)
                }
                else -> Unit
            }
        }
    }

    /** Add an event (when [event] is null) or rename and move [event]. Every
     * new event starts at 8:00, so the calendar's own reminder is what does
     * the notifying. */
    fun saveCalendarEvent(event: CalendarEvent?, title: String, date: LocalDate) {
        val client = calendarClient()
        val trimmed = title.trim()
        sounds.play(Cue.RUN)
        announcer.say(if (event == null) "Adding the event" else "Changing the event", high = true)
        scope.launch {
            val failure = try {
                withContext(ioDispatcher) {
                    if (event == null) client.add(trimmed, date) else client.update(event, trimmed, date)
                }
                null
            } catch (error: GoogleCalendarClient.CalendarException) {
                error
            }
            if (failure != null) {
                sounds.play(Cue.ERROR)
                calendarAlert = (if (event == null) "Event not added" else "Event not changed") to
                    (failure.message ?: "Unknown error.")
                return@launch
            }
            sounds.play(Cue.MATCH)
            val day = CalendarDates.dayLabel(date, LocalDate.now())
            announcer.say(if (event == null) "$trimmed added for $day" else "$trimmed is now on $day", high = true)
            // Quietly: the sentence above is the one worth hearing.
            if (mode == Mode.CALENDAR) {
                refreshCalendar(announce = false)
            }
        }
    }

    /** The calendar's events, soonest first. With nothing typed, a row saying
     * how the fetch is going leads them, when there is anything to say.
     * Typing searches the events alone. */
    private fun calendarResults(search: String): Built {
        val today = LocalDate.now()
        val events = when (val state = calendar) {
            is CalendarState.NotSetUp ->
                return Built(listOf(calendarActionItem("Set up Google Calendar", CalendarAction.SETUP)), false)
            is CalendarState.Loaded -> state.events
            is CalendarState.Loading, is CalendarState.Failed -> emptyList()
        }
        val items = events.map { event ->
            ResultItem(
                id = "event-${event.id}-${event.startKey}",
                label = CalendarDates.eventLabel(event, today),
                kind = ResultItem.Kind.CalendarEvent(event),
            )
        }
        if (search.isNotEmpty()) {
            return Built(SearchScorer.fuzzySearch(search, items) { it.label }, false)
        }
        val rows = ArrayList<ResultItem>()
        when (val state = calendar) {
            is CalendarState.Loading -> rows.add(calendarActionItem("Loading the calendar", CalendarAction.LOADING))
            is CalendarState.Loaded -> if (state.events.isEmpty()) {
                rows.add(
                    calendarActionItem(
                        "Nothing on the calendar in the next ${CalendarDates.DAYS_AHEAD} days",
                        CalendarAction.REFRESH,
                    ),
                )
            }
            is CalendarState.Failed -> {
                rows.add(
                    calendarActionItem(
                        "Could not read the calendar: ${state.reason} Activate to try again.",
                        CalendarAction.REFRESH,
                    ),
                )
                rows.add(calendarActionItem("Set up Google Calendar again", CalendarAction.SETUP))
            }
            else -> Unit
        }
        rows.addAll(items)
        return Built(rows, false)
    }

    private fun calendarActionItem(label: String, action: CalendarAction) =
        ResultItem(id = "calendar-${action.name}", label = label, kind = ResultItem.Kind.CalendarAction(action))

    // Building results

    private class Built(val items: List<ResultItem>, val exactShortcutHit: Boolean)

    private fun buildResults(): Built {
        val search = query.lowercase()
        return when (mode) {
            Mode.COMMANDS -> commandResults(search)
            Mode.SNIPPETS -> snippetResults(search)
            Mode.EMOJI -> {
                val entries = emojiRanker.search(emojiLanguage, search)
                // The row shows the name only, never the glyph, which a screen
                // reader would speak twice.
                val items = entries.take(EMOJI_LIMIT).map { entry ->
                    ResultItem(id = entry.emoji, label = entry.name, kind = ResultItem.Kind.Emoji(entry))
                }
                Built(items, false)
            }
            Mode.TIMERS -> {
                @Suppress("UNUSED_VARIABLE")
                val tick = timerStore.tickCount
                val timers = SearchScorer.fuzzySearch(search, timerStore.timers) { it.title }
                val items = timers.map { timer ->
                    ResultItem(id = timer.id, label = timerStore.label(timer), kind = ResultItem.Kind.Timer(timer))
                }
                Built(items, false)
            }
            Mode.ALARMS -> {
                val alarms = SearchScorer.fuzzySearch(search, alarmStore.alarms) { it.title }
                val items = alarms.map { alarm ->
                    ResultItem(id = alarm.id, label = alarm.label, kind = ResultItem.Kind.Alarm(alarm))
                }
                Built(items, false)
            }
            Mode.VAULT -> vaultResults(search)
            Mode.CALENDAR -> calendarResults(search)
        }
    }

    /** The encrypted vault: a single row while locked, the entry names once
     * open.
     *
     * Entry rows carry names and shortcuts only, never a secret. Searching
     * behaves like every other mode (exact shortcut wins, then fuzzy), and
     * the action rows are appended only when nothing is typed, so they never
     * come between the user and the entry they are looking for. */
    private fun vaultResults(search: String): Built {
        if (!vault.isUnlocked) {
            // Nothing to search until the key is in memory, so the typed text
            // is ignored rather than filtering the one row away.
            val action = if (vault.isNew) VaultAction.CREATE else VaultAction.UNLOCK
            return Built(listOf(vaultActionItem(action)), false)
        }
        val entries = vault.entries
        SearchScorer.exactShortcutMatch(search, entries) { it.shortcut }?.let { hit ->
            return Built(listOf(vaultItem(hit)), true)
        }
        val items = SearchScorer.fuzzySearch(search, entries) { it.name }.map(::vaultItem).toMutableList()
        if (search.isEmpty()) {
            if (entries.isEmpty()) {
                items.add(vaultActionItem(VaultAction.ADD))
            }
            items.add(vaultActionItem(VaultAction.LOCK))
            items.add(vaultActionItem(VaultAction.CHANGE_PASSWORD))
        }
        return Built(items, false)
    }

    private fun vaultItem(entry: VaultEntry) =
        ResultItem(id = entry.id, label = entry.label, kind = ResultItem.Kind.VaultEntry(entry))

    private fun vaultActionItem(action: VaultAction) =
        ResultItem(id = "action-${action.id}", label = action.label, kind = ResultItem.Kind.VaultAction(action))

    private fun commandResults(search: String): Built {
        val visible = commandsStore.visible
        SearchScorer.exactShortcutMatch(search, visible) { it.command.shortcut }?.let { hit ->
            return Built(listOf(commandItem(hit)), true)
        }
        val matched = SearchScorer.fuzzySearch(search, visible) { it.command.name }
        return Built(matched.map(::commandItem), false)
    }

    private fun commandItem(visible: CommandsStore.VisibleCommand): ResultItem {
        val shortcut = visible.command.shortcut ?: ""
        val label = if (shortcut.isEmpty()) visible.command.name else "${visible.command.name} ($shortcut)"
        return ResultItem(
            id = visible.command.id,
            label = label,
            kind = ResultItem.Kind.Command(visible.command, visible.url),
        )
    }

    private fun snippetResults(search: String): Built {
        val snippets = snippetsStore.snippets
        SearchScorer.exactShortcutMatch(search, snippets) { it.shortcut }?.let { hit ->
            return Built(listOf(snippetItem(hit)), true)
        }
        val matched = SearchScorer.fuzzySearch(search, snippets) { it.searchKey }
        return Built(matched.map(::snippetItem), false)
    }

    private fun snippetItem(snippet: Snippet): ResultItem {
        val collapsed = snippet.content.replace("\n", " ").trim()
        return ResultItem(
            id = snippet.id,
            label = "$collapsed (${snippet.shortcut})",
            kind = ResultItem.Kind.Snippet(snippet),
        )
    }

    // Announcements

    /** The desktop narration: the first result plus how many more there are.
     * Debounced so fast typing does not queue a stack of stale speech; an
     * exact shortcut hit speaks immediately because it is action-ready. */
    private fun scheduleAnnouncement(built: Built, immediate: Boolean) {
        announceJob?.cancel()
        if (query.isEmpty()) {
            return
        }
        val text = when {
            built.items.isEmpty() -> "no results"
            built.items.size == 1 -> built.items[0].label
            else -> {
                val first = built.items[0].label
                "$first, ${built.items.size} search results shown, use down arrow to access more results"
            }
        }
        if (immediate) {
            announcer.say(text)
            return
        }
        announceJob = scope.launch {
            delay(ANNOUNCE_DEBOUNCE_MILLIS)
            if (isActive) {
                announcer.say(text)
            }
        }
    }

    companion object {
        /** Emoji results are capped like the desktop's EMOJI_LIMIT. */
        private const val EMOJI_LIMIT = 200

        /** How often the auto-lock sweep looks at the clock. The deadline is
         * in minutes, so there is nothing to gain from waking more often. */
        private const val LOCK_CHECK_INTERVAL_MILLIS = 5_000L

        private const val ANNOUNCE_DEBOUNCE_MILLIS = 250L
    }
}
