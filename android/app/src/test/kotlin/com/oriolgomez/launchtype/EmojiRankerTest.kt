package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.search.EmojiCatalog
import com.oriolgomez.launchtype.search.EmojiRanker
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Mirrors the desktop `emoji.rs` tests against the same bundled table. */
class EmojiRankerTest {
    private val catalog = EmojiCatalog { File("src/main/assets/emoji.txt").inputStream() }
    private val ranker = EmojiRanker(catalog)

    @Test
    fun catalogParses() {
        assertTrue(catalog.table("en").size > 1500)
    }

    @Test
    fun emptyQueryIsWholeTableInPaletteOrder() {
        val all = ranker.search("en", "")
        assertEquals(catalog.table("en").size, all.size)
        assertEquals("😀", all.first().emoji)
    }

    @Test
    fun thePlainNameWins() {
        assertEquals("🔥", ranker.search("en", "fire").first().emoji)
        assertEquals("🚀", ranker.search("en", "rocket").first().emoji)
        assertEquals("❤️", ranker.search("en", "heart").first().emoji)
    }

    @Test
    fun keywordsFindWhatTheNameDoesNotSay() {
        assertEquals("☕", ranker.search("en", "coffee").first().emoji)
        assertEquals("🎉", ranker.search("en", "tada").first().emoji)
    }

    @Test
    fun accentsAreOptional() {
        val bare = ranker.search("es", "corazon").map { it.emoji }
        val accented = ranker.search("es", "corazón").map { it.emoji }
        assertEquals(bare, accented)
        assertFalse(bare.isEmpty())
    }

    @Test
    fun spanishNamesAreSearchedInSpanish() {
        assertEquals("🔥", ranker.search("es", "fuego").first().emoji)
        assertEquals("🚀", ranker.search("es", "cohete").first().emoji)
    }

    @Test
    fun unknownLanguageFallsBackToEnglish() {
        assertEquals("🔥", ranker.search("de", "fire").first().emoji)
    }

    @Test
    fun noMatchIsEmptyRatherThanEverything() {
        assertTrue(ranker.search("en", "zzzzqqqq").isEmpty())
    }

    @Test
    fun descriptionSpreadAcrossNameAndKeywordsMatches() {
        val results = ranker.search("en", "crying cat")
        assertTrue(results.any { it.emoji == "😿" })
    }
}
