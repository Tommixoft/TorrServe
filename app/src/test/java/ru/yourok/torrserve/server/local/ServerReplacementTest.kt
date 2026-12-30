package ru.yourok.torrserve.server.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class ServerReplacementTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: File
    private lateinit var previous: File
    private lateinit var replacement: ServerReplacement

    @Before
    fun setUp() {
        server = File(folder.root, "torrserver")
        previous = File(folder.root, "torrserver_previous")
        replacement = ServerReplacement(server, previous)
    }

    private var installTime = 1_000_000_000_000

    private fun update(content: String) = folder.newFile().apply {
        writeText(content)
        installTime += 10_000
        setLastModified(installTime)
    }

    @Test
    fun first_server_has_nothing_to_go_back_to() {
        replacement.install(update("1"))
        assertEquals("1", server.readText())
        assertFalse(replacement.isUnproven)
    }

    @Test
    fun replaced_server_is_kept_until_the_new_one_is_confirmed() {
        server.writeText("1")
        replacement.install(update("2"))
        assertEquals("2", server.readText())
        assertTrue(replacement.isUnproven)

        replacement.confirm(server.lastModified())
        assertEquals("2", server.readText())
        assertFalse(replacement.isUnproven)
    }

    @Test
    fun undo_brings_the_replaced_server_back() {
        server.writeText("1")
        replacement.install(update("2"))
        assertTrue(replacement.undo(server.lastModified()))
        assertEquals("1", server.readText())
        assertFalse(replacement.isUnproven)
    }

    @Test
    fun unconfirmed_server_never_becomes_the_one_to_go_back_to() {
        server.writeText("1")
        replacement.install(update("2"))
        replacement.install(update("3"))
        assertEquals("3", server.readText())
        assertTrue(replacement.undo(server.lastModified()))
        assertEquals("1", server.readText())
    }

    @Test
    fun server_installed_meanwhile_is_neither_confirmed_nor_undone() {
        server.writeText("1")
        replacement.install(update("2"))
        val silentServer = server.lastModified()
        replacement.install(update("3"))

        assertFalse(replacement.undo(silentServer))
        replacement.confirm(silentServer)
        assertEquals("3", server.readText())
        assertTrue(replacement.isUnproven)
    }

    @Test
    fun undo_without_a_previous_server_keeps_the_installed_one() {
        server.writeText("1")
        assertFalse(replacement.undo(server.lastModified()))
        assertEquals("1", server.readText())
    }

    @Test
    fun server_is_back_when_the_update_cannot_take_its_place() {
        server.writeText("1")
        val update = object : File(update("2").path) {
            override fun renameTo(dest: File) = false
        }
        assertThrows(IOException::class.java) { replacement.install(update) }
        assertEquals("1", server.readText())
        assertFalse(replacement.isUnproven)
    }

    @Test
    fun failed_install_leaves_the_server_in_place() {
        server.writeText("1")
        assertThrows(IOException::class.java) { replacement.install(File(folder.root, "missing")) }
        assertEquals("1", server.readText())
        assertFalse(replacement.isUnproven)
    }
}
