package ru.yourok.torrserve.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerAddressTest {

    private fun assertNormalized(expected: String, input: String) = assertEquals(expected, ServerAddress.normalize(input))

    @Test
    fun empty_address_means_the_local_server() {
        assertNormalized("http://localhost:8090", "")
        assertNormalized("http://localhost:8090", "  ")
    }

    @Test
    fun plain_host_gets_the_scheme_and_the_port() {
        assertNormalized("http://192.168.1.5:8090", "192.168.1.5")
        assertNormalized("http://192.168.1.5:8090", "http://192.168.1.5")
    }

    @Test
    fun typed_port_is_kept() {
        assertNormalized("http://192.168.1.5:9000", "192.168.1.5:9000")
        assertNormalized("https://my.domain:8443", "https://my.domain:8443")
    }

    @Test
    fun https_without_a_port_keeps_the_standard_one() {
        assertNormalized("https://my.domain", "https://my.domain")
    }

    @Test
    fun trailing_slash_is_removed() {
        assertNormalized("http://host:8090", "http://host/")
        assertNormalized("http://host:9000", "http://host:9000/")
    }

    @Test
    fun port_is_put_before_the_path() {
        assertNormalized("http://host:8090/torr", "http://host/torr/")
        assertNormalized("https://my.domain/torr", "https://my.domain/torr")
    }

    @Test
    fun colon_of_a_login_is_not_a_port() {
        assertNormalized("http://tom:secret@host:8090", "http://tom:secret@host")
    }

    @Test
    fun colons_of_an_ipv6_address_are_not_a_port() {
        assertNormalized("http://[fe80::1]:8090", "http://[fe80::1]")
        assertNormalized("http://[fe80::1]:9000", "http://[fe80::1]:9000")
    }

    @Test
    fun normalized_address_stays_the_same() {
        listOf("http://host:8090", "https://my.domain", "http://host:8090/torr").forEach { assertNormalized(it, it) }
    }

    @Test
    fun only_this_device_is_local() {
        assertTrue(ServerAddress.isLocal(ServerAddress.LOCAL))
        assertTrue(ServerAddress.isLocal("http://127.0.0.1:8090"))
        assertFalse(ServerAddress.isLocal("http://192.168.1.5:8090"))
    }
}
