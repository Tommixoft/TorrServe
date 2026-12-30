package ru.yourok.torrserve.settings

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CredentialsTest {

    @Test
    fun user_and_password_are_split_at_the_colon() {
        assertEquals(Credentials("tom", "secret"), Credentials.parse("tom:secret"))
    }

    @Test
    fun password_may_contain_colons() {
        assertEquals(Credentials("tom", "a:b:c"), Credentials.parse("tom:a:b:c"))
    }

    @Test
    fun login_without_a_colon_is_rejected() {
        assertNull(Credentials.parse("secret"))
    }

    @Test
    fun login_without_a_user_is_rejected() {
        assertNull(Credentials.parse(":secret"))
    }

    @Test
    fun empty_login_is_rejected() {
        assertNull(Credentials.parse(""))
    }

    @Test
    fun accounts_file_keeps_quotes_and_backslashes_of_the_password() {
        val password = """a"b\c"""
        val accounts = JsonParser.parseString(Credentials("tom", password).toAccountsJson()).asJsonObject
        assertEquals(1, accounts.size())
        assertEquals(password, accounts["tom"].asString)
    }
}
