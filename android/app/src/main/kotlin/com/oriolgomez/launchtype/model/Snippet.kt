package com.oriolgomez.launchtype.model

/**
 * One text snippet: a file in `snippets/` whose name (up to the first dot,
 * lowercased) is the shortcut and whose body is what gets copied.
 */
data class Snippet(
    /** The file name, unique within the folder. */
    val fileName: String,
    val content: String,
) {
    val shortcut: String = fileName.substringBefore('.').lowercase()

    val id: String get() = fileName

    /** What fuzzy search runs over: shortcut then contents, like the desktop. */
    val searchKey: String get() = "$shortcut $content"
}
