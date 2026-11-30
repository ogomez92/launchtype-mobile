package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.vars.Ask
import com.oriolgomez.launchtype.vars.Question
import com.oriolgomez.launchtype.vars.SnippetVars
import com.oriolgomez.launchtype.vars.SnippetVars.clockValue
import org.junit.Test
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Port of the tests in the desktop `launchtype-core/src/snippet_vars.rs`. */
class SnippetVarsTest {
    /** 2026-08-25 15:07: day/month and 12/24-hour all read differently. */
    private val atThreePm = LocalDateTime.of(2026, 8, 25, 15, 7, 0)

    private val plain = emptyMap<String, String>()

    private fun asks(snippet: String, own: Map<String, String> = plain) = SnippetVars.asks(snippet, own, atThreePm)

    private fun fill(snippet: String, answers: List<String>, own: Map<String, String> = plain) =
        SnippetVars.fill(snippet, answers, own, atThreePm)

    private fun named(vararg names: String): List<Ask> = names.map { Ask.Named(it) }

    @Test
    fun aMailTemplateAsksForTheWordsThatChange() {
        val snippet = "Hola, te envío el informe de {{informe}}, solicitado el {{fecha}}."
        assertEquals(named("informe"), asks(snippet), "{{fecha}} is not a question")
        assertEquals(
            "Hola, te envío el informe de ventas de agosto, solicitado el 25/08/2026.",
            fill(snippet, listOf("ventas de agosto")),
        )
    }

    @Test
    fun aNameIsAskedOnceAndFilledEverywhere() {
        val snippet = "Dear {{name}},\n\nThanks, {{name}}!"
        assertEquals(named("name"), asks(snippet))
        assertEquals("Dear Agustín,\n\nThanks, Agustín!", fill(snippet, listOf("Agustín")))
    }

    @Test
    fun oneNameWrittenTwoWaysIsStillOneQuestion() {
        val snippet = "{{Informe}} / {{ informe }} / {{INFORME}}"
        assertEquals(named("Informe"), asks(snippet))
        assertEquals("x / x / x", fill(snippet, listOf("x")))
    }

    @Test
    fun foldingIsNotAsciiOnly() {
        assertEquals(named("Año"), asks("{{Año}} {{año}}"))
        assertEquals("2026 2026", fill("{{Año}} {{año}}", listOf("2026")))
    }

    @Test
    fun queryStaysPositionalTheWayCommandsUseIt() {
        val snippet = "from {{query}} to {{query}}"
        assertEquals(listOf<Ask>(Ask.Positional, Ask.Positional), asks(snippet))
        assertEquals("from Madrid to Bilbao", fill(snippet, listOf("Madrid", "Bilbao")))
    }

    @Test
    fun positionalAndNamedShareOneAnswerList() {
        val snippet = "{{query}} {{who}} {{query}} {{who}}"
        assertEquals(listOf(Ask.Positional, Ask.Named("who"), Ask.Positional), asks(snippet))
        assertEquals("a b c b", fill(snippet, listOf("a", "b", "c")))
    }

    @Test
    fun dateAndTimeAreWrittenTheWayTheirNameIs() {
        assertEquals("08/25/2026", clockValue("date", atThreePm))
        assertEquals("25/08/2026", clockValue("fecha", atThreePm))
        assertEquals("3:07 PM", clockValue("time", atThreePm))
        assertEquals("15:07", clockValue("hora", atThreePm))
        assertEquals("25/08/2026", clockValue("FECHA", atThreePm))
        assertNull(clockValue("informe", atThreePm))
    }

    @Test
    fun twelveHourTimeNamesMidnightAndNoon() {
        fun at(hour: Int) = LocalDateTime.of(2026, 8, 25, hour, 0, 0)
        assertEquals("12:00 AM", clockValue("time", at(0)))
        assertEquals("12:00 PM", clockValue("time", at(12)))
        assertEquals("00:00", clockValue("hora", at(0)))
    }

    @Test
    fun plainSnippetsAreUntouchedAndNeverAsk() {
        assertTrue(asks("my_email@example.com").isEmpty())
        assertEquals("my_email@example.com", fill("my_email@example.com", emptyList()))
        assertTrue(asks("Madrid, {{fecha}}").isEmpty(), "the computer knows the date")
        assertEquals("Madrid, 25/08/2026", fill("Madrid, {{fecha}}", emptyList()))
    }

    @Test
    fun aUsersOwnPlaceholderAnswersItself() {
        val own = mapOf("hi" to "Hola, ¿qué tal?")
        val snippet = "{{HI}} {{informe}} {{hi}}"
        assertEquals(named("informe"), asks(snippet, own), "only the unknown one asks")
        assertEquals("Hola, ¿qué tal? ventas Hola, ¿qué tal?", fill(snippet, listOf("ventas"), own))
        assertEquals(named("HI", "informe"), asks(snippet))
    }

    @Test
    fun aPlaceholderMayBeWrittenOutOfOtherPlaceholders() {
        val own = mapOf("saludo" to "Hola. Madrid, {{fecha}}. {{firma}}", "firma" to "Un saludo")
        assertTrue(asks("{{saludo}}", own).isEmpty())
        assertEquals("Hola. Madrid, 25/08/2026. Un saludo", fill("{{saludo}}", emptyList(), own))
    }

    @Test
    fun aQuestionInsideAVariableIsStillAsked() {
        val own = mapOf("saludo" to "Hola {{nombre}}, {{query}}")
        val snippet = "{{query}} {{saludo}} {{nombre}}"
        assertEquals(listOf(Ask.Positional, Ask.Named("nombre"), Ask.Positional), asks(snippet, own))
        assertEquals("Buenas. Hola Ana, ¿qué tal? Ana", fill(snippet, listOf("Buenas.", "Ana", "¿qué tal?"), own))
    }

    @Test
    fun aPlaceholderThatReachesItselfStops() {
        val own = mapOf("a" to "a then {{b}}", "b" to "b then {{a}}", "me" to "me then {{me}}")
        assertTrue(asks("{{a}}", own).isEmpty())
        assertEquals("a then b then {{a}}", fill("{{a}}", emptyList(), own))
        assertEquals("me then {{me}} me then {{me}}", fill("{{me}} {{me}}", emptyList(), own))
    }

    @Test
    fun aUsersPlaceholderCannotShadowABuiltin() {
        val own = mapOf("fecha" to "whenever", "query" to "whatever")
        assertEquals("25/08/2026", fill("{{fecha}}", emptyList(), own))
        assertEquals(listOf<Ask>(Ask.Positional), asks("{{query}}", own))
    }

    @Test
    fun aMissingAnswerLeavesItsPlaceholderInPlace() {
        assertEquals("one {{b}}", fill("{{a}} {{b}}", listOf("one")))
        assertEquals("one {{query}}", fill("{{query}} {{query}}", listOf("one")))
    }

    @Test
    fun aMissingBraceDoesNotSwallowTheParagraph() {
        val own = mapOf("w111" to "1.1.1 non text content")
        val snippet = "- {{w111}: Logo sin alt text\n\n{{firma}}"
        assertEquals(named("firma"), asks(snippet, own))
        assertEquals("- {{w111}: Logo sin alt text\n\nUn saludo", fill(snippet, listOf("Un saludo"), own))
        assertEquals("- 1.1.1 non text content: Logo sin alt text", fill("- {{w111}}: Logo sin alt text", emptyList(), own))
    }

    @Test
    fun bracesThatAreNotPlaceholdersAreLeftAlone() {
        assertEquals(emptyList(), asks("{{}} and {{"))
        assertEquals("{{}} and {{", fill("{{}} and {{", emptyList()))
        assertEquals("{\"a\": 1}", fill("{\"a\": 1}", emptyList()))
    }

    @Test
    fun answersAreNeverEncoded() {
        assertEquals("q: cats & dogs, 50%", fill("q: {{query}}", listOf("cats & dogs, 50%")))
    }

    // Beyond the desktop tests: the user's real data and the prompt labels.

    @Test
    fun firmaHoldingEmailFillsBothFromPlaceholdersJson() {
        val own = mapOf("email" to "me@example.com", "firma" to "Un saludo,\nOriol\n{{email}}")
        val snippet = "Hola {{nom}}, quedamos {{cuando}}: {{link}}\n\n{{firma}}\n{{fecha}}"
        assertEquals(named("nom", "cuando", "link"), asks(snippet, own))
        assertEquals(
            "Hola Ana, quedamos mañana: https://x.com/a b\n\nUn saludo,\nOriol\nme@example.com\n25/08/2026",
            fill(snippet, listOf("Ana", "mañana", "https://x.com/a b"), own),
        )
    }

    @Test
    fun questionsAreNumberedForThePrompt() {
        val questions = SnippetVars.questions("{{query}} {{Informe}} {{query}}", plain, atThreePm)
        assertEquals(
            listOf(Question(Ask.Positional, 1), Question(Ask.Named("Informe"), 2), Question(Ask.Positional, 3)),
            questions,
        )
        assertEquals(
            listOf("Query parameter 1", "Informe, query parameter 2", "Query parameter 3"),
            questions.map { it.label },
        )
    }

    @Test
    fun anAnswerHoldingBracesIsNotExpandedAgain() {
        assertEquals("{{fecha}}", fill("{{x}}", listOf("{{fecha}}")))
    }
}
