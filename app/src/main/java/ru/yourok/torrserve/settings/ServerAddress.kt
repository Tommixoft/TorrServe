package ru.yourok.torrserve.settings

object ServerAddress {
    const val LOCAL = "http://localhost:8090"
    private const val HTTP_PORT = 8090

    /**
     * Completes an address typed by the user. Plain http gets the port TorrServer listens on,
     * https keeps its standard one: it is served by a reverse proxy.
     */
    fun normalize(input: String): String {
        val address = input.trim().trimEnd('/')
        if (address.isEmpty()) {
            return LOCAL
        }
        val scheme = if (address.startsWith("https://", true)) "https" else "http"
        val location = address.substringAfter("://")
        val authority = location.substringBefore('/')
        val path = location.removePrefix(authority)
        // colons also occur in a login and in an IPv6 address
        val hasPort = authority.substringAfterLast('@').substringAfterLast(']').contains(':')
        val port = if (hasPort || scheme == "https") "" else ":$HTTP_PORT"
        return "$scheme://$authority$port$path"
    }

    fun isLocal(address: String): Boolean = address.contains("://127.0.0.1") || address.contains("://localhost")
}
