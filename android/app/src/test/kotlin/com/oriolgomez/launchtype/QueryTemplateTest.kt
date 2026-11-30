package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.vars.QueryTemplate.count
import com.oriolgomez.launchtype.vars.QueryTemplate.encode
import com.oriolgomez.launchtype.vars.QueryTemplate.fill
import org.junit.Test
import kotlin.test.assertEquals

/** Port of the tests in the desktop `launchtype-core/src/query.rs`. */
class QueryTemplateTest {
    @Test
    fun countsEveryOccurrenceAcrossBothFields() {
        assertEquals(1, count("{{browser}}", "https://example.com/?q={{query}}"))
        assertEquals(3, count("{{query}}", "{{query}} {{query}}"))
        assertEquals(1, count("", "{{ QUERY }}"))
        assertEquals(0, count("C:\\tools\\a.exe", "--flag, {{home}}\\notes.txt"))
    }

    @Test
    fun aGoogleSearchCommandTakesItsWordsAtLaunch() {
        val (path, args) = fill("{{browser}}", "https://www.google.com/search?q={{query}}", listOf("screen reader reviews"))
        assertEquals("{{browser}}", path, "other placeholders are left alone")
        assertEquals("https://www.google.com/search?q=screen%20reader%20reviews", args)
    }

    @Test
    fun aWikipediaArticleLandsInTheUrlPath() {
        val (_, args) = fill("{{firefox}}", "https://en.wikipedia.org/wiki/{{query}}", listOf("Screen reader"))
        assertEquals("https://en.wikipedia.org/wiki/Screen%20reader", args)

        val (_, accented) = fill("", "https://es.wikipedia.org/wiki/{{query}}", listOf("Añejo"))
        assertEquals("https://es.wikipedia.org/wiki/A%C3%B1ejo", accented)
    }

    @Test
    fun severalParametersAreFilledInReadingOrder() {
        val (path, args) = fill("C:\\tools\\{{query}}.exe", "--from, {{query}}, --to, {{query}}", listOf("convert", "png", "jpg"))
        assertEquals("C:\\tools\\convert.exe", path, "the path is asked for first")
        assertEquals("--from, png, --to, jpg", args)
    }

    @Test
    fun onlyUrlsArePercentEncoded() {
        assertEquals("-o, My Report.pdf", fill("", "-o, {{query}}", listOf("My Report.pdf")).second)
        assertEquals(
            "-o, a b, https://example.com/s?q=a%20b",
            fill("", "-o, {{query}}, https://example.com/s?q={{query}}", listOf("a b", "a b")).second,
        )
        assertEquals(
            "\"https://example.com/s?q=a%20b\"",
            fill("", "\"https://example.com/s?q={{query}}\"", listOf("a b")).second,
        )
    }

    @Test
    fun aUrlIsRecognisedWhereverItStarts() {
        assertEquals(
            "--app=https://example.com/s?q=a%20b",
            fill("", "--app=https://example.com/s?q={{query}}", listOf("a b")).second,
        )
        assertEquals(
            "/c, echo https://example.com/s?q=a%20b> out.txt",
            fill("", "/c, echo https://example.com/s?q={{query}}> out.txt", listOf("a b")).second,
        )
        assertEquals("/c, echo a b> out.txt", fill("", "/c, echo {{query}}> out.txt", listOf("a b")).second)
    }

    @Test
    fun mailtoWithoutSlashesIsAUrl() {
        assertEquals("mailto:a%20b", fill("", "mailto:{{query}}", listOf("a b")).second)
    }

    @Test
    fun aDriveLetterIsNotAScheme() {
        assertEquals("C:\\tools\\my file.txt", fill("C:\\tools\\{{query}}", "", listOf("my file.txt")).first)
    }

    @Test
    fun aMissingAnswerLeavesItsPlaceholderInPlace() {
        assertEquals("first and {{query}}", fill("", "{{query}} and {{query}}", listOf("first")).second)
    }

    @Test
    fun anUnterminatedPlaceholderIsLeftAlone() {
        assertEquals("{{query", fill("", "{{query", listOf("x")).second)
    }

    @Test
    fun spacingAndCaseInsideBracesStillMatch() {
        assertEquals("https://x.com/?q=a%20b", fill("", "https://x.com/?q={{ Query }}", listOf("a b")).second)
    }

    @Test
    fun encodingCoversTheCharactersAUrlWouldReinterpret() {
        assertEquals("a%20b", encode("a b"))
        assertEquals("rust%26c%2B%2B", encode("rust&c++"))
        assertEquals("50%25", encode("50%"))
        assertEquals("a%2Fb%3Fc%23d", encode("a/b?c#d"))
        assertEquals("A-Za-z0-9_.~", encode("A-Za-z0-9_.~"))
        assertEquals("%F0%9F%98%80", encode("\uD83D\uDE00"))
    }
}
