package com.oriolgomez.launchtype.model

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/**
 * The subset of `settings.json` this port reads. The file is shared with the
 * desktop app, so when this app does write it (setting up Google Calendar)
 * it goes through [com.oriolgomez.launchtype.storage.SettingsStore.update],
 * which changes only the keys it is given and leaves the desktop's own keys
 * exactly as they were.
 */
data class AppSettings(
    val enableSounds: Boolean = true,
    val commandSortByUses: Boolean = false,
    val commandsFile: String = "commands.json",
    val language: String = "system",
    /** Minutes the encrypted vault stays unlocked without being used before
     * its key is dropped. 0 additionally re-locks it the moment a secret has
     * been copied, so the master password is asked for every single time. */
    val vaultLockMinutes: Int = DEFAULT_VAULT_LOCK_MINUTES,
    /** Seconds after which a copied vault secret leaves the clipboard,
     * provided nothing else has been copied since. 0 never clears. */
    val vaultClipboardSeconds: Int = DEFAULT_VAULT_CLIPBOARD_SECONDS,
    /** Google Calendar mode (`%`): the web app URL of the user's own Apps
     * Script, and the secret written into that script. Shared with the
     * desktop, so a backup that brings them along needs no second setup. */
    val googleCalendarUrl: String = "",
    val googleCalendarToken: String = "",
    /** The order typed dates are read in: [DATE_FORMAT_US] (`20251001`) or
     * [DATE_FORMAT_EU] (`20150110`). Anything else reads as US, as it does on
     * the desktop. */
    val dateFormat: String = DATE_FORMAT_US,
) {
    /** Whether typed dates put the day before the month. */
    val dayFirst: Boolean get() = dateFormat == DATE_FORMAT_EU

    /** True once Google Calendar mode has a script to talk to. */
    val googleCalendarConfigured: Boolean
        get() = googleCalendarUrl.isNotBlank() && googleCalendarToken.isNotEmpty()

    /** The emoji table language: an explicit `en`/`es`, or the device
     * language when set to `system`. */
    fun emojiLanguage(deviceLanguage: String): String =
        if (language == "system") (if (deviceLanguage == "es") "es" else "en") else language

    companion object {
        /** Long enough to look several secrets up in one sitting, short enough
         * that walking away from the device closes the vault behind you. */
        const val DEFAULT_VAULT_LOCK_MINUTES = 5

        /** Long enough to switch apps and paste, short enough that a password
         * is not still on the clipboard an hour later. */
        const val DEFAULT_VAULT_CLIPBOARD_SECONDS = 30

        const val DATE_FORMAT_US = "us"
        const val DATE_FORMAT_EU = "eu"

        /** The `settings.json` keys this app writes. */
        const val KEY_GOOGLE_CALENDAR_URL = "google_calendar_url"
        const val KEY_GOOGLE_CALENDAR_TOKEN = "google_calendar_token"

        fun fromJson(json: JsonObject): AppSettings = AppSettings(
            enableSounds = json.optionalBoolean("enable_sounds") ?: true,
            commandSortByUses = json.optionalBoolean("command_sort_by_uses") ?: false,
            commandsFile = json.optionalString("commands_file") ?: "commands.json",
            language = json.optionalString("language") ?: "system",
            // A settings.json written before the vault existed must not read
            // as "never lock" / "never clear the clipboard".
            vaultLockMinutes = json.optionalInt("vault_lock_minutes") ?: DEFAULT_VAULT_LOCK_MINUTES,
            vaultClipboardSeconds = json.optionalInt("vault_clipboard_seconds") ?: DEFAULT_VAULT_CLIPBOARD_SECONDS,
            googleCalendarUrl = json.optionalString(KEY_GOOGLE_CALENDAR_URL) ?: "",
            googleCalendarToken = json.optionalString(KEY_GOOGLE_CALENDAR_TOKEN) ?: "",
            dateFormat = json.optionalString("date_format") ?: DATE_FORMAT_US,
        )

        /** Throws when [text] is not a JSON object or a known key has the wrong type. */
        fun decode(text: String): AppSettings = fromJson(Json.parseToJsonElement(text).jsonObject)

        private fun JsonObject.optionalBoolean(key: String): Boolean? {
            val element = this[key] ?: return null
            return (element as? JsonPrimitive)?.booleanOrNull ?: throw SerializationException("$key is not a boolean")
        }

        private fun JsonObject.optionalInt(key: String): Int? {
            val element = this[key] ?: return null
            return (element as? JsonPrimitive)?.intOrNull ?: throw SerializationException("$key is not a number")
        }
    }
}
