package com.oriolgomez.launchtype.search

/**
 * Case and accent folding: an exact port of the desktop app's `i18n::fold`.
 * The map is deliberately the same explicit Spanish-oriented table, not
 * generic Unicode folding, so emoji ranking matches the desktop bit for bit.
 */
object TextFolding {
    private val replacements: Map<Char, Char> = buildMap {
        for (c in "áàäâãå") put(c, 'a') // á à ä â ã å
        for (c in "éèëê") put(c, 'e') // é è ë ê
        for (c in "íìïî") put(c, 'i') // í ì ï î
        for (c in "óòöôõ") put(c, 'o') // ó ò ö ô õ
        for (c in "úùüû") put(c, 'u') // ú ù ü û
        put('ñ', 'n') // ñ
        put('ç', 'c') // ç
    }

    fun fold(text: String): String {
        val lowered = text.lowercase()
        val out = StringBuilder(lowered.length)
        for (character in lowered) {
            out.append(replacements[character] ?: character)
        }
        return out.toString()
    }
}
