package com.oriolgomez.launchtype.model

/**
 * One emoji from the bundled CLDR table: the characters to copy, the name a
 * screen reader gives it, and pre-folded keys the ranker matches against.
 */
data class EmojiEntry(
    /** The exact character sequence to put on the clipboard. */
    val emoji: String,
    /** CLDR's short name: what a screen reader calls this emoji. */
    val name: String,
    /** Folded [name], for matching a folded query. */
    val nameKey: String,
    /** Folded, space-separated keywords. Searched but never shown. */
    val keywordsKey: String,
) {
    val id: String get() = emoji
}
