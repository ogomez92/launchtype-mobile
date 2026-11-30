package com.oriolgomez.launchtype.search

/**
 * Fuzzy subsequence search: an exact port of the desktop app's
 * `launchtype-core/src/search.rs` (itself a port of the original Python).
 * Scores must stay numerically identical; the unit tests assert ground-truth
 * values captured from the Rust implementation.
 */
object SearchScorer {
    private val wordBoundaries = setOf(' ', '-', '_', '.', '/', '\\')

    /**
     * Check whether [search] is a subsequence of [target].
     *
     * Returns the score on match (lower is better), null otherwise. An empty
     * search string matches everything with score 0.
     *
     * Scoring:
     * - spread penalty: distance between first and last matched positions
     * - word-boundary bonus: -10 for a match at position 0, -5 after ` -_./\`
     * - early-match bonus: + first position * 0.5
     */
    fun subsequenceMatch(search: String, target: String): Double? {
        if (search.isEmpty()) {
            return 0.0
        }

        // Spaces are stripped from the search string for more flexible matching.
        val searchChars = search.lowercase().filter { it != ' ' }
        val targetChars = target.lowercase()

        val matchPositions = ArrayList<Int>(searchChars.length)
        var searchIndex = 0
        for ((targetIndex, character) in targetChars.withIndex()) {
            if (searchIndex >= searchChars.length) {
                break
            }
            if (searchChars[searchIndex] == character) {
                matchPositions.add(targetIndex)
                searchIndex += 1
            }
        }

        if (searchIndex < searchChars.length) {
            return null
        }

        var score = 0.0

        if (matchPositions.size > 1) {
            score += (matchPositions.last() - matchPositions.first()).toDouble()
        }

        for (position in matchPositions) {
            if (position == 0) {
                score -= 10.0
            } else if (targetChars[position - 1] in wordBoundaries) {
                score -= 5.0
            }
        }

        matchPositions.firstOrNull()?.let { first ->
            score += first * 0.5
        }

        return score
    }

    /** Filter and rank [items] by subsequence match on `key(item)`. An empty
     * search returns the items unchanged. Ties keep insertion order. */
    fun <T> fuzzySearch(search: String, items: List<T>, key: (T) -> String): List<T> {
        if (search.isEmpty()) {
            return items
        }
        return items.withIndex()
            .mapNotNull { (index, item) ->
                subsequenceMatch(search, key(item))?.let { score -> Triple(score, index, item) }
            }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .map { it.third }
    }

    /** The single item whose shortcut equals [search] case-insensitively, if
     * any: an exact shortcut hit short-circuits fuzzy search entirely. */
    fun <T> exactShortcutMatch(search: String, items: List<T>, shortcut: (T) -> String?): T? {
        val lowered = search.lowercase()
        if (lowered.isEmpty()) {
            return null
        }
        return items.firstOrNull { item ->
            val value = shortcut(item)
            !value.isNullOrEmpty() && value.lowercase() == lowered
        }
    }
}
