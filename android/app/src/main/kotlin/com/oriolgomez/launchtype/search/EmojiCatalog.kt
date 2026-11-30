package com.oriolgomez.launchtype.search

import com.oriolgomez.launchtype.model.EmojiEntry
import java.io.InputStream

/**
 * The emoji catalogue behind `:` mode, parsed from the bundled `emoji.txt`,
 * the same CLDR-derived table the desktop app compiles in. One tab-separated
 * row per emoji, in palette order: `emoji`, then a name and keywords per
 * language (`en` then `es`).
 */
class EmojiCatalog(private val openTable: () -> InputStream) {
    private val cache = HashMap<String, List<EmojiEntry>>()

    /** Every emoji, named in [language], falling back to English for a
     * language the table has no column for. Parsed once per language. */
    fun table(language: String): List<EmojiEntry> {
        val index = LANGUAGES.indexOf(language).takeIf { it >= 0 } ?: 0
        val key = LANGUAGES[index]
        cache[key]?.let { return it }
        val parsed = parse(index)
        cache[key] = parsed
        return parsed
    }

    private fun parse(languageIndex: Int): List<EmojiEntry> {
        val text = try {
            openTable().use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (error: Exception) {
            return emptyList()
        }
        val nameColumn = 1 + languageIndex * 2
        return text.split('\n').mapNotNull { line ->
            if (line.isEmpty()) {
                return@mapNotNull null
            }
            val fields = line.trimEnd('\r').split('\t')
            // A short row would mean a corrupt file; drop it rather than crash.
            if (fields.size != COLUMNS) {
                return@mapNotNull null
            }
            val name = fields[nameColumn]
            EmojiEntry(
                emoji = fields[0],
                name = name,
                nameKey = TextFolding.fold(name),
                keywordsKey = TextFolding.fold(fields[nameColumn + 1]),
            )
        }
    }

    companion object {
        /** The languages the table carries, in column order: language `i`
         * has its name in column `1 + i * 2` and its keywords in the column
         * after that. */
        private val LANGUAGES = listOf("en", "es")
        private val COLUMNS = 1 + LANGUAGES.size * 2
    }
}
