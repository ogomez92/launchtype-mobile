package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.commands.CommandUrl
import com.oriolgomez.launchtype.model.Command
import com.oriolgomez.launchtype.storage.SnippetsStore
import com.oriolgomez.launchtype.vars.PlaceholdersFile
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Port of the desktop `placeholders.rs` (core and services) reading tests,
 * plus the Android glue: CommandUrl with answers, SnippetsStore's filter. */
class PlaceholdersFileTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun aBrokenFileCostsThePlaceholdersAndNothingElse() {
        assertTrue(PlaceholdersFile.fromJson("{,}").isEmpty())
        assertTrue(PlaceholdersFile.fromJson("").isEmpty())
        assertTrue(PlaceholdersFile.fromJson("[1, 2]").isEmpty())
        assertTrue(PlaceholdersFile.fromJson("{\"a\": \"b\",}").isEmpty(), "trailing comma is invalid JSON")
        val mixed = PlaceholdersFile.fromJson("""{"hi": "hola", "oops": null, "n": 3, "  ": "x"}""")
        assertEquals(mapOf("hi" to "hola"), mixed)
    }

    @Test
    fun entriesAreSortedByNameSoTheMenuIsStable() {
        val loaded = PlaceholdersFile.fromJson("""{"zeta": "x", "Álvaro": "x", "hi": "x", "bye": "x"}""")
        assertEquals(listOf("bye", "hi", "zeta", "Álvaro"), loaded.keys.toList())
    }

    @Test
    fun namesAreTrimmedAndTheLaterSpellingOfOneNameWins() {
        val loaded = PlaceholdersFile.fromJson("""{" hi ": "hola", "HI": "Buenas"}""")
        assertEquals(mapOf("HI" to "Buenas"), loaded)
    }

    @Test
    fun theDesktopFileFormatReadsBack() {
        val json = "{\n  \"hi\": \"Hola, ¿qué tal?\",\n  \"sig\": \"Un saludo,\\nOscar\"\n}"
        assertEquals(mapOf("hi" to "Hola, ¿qué tal?", "sig" to "Un saludo,\nOscar"), PlaceholdersFile.fromJson(json))
    }

    @Test
    fun aMissingOrUnreadableFileIsAnEmptySet() {
        assertTrue(PlaceholdersFile.read(File(temp.root, "nothing.json")).isEmpty())
        assertTrue(PlaceholdersFile.read(temp.root).isEmpty(), "a folder where the file should be")
    }

    @Test
    fun whatIsWrittenIsWhatComesBack() {
        val snippets = temp.newFolder("snippets")
        PlaceholdersFile.file(snippets).writeText("""{"email": "me@example.com", "firma": "Un saludo\n{{email}}"}""")
        assertEquals(File(snippets, "placeholders.json"), PlaceholdersFile.file(snippets))
        assertEquals(
            mapOf("email" to "me@example.com", "firma" to "Un saludo\n{{email}}"),
            PlaceholdersFile.read(PlaceholdersFile.file(snippets)),
        )
    }

    @Test
    fun placeholdersJsonIsNotASnippet() {
        val snippets = temp.newFolder("snippets")
        File(snippets, "placeholders.json").writeText("""{"hi": "hola"}""")
        File(snippets, "hi.txt").writeText("hello")
        assertEquals(listOf("hi.txt"), SnippetsStore(snippets).snippets.map { it.fileName })
    }

    private fun command(path: String, args: String?) = Command(path = path, name = "test", args = args, id = "id")

    @Test
    fun aQueryCommandIsListedAndOpensTheFilledUrl() {
        val google = command("{{chrome}}", "https://www.google.com/search?q={{query}}")
        // Listed (non-null) as it stands, so the store keeps it.
        assertEquals("https://www.google.com/search?q={{query}}", CommandUrl.launchUrl(google))
        assertEquals(1, CommandUrl.queryCount(google))
        assertEquals(
            "https://www.google.com/search?q=caf%C3%A9%20%26%20t%C3%A9%2C%20ya",
            CommandUrl.launchUrl(google, listOf("café & té, ya")),
        )
    }

    @Test
    fun aQueryInABareDomainUnderABrowserOpens() {
        val site = command("{{firefox}}", "{{query}}.com")
        // Not listed as it stands (a `{` is never a bare domain), but filled it opens.
        assertEquals(null, CommandUrl.launchUrl(site))
        assertEquals(1, CommandUrl.queryCount(site))
        assertEquals("https://gmail.com", CommandUrl.launchUrl(site, listOf("gmail")))
    }

    @Test
    fun anOrdinaryCommandIsUnchangedByAnswers() {
        val plain = command("{{firefox}}", "https://example.com/path?a=1,b=2")
        assertEquals(0, CommandUrl.queryCount(plain))
        assertEquals(CommandUrl.launchUrl(plain), CommandUrl.launchUrl(plain, emptyList()))
        assertEquals(0, CommandUrl.queryCount(command("{{chrome}}", null)))
    }
}
