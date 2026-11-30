package com.oriolgomez.launchtype.storage

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oriolgomez.launchtype.model.Snippet
import com.oriolgomez.launchtype.vars.PlaceholdersFile
import java.io.File

/**
 * Loads every file in `Documents/snippets` as a snippet: the file name up to
 * the first dot (lowercased) is the shortcut, the body is what gets copied.
 */
class SnippetsStore(private val directory: File) {
    var snippets: List<Snippet> by mutableStateOf(emptyList())
        private set

    init {
        reload()
    }

    /** Whether another snippet already owns this shortcut. Editors use this
     * to refuse a save that would silently overwrite a different file. */
    fun isShortcutTaken(shortcut: String, excluding: Snippet?): Boolean =
        snippets.any { it.shortcut == shortcut && it.fileName != excluding?.fileName }

    /** Write a snippet. [original] null means a new file; a changed shortcut
     * renames by deleting the old file and writing `<shortcut>.txt`. */
    fun save(shortcut: String, content: String, original: Snippet?) {
        directory.mkdirs()
        val fileName = if (original != null && original.shortcut == shortcut) {
            original.fileName
        } else {
            if (original != null) {
                File(directory, original.fileName).delete()
            }
            "$shortcut.txt"
        }
        try {
            AtomicFiles.write(File(directory, fileName), content)
        } catch (error: Exception) {
            // Silent, like the desktop.
        }
        reload()
    }

    fun delete(snippet: Snippet) {
        File(directory, snippet.fileName).delete()
        reload()
    }

    fun reload() {
        directory.mkdirs()
        // placeholders.json shares this folder but is not a snippet (as on desktop).
        val files = directory.listFiles()?.filter {
            it.isFile && !it.name.startsWith(".") && !it.name.equals(PlaceholdersFile.FILE_NAME, ignoreCase = true)
        } ?: emptyList()
        snippets = files
            .sortedBy { it.name }
            .mapNotNull { file ->
                val content = try {
                    file.readText(Charsets.UTF_8)
                } catch (error: Exception) {
                    return@mapNotNull null
                }
                Snippet(fileName = file.name, content = content)
            }
    }
}
