package com.oriolgomez.launchtype.storage

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oriolgomez.launchtype.commands.CommandUrl
import com.oriolgomez.launchtype.model.Command
import com.oriolgomez.launchtype.model.CommandsFile
import java.io.File

/**
 * The commands file: loads the one `settings.commands_file` names, exposes
 * the URL-launchable subset in display order, and persists run counts.
 */
class CommandsStore(
    documents: File,
    fileName: String,
    private val sortByUses: Boolean,
) {
    /** A command that survived the phone filter, paired with the URL it opens. */
    data class VisibleCommand(val command: Command, val url: String) {
        val id: String get() = command.id
    }

    private val file = File(documents, fileName)

    var contents: CommandsFile by mutableStateOf(CommandsFile())
        private set

    /** URL-launchable commands in display order: file order ("last modified"),
     * or stable descending run count when the setting asks for it. */
    var visible: List<VisibleCommand> by mutableStateOf(emptyList())
        private set

    init {
        reload()
    }

    /** Re-read the file from disk, after a backup import replaced it. */
    fun reload() {
        contents = try {
            if (file.isFile) CommandsFile.decode(file.readText(Charsets.UTF_8)) else CommandsFile()
        } catch (error: Exception) {
            CommandsFile()
        }
        rebuildVisible()
    }

    fun recordRun(id: String) {
        contents = contents.recordRun(id)
        save()
    }

    /** Add a new command or replace an edited one, keyed by id. */
    fun upsert(command: Command) {
        contents = contents.upsert(command)
        save()
    }

    fun delete(id: String) {
        contents = contents.remove(id)
        save()
    }

    private fun save() {
        try {
            AtomicFiles.write(file, contents.encode())
        } catch (error: Exception) {
            // Silent, like the desktop: the in-memory state is still right.
        }
        rebuildVisible()
    }

    private fun rebuildVisible() {
        val launchable = contents.commands.mapNotNull { command ->
            CommandUrl.launchUrl(command)?.let { VisibleCommand(command, it) }
        }
        visible = if (sortByUses) {
            // Stable: equal run counts keep file order.
            launchable.withIndex()
                .sortedWith(compareBy({ -(it.value.command.runCount ?: 0) }, { it.index }))
                .map { it.value }
        } else {
            launchable
        }
    }
}
