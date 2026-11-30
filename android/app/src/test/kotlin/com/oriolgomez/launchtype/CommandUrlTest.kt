package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.commands.CommandUrl
import com.oriolgomez.launchtype.model.Command
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommandUrlTest {
    private fun command(path: String, args: String?) = Command(path = path, name = "test", args = args, id = "id")

    @Test
    fun browserPlaceholderWithFullUrlIsShown() {
        val url = CommandUrl.launchUrl(
            command("{{firefox}}", "https://meet.gomsen.com/radio#config.startWithVideoMuted=true"),
        )
        assertEquals("https://meet.gomsen.com/radio#config.startWithVideoMuted=true", url)
    }

    @Test
    fun browserWithBareDomainGetsHttps() {
        assertEquals("https://gmail.com", CommandUrl.launchUrl(command("{{chrome}}", "gmail.com")))
    }

    @Test
    fun literalChromeExePathCountsAsBrowser() {
        val url = CommandUrl.launchUrl(
            command("C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe", "gmail.com"),
        )
        assertEquals("https://gmail.com", url)
    }

    @Test
    fun exeCommandWithPathArgsIsHidden() {
        assertNull(CommandUrl.launchUrl(command("D:\\bin\\xp.exe", "{{home}}\\games\\Mush-z\\worlds\\alteraeon\\aasets")))
    }

    @Test
    fun editorWithFlagsIsHidden() {
        assertNull(CommandUrl.launchUrl(command("{{programfiles}}\\Microsoft VS Code\\Code.exe", "-n, temp")))
    }

    @Test
    fun driveLetterIsNotAScheme() {
        assertFalse(CommandUrl.looksLikeUrl("D:\\bin\\xp.exe"))
        assertFalse(CommandUrl.looksLikeUrl("C:/things"))
        assertTrue(CommandUrl.looksLikeUrl("https://x.com"))
        assertTrue(CommandUrl.looksLikeUrl("steam://rungameid/12"))
        assertTrue(CommandUrl.looksLikeUrl("mailto:a@b.c"))
    }

    @Test
    fun urlContainingACommaSurvivesWhole() {
        val url = CommandUrl.launchUrl(command("{{firefox}}", "https://example.com/path?a=1,b=2"))
        assertEquals("https://example.com/path?a=1,b=2", url)
    }

    @Test
    fun nonBrowserBareDomainIsNotRewritten() {
        // Only a browser may assume a bare domain is a website.
        assertNull(CommandUrl.launchUrl(command("D:\\bin\\thing.exe", "notes.txt")))
    }

    @Test
    fun argSegmentsSplitTrimAndUnquote() {
        assertEquals(listOf("-n", "temp"), CommandUrl.argSegments("-n, temp"))
        assertEquals(listOf("a b", "c"), CommandUrl.argSegments(" \"a b\" , c "))
        assertEquals(emptyList(), CommandUrl.argSegments("   "))
    }
}
