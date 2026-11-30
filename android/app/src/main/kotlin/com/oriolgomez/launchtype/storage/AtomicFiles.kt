package com.oriolgomez.launchtype.storage

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Whole-file writes that never leave a half-written data file behind. */
object AtomicFiles {
    @Throws(IOException::class)
    fun write(file: File, data: ByteArray) {
        val parent = file.parentFile
        if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
            throw IOException("${parent.path} could not be created.")
        }
        val temporary = File(parent, ".${file.name}.tmp")
        temporary.writeBytes(data)
        try {
            Files.move(
                temporary.toPath(), file.toPath(),
                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (error: AtomicMoveNotSupportedException) {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    @Throws(IOException::class)
    fun write(file: File, text: String) = write(file, text.toByteArray(Charsets.UTF_8))

    /**
     * The streaming form, for files too big to hold in memory (a vault
     * blob): [fill] writes the contents to a hidden temporary beside [file],
     * which is synced and only then moved into place. If [fill] throws, the
     * temporary is deleted and [file] is left exactly as it was.
     */
    @Throws(IOException::class)
    fun write(file: File, fill: (OutputStream) -> Unit) {
        val parent = file.parentFile
        if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
            throw IOException("${parent.path} could not be created.")
        }
        val temporary = File(parent, ".${file.name}.tmp")
        try {
            FileOutputStream(temporary).use { stream ->
                fill(stream)
                stream.flush()
                stream.fd.sync()
            }
            try {
                Files.move(
                    temporary.toPath(), file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (error: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (error: Throwable) {
            temporary.delete()
            throw error
        }
    }
}
