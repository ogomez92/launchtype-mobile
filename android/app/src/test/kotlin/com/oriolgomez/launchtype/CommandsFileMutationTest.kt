package com.oriolgomez.launchtype

import com.oriolgomez.launchtype.model.Command
import com.oriolgomez.launchtype.model.CommandsFile
import org.junit.Test
import kotlin.test.assertEquals

class CommandsFileMutationTest {
    private fun command(id: String, name: String) =
        Command(path = "{{browser}}", name = name, args = "https://example.com", id = id)

    @Test
    fun upsertAppendsNewIds() {
        val file = CommandsFile().upsert(command("a", "first")).upsert(command("b", "second"))
        assertEquals(listOf("a", "b"), file.commands.map { it.id })
    }

    @Test
    fun upsertReplacesInPlaceKeepingOrder() {
        val file = CommandsFile()
            .upsert(command("a", "first"))
            .upsert(command("b", "second"))
            .upsert(command("a", "renamed"))
        assertEquals(listOf("a", "b"), file.commands.map { it.id })
        assertEquals("renamed", file.commands[0].name)
    }

    @Test
    fun removeDeletesById() {
        var file = CommandsFile().upsert(command("a", "first")).upsert(command("b", "second"))
        file = file.remove("a")
        assertEquals(listOf("b"), file.commands.map { it.id })
        file = file.remove("ghost")
        assertEquals(listOf("b"), file.commands.map { it.id })
    }
}
