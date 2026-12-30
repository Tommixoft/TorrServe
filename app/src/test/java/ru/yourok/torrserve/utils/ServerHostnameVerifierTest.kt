package ru.yourok.torrserve.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext

class ServerHostnameVerifierTest {
    private val session = SSLContext.getDefault().createSSLEngine().session
    private val verifier = ServerHostnameVerifier(HostnameVerifier { host, _ -> host == "valid.example" })

    @Test
    fun host_of_a_users_server_is_accepted() {
        verifier.addServer("My.Domain")
        assertTrue(verifier.verify("my.domain", session))
    }

    @Test
    fun ipv6_host_of_a_users_server_is_accepted() {
        verifier.addServer("[fe80::1]")
        assertTrue(verifier.verify("fe80::1", session))
    }

    @Test
    fun other_hosts_need_a_valid_certificate() {
        verifier.addServer("my.domain")
        assertTrue(verifier.verify("valid.example", session))
        assertFalse(verifier.verify("github.com", session))
    }
}
