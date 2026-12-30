package ru.yourok.torrserve.server.local

import java.io.File
import java.io.IOException

/**
 * Installs a server file and keeps the one it replaces in [previous] until the new one has answered,
 * so a server that doesn't work on this device can be undone.
 *
 * The updater and the watchdog work on the same files. The watchdog names the server it means by the
 * time it was installed, so it can't confirm or undo one that has been installed since.
 */
class ServerReplacement(private val server: File, private val previous: File) {

    /** The installed server has replaced another one and hasn't proved to work yet. */
    val isUnproven: Boolean
        get() = previous.exists()

    fun install(update: File) = synchronized(lock) {
        if (!update.setExecutable(true)) {
            throw IOException("error set exec permission")
        }
        // a server that never answered isn't kept, the older one stays the one to go back to
        if (server.exists() && !previous.exists() && !server.renameTo(previous)) {
            throw IOException("error keep previous torrserver")
        }
        if (!update.renameTo(server)) {
            if (!server.exists()) {
                previous.renameTo(server)
            }
            throw IOException("error write torrserver update")
        }
    }

    fun confirm(installedAt: Long) = synchronized(lock) {
        if (server.lastModified() == installedAt) {
            previous.delete()
        }
    }

    /** Returns false when the server stays as it is. */
    fun undo(installedAt: Long): Boolean = synchronized(lock) {
        server.lastModified() == installedAt && previous.renameTo(server)
    }

    /** Leaves nothing to go back to, for when the server itself is removed. */
    fun forgetPrevious() = synchronized(lock) {
        previous.delete()
    }

    companion object {
        private val lock = Any()
    }
}
