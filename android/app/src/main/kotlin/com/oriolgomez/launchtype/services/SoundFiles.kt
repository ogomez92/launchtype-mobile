package com.oriolgomez.launchtype.services

import java.io.File

/**
 * Where a stored sound name points inside `Documents/sounds`.
 *
 * The desktop keeps its alert sounds in folders of their own and stores the
 * name relative to `sounds/` ("timers/bright-bell.wav", "stopwatch/mini-gong.wav"),
 * while older files and the cues are bare names at the top. Both are honoured:
 * the path as written first, then the bare name at the top, then the bare
 * name in any of the alert folders.
 */
object SoundFiles {
    /** The desktop's alert sound folders, in the order a bare name is looked
     * for in them. */
    val ALERT_FOLDERS = listOf("timers", "alarms", "stopwatch")

    fun resolve(soundsDirectory: File, name: String?): File? {
        if (name.isNullOrBlank()) {
            return null
        }
        val parts = name.split('/', '\\').filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.any { it == ".." || it == "." }) {
            return null
        }
        val asWritten = File(soundsDirectory, parts.joinToString(File.separator))
        if (asWritten.isFile) {
            return asWritten
        }
        val fileName = parts.last()
        val atTop = File(soundsDirectory, fileName)
        if (atTop.isFile) {
            return atTop
        }
        return ALERT_FOLDERS.map { File(File(soundsDirectory, it), fileName) }.firstOrNull { it.isFile }
    }

    /** The sounds in one of the alert folders, as the names `timers.json` and
     * `alarms.json` store ("timers/bright-bell.wav"), sorted by name. */
    fun catalog(soundsDirectory: File, folder: String): List<String> =
        File(soundsDirectory, folder).listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".") }
            ?.map { "$folder/${it.name}" }
            ?.sorted()
            ?: emptyList()

    /** "timers/bright-bell-ascension.wav" read as "bright bell ascension". */
    fun displayName(name: String): String =
        name.substringAfterLast('/').substringBeforeLast('.').replace('-', ' ').replace('_', ' ')
}
