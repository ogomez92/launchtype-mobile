package com.oriolgomez.launchtype.vault

import android.content.ContentResolver
import androidx.documentfile.provider.DocumentFile
import java.io.IOException
import java.io.InputStream

/** [VaultFolder] over a folder the user picked with the system folder picker. */
class DocumentVaultFolder(
    private val resolver: ContentResolver,
    private val tree: DocumentFile,
) : VaultFolder {
    private val children: List<DocumentFile> by lazy { tree.listFiles().toList() }

    override fun fileNames(): List<String> =
        children.filter { it.isFile }.mapNotNull { it.name }

    override fun read(name: String): ByteArray? {
        val file = children.firstOrNull { it.isFile && it.name == name } ?: return null
        val stream = resolver.openInputStream(file.uri) ?: throw IOException("$name could not be read.")
        return stream.use { it.readBytes() }
    }

    override fun open(name: String): InputStream? {
        val file = children.firstOrNull { it.isFile && it.name == name } ?: return null
        return resolver.openInputStream(file.uri) ?: throw IOException("$name could not be read.")
    }

    override fun child(name: String): VaultFolder? {
        val folder = children.firstOrNull { it.isDirectory && it.name == name } ?: return null
        return DocumentVaultFolder(resolver, folder)
    }
}
