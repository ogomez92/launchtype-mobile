package com.oriolgomez.launchtype

import android.app.Application
import android.util.Log
import com.oriolgomez.launchtype.crypto.NativeArgon2
import com.oriolgomez.launchtype.notifications.AndroidNotificationScheduler
import com.oriolgomez.launchtype.search.EmojiCatalog
import com.oriolgomez.launchtype.search.EmojiRanker
import com.oriolgomez.launchtype.services.AndroidAnnouncer
import com.oriolgomez.launchtype.services.AndroidPasteboard
import com.oriolgomez.launchtype.services.AndroidSoundPlayer
import com.oriolgomez.launchtype.storage.AlarmStore
import com.oriolgomez.launchtype.storage.AppDirectories
import com.oriolgomez.launchtype.storage.CommandsStore
import com.oriolgomez.launchtype.storage.SeedData
import com.oriolgomez.launchtype.storage.SettingsStore
import com.oriolgomez.launchtype.storage.SnippetsStore
import com.oriolgomez.launchtype.storage.TimerStore
import com.oriolgomez.launchtype.vault.VaultSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.util.Locale

/**
 * Owns the model for the life of the process, so timers keep counting and
 * the vault's idle sweep keeps running while the launcher is off screen,
 * and so an alarm firing into a cold process finds the stores it needs.
 */
class LaunchtypeApp : Application() {
    lateinit var model: AppModel
        private set
    lateinit var announcer: AndroidAnnouncer
        private set
    lateinit var scheduler: AndroidNotificationScheduler
        private set

    /** Whether the launcher is on screen. Decides whether a firing timer or
     * alarm is spoken by the app itself or posted as a notification. */
    @Volatile
    var isInForeground: Boolean = false

    override fun onCreate() {
        super.onCreate()
        val directories = AppDirectories(
            documents = File(filesDir, "Documents"),
            cache = File(cacheDir, "launchtype"),
        )
        try {
            assets.open("seed.zip").use {
                SeedData.seedIfNeeded(it, directories.documents) { path, error ->
                    Log.w("Launchtype", "seed file $path could not be written", error)
                }
            }
        } catch (error: Exception) {
            // No seed, no seeding: the app simply starts empty.
            Log.w("Launchtype", "seeding the bundled data failed", error)
        }
        val settings = SettingsStore.load(directories.documents)
        announcer = AndroidAnnouncer(this)
        val sounds = AndroidSoundPlayer(this, directories.sounds, settings.enableSounds)
        scheduler = AndroidNotificationScheduler(this, directories.sounds)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val catalog = EmojiCatalog { assets.open("emoji.txt") }
        model = AppModel(
            initialSettings = settings,
            directories = directories,
            sounds = sounds,
            announcer = announcer,
            pasteboard = AndroidPasteboard(this),
            commandsStore = CommandsStore(directories.documents, settings.commandsFile, settings.commandSortByUses),
            snippetsStore = SnippetsStore(directories.snippets),
            timerStore = TimerStore(directories.documents, sounds, announcer, scheduler, scope) { isInForeground },
            alarmStore = AlarmStore(directories.documents, scheduler),
            // Nothing is read or decrypted here: the vault is a locked door
            // until the user goes to `*` mode and gives it the master password.
            vault = VaultSession(directories.vault, settings.vaultLockMinutes, stretcher = NativeArgon2()),
            emojiRanker = EmojiRanker(catalog),
            emojiLanguage = settings.emojiLanguage(Locale.getDefault().language),
            scope = scope,
            calendarScriptTemplate = { assets.open("google-calendar.gs").use { it.readBytes().toString(Charsets.UTF_8) } },
        )
    }
}
