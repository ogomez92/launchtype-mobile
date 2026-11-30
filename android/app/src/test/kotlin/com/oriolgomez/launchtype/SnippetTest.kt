package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.model.Snippet
import org.junit.Test
import kotlin.test.assertEquals

class SnippetTest {
    @Test
    fun shortcutIsFileNameUpToFirstDotLowercased() {
        assertEquals("cc", Snippet("CC.txt", "x").shortcut)
        assertEquals("steam_code", Snippet("steam_code.txt", "x").shortcut)
        assertEquals("cl6", Snippet("cl6.txt", "x").shortcut)
        assertEquals("linea diosa holga honduras", Snippet("linea diosa holga honduras.txt", "x").shortcut)
        assertEquals("a", Snippet("a.b.txt", "x").shortcut)
        assertEquals("noext", Snippet("noext", "x").shortcut)
        assertEquals("añr", Snippet("añr.txt", "x").shortcut)
    }

    @Test
    fun searchKeyIsShortcutThenContents() {
        val snippet = Snippet("ip.txt", "192.168.1.1")
        assertEquals("ip 192.168.1.1", snippet.searchKey)
    }
}
