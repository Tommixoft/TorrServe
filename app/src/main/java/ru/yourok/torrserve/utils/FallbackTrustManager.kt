package ru.yourok.torrserve.utils

import java.io.InputStream
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** Trusts a certificate when [primary] does, or else when [fallback] does. */
class FallbackTrustManager(
    private val primary: X509TrustManager,
    private val fallback: X509TrustManager
) : X509TrustManager {

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
        primary.checkClientTrusted(chain, authType)
    }

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        try {
            primary.checkServerTrusted(chain, authType)
        } catch (_: CertificateException) {
            fallback.checkServerTrusted(chain, authType)
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = primary.acceptedIssuers + fallback.acceptedIssuers

    companion object {
        /** The certificates the system trusts, plus the root certificates in [pem]. */
        fun systemPlus(pem: InputStream): X509TrustManager =
            FallbackTrustManager(trustManager(null), trustManager(readRoots(pem)))

        /** Trusts the certificates in [roots], or the ones of the system when it is null. */
        fun trustManager(roots: KeyStore?): X509TrustManager {
            val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            factory.init(roots)
            return factory.trustManagers.filterIsInstance<X509TrustManager>().first()
        }

        fun readRoots(pem: InputStream): KeyStore {
            val roots = KeyStore.getInstance(KeyStore.getDefaultType())
            roots.load(null)
            CertificateFactory.getInstance("X.509").generateCertificates(pem).forEachIndexed { index, certificate ->
                roots.setCertificateEntry("root$index", certificate)
            }
            return roots
        }
    }
}
