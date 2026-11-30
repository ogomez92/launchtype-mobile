package com.oriolgomez.launchtype.storage

import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * First-launch seeding. The bundled desktop data arrives as one zip and is
 * copied into Documents item by item (a top-level file, or a whole folder
 * such as `snippets/`), never overwriting an item the user already has, so
 * a partially customized install survives updates.
 */
object SeedData {
    fun seedIfNeeded(seedZip: InputStream, documents: File, onError: ((String, Exception) -> Unit)? = null) {
        documents.mkdirs()
        val existing = documents.list()?.toSet() ?: emptySet()
        ZipInputStream(seedZip).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val path = entry.name.trimStart('/')
                val components = path.split('/').filter { it.isNotEmpty() }
                if (entry.isDirectory || components.isEmpty() || components.any { it == ".." }) {
                    zip.closeEntry()
                    continue
                }
                if (components.first() in existing) {
                    // The user already has this file or folder; leave it alone.
                    zip.closeEntry()
                    continue
                }
                val destination = File(documents, components.joinToString("/"))
                destination.parentFile?.mkdirs()
                try {
                    AtomicFiles.write(destination, zip.readBytes())
                } catch (error: Exception) {
                    // A single unwritable seed file must not stop the rest.
                    onError?.invoke(path, error)
                }
                zip.closeEntry()
            }
        }
    }
}
