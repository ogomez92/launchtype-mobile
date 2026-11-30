package com.oriolgomez.launchtype.vars

import com.oriolgomez.launchtype.commands.CommandUrl

/**
 * `{{query}}` in a command's path or arguments: the words asked for each time
 * the command runs. Port of the desktop `launchtype-core/src/query.rs`.
 *
 * A command may hold several. They are filled in reading order (path first,
 * then arguments), which is the order the user is asked for them. Answers
 * landing inside a URL are percent-encoded; everywhere else they are passed
 * through exactly as typed.
 */
object QueryTemplate {
    /** The placeholder name, without its braces. */
    const val NAME = "query"

    /** `"{{query}}"`. */
    val placeholder: String = Placeholder.of(NAME)

    /** How many answers a command's [path] and [args] ask for between them. */
    fun count(path: String, args: String): Int = countIn(path) + countIn(args)

    private fun countIn(template: String): Int = Placeholder.foldedNames(template).count { it == NAME }

    /**
     * Substitute [answers] into a command's two fields, in order. Every other
     * placeholder is copied through untouched. A `{{query}}` with no answer
     * left is also kept, so a miscount shows up as a visible `{{query}}`.
     */
    fun fill(path: String, args: String, answers: List<String>): Pair<String, String> {
        val remaining = answers.iterator()
        val filledPath = fillIn(path, remaining)
        val filledArgs = fillIn(args, remaining)
        return filledPath to filledArgs
    }

    private fun fillIn(template: String, answers: Iterator<String>): String {
        val out = StringBuilder(template.length)
        var consumed = 0
        while (true) {
            val match = Placeholder.next(template, consumed) ?: break
            out.append(template, consumed, match.start)
            if (!asciiEqualsIgnoreCase(match.name, NAME)) {
                // Somebody else's placeholder: braces and all.
                out.append(template, match.start, match.end)
            } else if (answers.hasNext()) {
                // Read off the template, not off `out`: an answer already
                // substituted must not change how the next one is read.
                val answer = answers.next()
                out.append(if (insideUrl(template.substring(0, match.start))) encode(answer) else answer)
            } else {
                out.append(placeholder)
            }
            consumed = match.end
        }
        out.append(template, consumed, template.length)
        return out.toString()
    }

    /** Whether the placeholder following [prefix] sits inside a URL: the
     * token after the last comma, space, tab or quote contains `://`, or
     * starts with a scheme (`mailto:`). */
    private fun insideUrl(prefix: String): Boolean {
        val cut = prefix.indexOfLast { it == ',' || it == ' ' || it == '\t' || it == '"' || it == '\'' }
        val token = prefix.substring(cut + 1)
        return token.contains("://") || CommandUrl.looksLikeUrl(token)
    }

    /** Percent-encode every UTF-8 byte outside RFC 3986's unreserved set;
     * space becomes `%20`, never `+`. */
    fun encode(value: String): String {
        val out = StringBuilder(value.length)
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val b = byte.toInt() and 0xFF
            val c = b.toChar()
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_' || c == '.' || c == '~') {
                out.append(c)
            } else {
                out.append('%').append(HEX[b shr 4]).append(HEX[b and 0x0F])
            }
        }
        return out.toString()
    }

    private const val HEX = "0123456789ABCDEF"

    /** Rust's `eq_ignore_ascii_case`: only ASCII letters fold. */
    private fun asciiEqualsIgnoreCase(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        for (i in a.indices) {
            if (asciiLower(a[i]) != asciiLower(b[i])) return false
        }
        return true
    }

    private fun asciiLower(c: Char): Char = if (c in 'A'..'Z') c + 32 else c
}
