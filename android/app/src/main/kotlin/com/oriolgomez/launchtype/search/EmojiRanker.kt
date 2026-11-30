package com.oriolgomez.launchtype.search

import com.oriolgomez.launchtype.model.EmojiEntry

/**
 * The tiered emoji ranker, an exact port of the desktop `emoji::search`.
 * It deliberately does not use [SearchScorer]: that scorer is tuned for short
 * command names and pays most for a match near the start, which buries emoji
 * whose match lives deep in a keyword list.
 */
class EmojiRanker(private val catalog: EmojiCatalog) {
    /** The emoji [query] describes, best match first. An empty query is every
     * emoji, in palette order. */
    fun search(language: String, query: String): List<EmojiEntry> {
        val table = catalog.table(language)
        val folded = TextFolding.fold(query).trim()
        if (folded.isEmpty()) {
            return table
        }
        // Shorter name first within a tier (the plainer, more canonical
        // emoji); exact ties keep palette order.
        return table.withIndex()
            .mapNotNull { (index, entry) ->
                rank(entry, folded)?.let { tier -> Ranked(tier, entry.name.length, index, entry) }
            }
            .sortedWith(compareBy({ it.tier }, { it.length }, { it.index }))
            .map { it.entry }
    }

    private class Ranked(val tier: Int, val length: Int, val index: Int, val entry: EmojiEntry)

    /** How well [query] (already folded and trimmed) describes [entry], as a
     * tier where lower is better, or null for no match at all. */
    private fun rank(entry: EmojiEntry, query: String): Int? {
        if (entry.nameKey == query) {
            return 0
        }
        if (startsAWord(entry.nameKey, query)) {
            return 1
        }
        if (entry.nameKey.contains(query)) {
            return 2
        }
        if (startsAWord(entry.keywordsKey, query)) {
            return 3
        }
        if (entry.keywordsKey.contains(query)) {
            return 4
        }
        // Last resort, for a description whose words are spread across the
        // name and the keywords ("crying cat", "red car").
        val allWordsFound = query.split(' ').filter { it.isNotEmpty() }.all { word ->
            entry.nameKey.contains(word) || entry.keywordsKey.contains(word)
        }
        return if (allWordsFound) 5 else null
    }

    /** Whether any word of [text] starts with [prefix], so that "heart" finds
     * "red heart" and "laugh" finds "rolling on the floor laughing". */
    private fun startsAWord(text: String, prefix: String): Boolean =
        text.split(' ').any { it.startsWith(prefix) }
}
