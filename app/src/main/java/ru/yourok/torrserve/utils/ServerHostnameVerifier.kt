package ru.yourok.torrserve.utils

import java.util.Collections
import java.util.Locale
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLSession

/** Accepts any certificate name for the hosts of the user's TorrServers, other hosts are checked by [default]. */
class ServerHostnameVerifier(private val default: HostnameVerifier) : HostnameVerifier {
    private val servers = Collections.synchronizedSet(mutableSetOf<String>())

    fun addServer(host: String) {
        servers.add(normalize(host))
    }

    override fun verify(hostname: String, session: SSLSession): Boolean =
        normalize(hostname) in servers || default.verify(hostname, session)

    // URL.getHost() keeps the brackets of an IPv6 address, the verifier gets it without them
    private fun normalize(host: String) = host.trim('[', ']').lowercase(Locale.ROOT)
}
