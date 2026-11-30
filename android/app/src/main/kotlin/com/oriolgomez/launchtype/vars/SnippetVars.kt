package com.oriolgomez.launchtype.vars

import java.time.LocalDateTime
import java.util.Locale

/** One thing a snippet has to be told before it can be copied. */
sealed interface Ask {
    /** The name to announce, or null for the anonymous `{{query}}`. */
    val name: String?

    /** `{{query}}`: one question per occurrence, in reading order. */
    object Positional : Ask {
        override val name: String? get() = null
        override fun toString(): String = "Positional"
    }

    /** `{{informe}}`: asked once, then filled in everywhere it appears. The
     * name is kept as it was first written, since that is what is read out. */
    data class Named(override val name: String) : Ask
}

/** An [Ask] as it is put to the user: [number] is 1-based and counts every
 * question, named or not, like the desktop prompt. */
data class Question(val ask: Ask, val number: Int) {
    /** The desktop prompt text: `"informe, query parameter 1"` or
     * `"Query parameter 2"`. English; localize from [ask] and [number]. */
    val label: String
        get() = ask.name?.let { "$it, query parameter $number" } ?: "Query parameter $number"
}

/**
 * `{{name}}` inside a snippet. Port of the desktop `snippet_vars.rs`.
 *
 * A name Launchtype knows is filled in, a name it does not know is asked for.
 * On a phone "known" means the clock names ([CLOCK_VARS]) and the user's own
 * `placeholders.json`; the clock wins over a user name spelled the same. A
 * user value may itself hold `{{other}}`, expanded recursively, and a name
 * that reaches itself stops there with its placeholder left verbatim.
 * `{{query}}` is positional: one question per occurrence. Every other
 * unknown name is asked once, however often (and in whatever case) it
 * appears. Answers are pasted as typed, never encoded.
 */
object SnippetVars {
    /** The clock placeholders, in the order the insert menu offers them. */
    val CLOCK_VARS: List<String> = listOf("date", "fecha", "time", "hora")

    /** What a clock placeholder reads at [now] (`date` 08/25/2026, `fecha`
     * 25/08/2026, `time` 3:07 PM, `hora` 15:07), or null for any other name.
     * Case-insensitive. */
    fun clockValue(name: String, now: LocalDateTime): String? = when (name.lowercase()) {
        "date" -> String.format(Locale.ROOT, "%02d/%02d/%d", now.monthValue, now.dayOfMonth, now.year)
        "fecha" -> String.format(Locale.ROOT, "%02d/%02d/%d", now.dayOfMonth, now.monthValue, now.year)
        "time" -> {
            val hour12 = if (now.hour % 12 == 0) 12 else now.hour % 12
            String.format(Locale.ROOT, "%d:%02d %s", hour12, now.minute, if (now.hour >= 12) "PM" else "AM")
        }
        "hora" -> String.format(Locale.ROOT, "%02d:%02d", now.hour, now.minute)
        else -> null
    }

    /** Every question [contents] asks, in the order they will be put,
     * including those inside the user variables it names. */
    fun asks(
        contents: String,
        placeholders: Map<String, String>,
        now: LocalDateTime = LocalDateTime.now(),
    ): List<Ask> {
        val asks = ArrayList<Ask>()
        collect(contents, Vars(placeholders, now), ArrayList(), asks)
        return asks
    }

    /** [asks] numbered for the prompt. Empty means: copy straight away (still
     * through [fill], so `{{fecha}}` is answered). */
    fun questions(
        contents: String,
        placeholders: Map<String, String>,
        now: LocalDateTime = LocalDateTime.now(),
    ): List<Question> = asks(contents, placeholders, now).mapIndexed { index, ask -> Question(ask, index + 1) }

    /**
     * Fill [contents] for the clipboard: known names from [placeholders] and
     * the clock, questions from [answers], which line up one for one with
     * [questions]. A question with no answer keeps its placeholder.
     */
    fun fill(
        contents: String,
        answers: List<String>,
        placeholders: Map<String, String>,
        now: LocalDateTime = LocalDateTime.now(),
    ): String {
        val vars = Vars(placeholders, now)
        val asks = ArrayList<Ask>()
        collect(contents, vars, ArrayList(), asks)
        val out = StringBuilder(contents.length)
        substitute(contents, vars, asks, answers, intArrayOf(0), ArrayList(), out)
        return out.toString()
    }

    /** Lookup with the desktop `Vars` rules: names folded to lowercase, first
     * entry wins, clock before the user's own. */
    private class Vars(placeholders: Map<String, String>, now: LocalDateTime) {
        private val entries: List<Pair<String, String>> =
            CLOCK_VARS.map { it to clockValue(it, now)!! } +
                placeholders.map { (name, text) -> name.trim().lowercase() to text }

        fun get(name: String): String? {
            val folded = name.lowercase()
            return entries.firstOrNull { it.first == folded }?.second
        }
    }

    private fun collect(template: String, vars: Vars, open: MutableList<String>, asks: MutableList<Ask>) {
        for (name in Placeholder.names(template)) {
            val folded = key(name)
            if (folded == QueryTemplate.NAME) {
                asks.add(Ask.Positional)
                continue
            }
            val text = vars.get(name)
            if (text != null) {
                if (folded !in open) {
                    open.add(folded)
                    collect(text, vars, open, asks)
                    open.removeAt(open.size - 1)
                }
                // A name that has reached itself: given up on, not asked.
            } else if (namedIndex(asks, name) == null) {
                asks.add(Ask.Named(name))
            }
        }
    }

    /** [positional] (one-element array) counts the `{{query}}`s seen so far
     * across the whole recursion, matching the order [collect] used. */
    private fun substitute(
        template: String,
        vars: Vars,
        asks: List<Ask>,
        answers: List<String>,
        positional: IntArray,
        open: MutableList<String>,
        out: StringBuilder,
    ) {
        var consumed = 0
        while (true) {
            val match = Placeholder.next(template, consumed) ?: break
            out.append(template, consumed, match.start)
            val verbatim = template.substring(match.start, match.end)
            val folded = key(match.name)
            if (folded == QueryTemplate.NAME) {
                out.append(positionalAnswer(asks, answers, positional[0]) ?: verbatim)
                positional[0]++
            } else {
                val text = vars.get(match.name)
                when {
                    text != null && folded !in open -> {
                        open.add(folded)
                        substitute(text, vars, asks, answers, positional, open, out)
                        open.removeAt(open.size - 1)
                    }
                    // Reached itself: stop here, on screen.
                    text != null -> out.append(verbatim)
                    else -> out.append(namedAnswer(asks, answers, match.name) ?: verbatim)
                }
            }
            consumed = match.end
        }
        out.append(template, consumed, template.length)
    }

    private fun positionalAnswer(asks: List<Ask>, answers: List<String>, nth: Int): String? {
        val index = asks.withIndex().filter { it.value == Ask.Positional }.map { it.index }.getOrNull(nth)
            ?: return null
        return answers.getOrNull(index)
    }

    private fun namedAnswer(asks: List<Ask>, answers: List<String>, name: String): String? {
        val index = namedIndex(asks, name) ?: return null
        return answers.getOrNull(index)
    }

    private fun namedIndex(asks: List<Ask>, name: String): Int? {
        val folded = key(name)
        val index = asks.indexOfFirst { ask -> ask.name?.let { key(it) == folded } == true }
        return if (index < 0) null else index
    }

    private fun key(name: String): String = name.lowercase()
}
