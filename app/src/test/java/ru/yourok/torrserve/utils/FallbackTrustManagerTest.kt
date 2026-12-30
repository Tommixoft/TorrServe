package ru.yourok.torrserve.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.InputStream
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

class FallbackTrustManagerTest {
    private val trustManager = FallbackTrustManager.systemPlus(open("root.pem"))

    private fun open(name: String): InputStream = javaClass.getResourceAsStream("/certificates/$name")!!

    private fun chainOf(name: String): Array<X509Certificate> =
        arrayOf(CertificateFactory.getInstance("X.509").generateCertificate(open(name)) as X509Certificate)

    @Test
    fun server_signed_by_a_bundled_root_is_accepted() {
        trustManager.checkServerTrusted(chainOf("server.pem"), "ECDHE_RSA")
    }

    @Test
    fun self_signed_server_is_rejected() {
        assertThrows(CertificateException::class.java) {
            trustManager.checkServerTrusted(chainOf("self_signed.pem"), "ECDHE_RSA")
        }
    }

    @Test
    fun server_signed_by_a_root_that_is_not_bundled_is_rejected() {
        val appRoots = File("src/main/res/raw/download_roots.pem").inputStream()
        assertThrows(CertificateException::class.java) {
            FallbackTrustManager.systemPlus(appRoots).checkServerTrusted(chainOf("server.pem"), "ECDHE_RSA")
        }
    }

    @Test
    fun all_root_certificates_of_the_app_can_be_read() {
        val pem = File("src/main/res/raw/download_roots.pem")
        val count = pem.readLines().count { it.startsWith("-----BEGIN") }
        assertEquals(count, FallbackTrustManager.readRoots(pem.inputStream()).size())
    }
}
