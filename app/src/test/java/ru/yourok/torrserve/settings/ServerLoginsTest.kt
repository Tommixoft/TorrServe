package ru.yourok.torrserve.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class ServerLoginsTest {
    private val stored = mutableMapOf<String, String>()
    private val logins = ServerLogins(read = { stored[it] }, write = { key, login -> stored[key] = login })

    private var selected: String?
        get() = stored[ServerLogins.SELECTED]
        set(value) {
            stored[ServerLogins.SELECTED] = value!!
        }

    private fun switchToRemote() = logins.switchServer(fromLocal = true, toLocal = false)
    private fun switchToLocal() = logins.switchServer(fromLocal = false, toLocal = true)

    @Test
    fun local_login_survives_a_remote_server_without_one() {
        selected = "tom:local"
        switchToRemote()
        selected = ""
        switchToLocal()
        assertEquals("tom:local", selected)
    }

    @Test
    fun local_login_is_not_replaced_by_the_one_of_a_remote_server() {
        selected = "tom:local"
        switchToRemote()
        selected = "guest:remote"
        switchToLocal()
        assertEquals("tom:local", selected)
    }

    @Test
    fun remote_login_is_back_after_a_visit_to_the_local_server() {
        selected = "tom:local"
        switchToRemote()
        selected = "guest:remote"
        switchToLocal()
        switchToRemote()
        assertEquals("guest:remote", selected)
    }

    @Test
    fun login_stays_when_the_other_server_never_had_one() {
        selected = "tom:shared"
        switchToRemote()
        assertEquals("tom:shared", selected)
    }

    @Test
    fun switching_between_remote_servers_changes_nothing() {
        selected = "guest:remote"
        logins.switchServer(fromLocal = false, toLocal = false)
        assertEquals(mapOf(ServerLogins.SELECTED to "guest:remote"), stored)
    }
}
