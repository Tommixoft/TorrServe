package ru.yourok.torrserve.settings

/**
 * The settings hold the login of the selected server. The local server and the remote ones each
 * keep their own, so a remote server never takes away or replaces the login that protects the local one.
 */
class ServerLogins(
    private val read: (key: String) -> String?,
    private val write: (key: String, login: String) -> Unit
) {
    fun switchServer(fromLocal: Boolean, toLocal: Boolean) {
        if (fromLocal == toLocal) {
            return
        }
        val login = read(SELECTED).orEmpty()
        write(keptKey(fromLocal), login)
        write(SELECTED, read(keptKey(toLocal)) ?: login)
    }

    private fun keptKey(isLocal: Boolean) = if (isLocal) KEPT_LOCAL else KEPT_REMOTE

    companion object {
        const val SELECTED = "server_auth"
        private const val KEPT_LOCAL = "server_auth_local"
        private const val KEPT_REMOTE = "server_auth_remote"
    }
}
