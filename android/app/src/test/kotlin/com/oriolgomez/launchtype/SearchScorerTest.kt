package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.search.SearchScorer
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Ground-truth scores captured from the Rust implementation (which itself
 * asserts bit-identical scores against the original Python). */
class SearchScorerTest {
    @Test
    fun groundTruthScores() {
        assertEquals(-7.0, SearchScorer.subsequenceMatch("gwe", "google website"))
        assertEquals(-8.0, SearchScorer.subsequenceMatch("gw", "google website"))
        assertEquals(-7.0, SearchScorer.subsequenceMatch("goog", "google website"))
        assertEquals(0.5, SearchScorer.subsequenceMatch("web", "google website"))
        assertEquals(5.0, SearchScorer.subsequenceMatch("code", "visual studio code"))
        assertEquals(-1.0, SearchScorer.subsequenceMatch("vsc", "visual studio code"))
        assertNull(SearchScorer.subsequenceMatch("gw", "visual studio code"))
        assertNull(SearchScorer.subsequenceMatch("xyz", "google website"))
        assertEquals(0.0, SearchScorer.subsequenceMatch("", "anything"))
    }

    @Test
    fun spacesAreStrippedFromTheSearch() {
        assertEquals(5.0, SearchScorer.subsequenceMatch("c ode", "visual studio code"))
        assertEquals(-8.0, SearchScorer.subsequenceMatch("g w", "google website"))
    }

    @Test
    fun matchingIsCaseInsensitive() {
        assertEquals(-7.0, SearchScorer.subsequenceMatch("GWE", "Google Website"))
    }

    @Test
    fun fuzzySearchSortsAscendingAndFilters() {
        val items = listOf("google website", "notepad", "github repo", "visual studio code")
        val results = SearchScorer.fuzzySearch("o", items) { it }
        // "google website" and "notepad" both score 0.5 (match at index 1);
        // the tie keeps insertion order, the Rust ordering ground truth.
        assertEquals(4, results.size)
        assertEquals("google website", results.first())
        assertEquals("notepad", results[1])
    }

    @Test
    fun emptySearchReturnsItemsUnchanged() {
        val items = listOf("b", "a", "c")
        assertEquals(items, SearchScorer.fuzzySearch("", items) { it })
    }

    @Test
    fun tiesKeepInsertionOrder() {
        val items = listOf("alpha one", "alpha two")
        assertEquals(items, SearchScorer.fuzzySearch("alpha", items) { it })
    }

    @Test
    fun exactShortcutMatchIsCaseInsensitiveEquality() {
        val items = listOf("jitsi radio" to "jr", "gmail" to "gm")
        val hit = SearchScorer.exactShortcutMatch("JR", items) { it.second }
        assertEquals("jitsi radio", hit?.first)
        assertNull(SearchScorer.exactShortcutMatch("j", items) { it.second })
        assertNull(SearchScorer.exactShortcutMatch("", items) { it.second })
    }
}
