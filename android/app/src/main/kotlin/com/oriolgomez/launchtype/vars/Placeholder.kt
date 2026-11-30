package com.oriolgomez.launchtype.vars

/**
 * `{{name}}` syntax: the one place `{{` and `}}` are paired up, so every part
 * of the app agrees on what a placeholder is. Port of the desktop
 * `portable::next_placeholder` / `placeholder_names`.
 */
object Placeholder {
    const val OPEN = "{{"
    const val CLOSE = "}}"

    /** One placeholder found in a template: [start] until [end] (exclusive)
     * covers the braces too, [name] is the trimmed text between them, as
     * written (not case-folded). */
    data class Match(val start: Int, val end: Int, val name: String)

    /** `"{{name}}"`. */
    fun of(name: String): String = "$OPEN$name$CLOSE"

    /**
     * The next placeholder in [template] at or after [from], or null.
     *
     * A `{{` whose next `}}` does not enclose a name (empty, or holding a
     * brace or a line break) is plain text, and the search resumes just after
     * that `{{` rather than after the far `}}`: a missing brace must stay
     * local instead of swallowing a paragraph into one placeholder.
     */
    fun next(template: String, from: Int = 0): Match? {
        var search = from
        while (true) {
            val start = template.indexOf(OPEN, search)
            if (start < 0) return null
            val afterOpen = start + OPEN.length
            val end = template.indexOf(CLOSE, afterOpen)
            if (end < 0) return null
            val inner = template.substring(afterOpen, end)
            if (isName(inner)) {
                return Match(start, end + CLOSE.length, inner.trim())
            }
            search = afterOpen
        }
    }

    /** Every placeholder name in [template], in order, trimmed but as
     * written (the desktop `snippet_vars::names`). */
    fun names(template: String): List<String> {
        val names = ArrayList<String>()
        var from = 0
        while (true) {
            val match = next(template, from) ?: return names
            names.add(match.name)
            from = match.end
        }
    }

    /** Every placeholder name in [template], lowercased (the desktop
     * `portable::placeholder_names`). */
    fun foldedNames(template: String): List<String> = names(template).map { it.lowercase() }

    private fun isName(candidate: String): Boolean =
        candidate.trim().isNotEmpty() && candidate.none { it == '{' || it == '}' || it == '\n' || it == '\r' }
}
