package ru.yourok.torrserve.server.local

import android.util.Log
import com.topjohnwu.superuser.Shell
import ru.yourok.torrserve.BuildConfig
import ru.yourok.torrserve.app.App
import ru.yourok.torrserve.server.api.Api
import ru.yourok.torrserve.settings.Credentials
import ru.yourok.torrserve.settings.Settings
import ru.yourok.torrserve.settings.Settings.useLocalAuth
import java.io.File
import java.io.IOException

class ServerFile : File(App.context.filesDir, "torrserver") {
    private val TAG = "ServerFile"
    private val lock = Any()

    // LAZY: these touch StorageManager (Binder IPC via getExternalFilesDir)
    // and must NOT run on the main thread during Service instantiation.
    private val setspath: String by lazy { Settings.getTorrPath() }
    private val logfpath: String by lazy { Settings.logPath() }
    private val logfile: String by lazy {
        if (logfpath.isNotEmpty()) File(logfpath, "torrserver.log").path else "/dev/null"
    }
    private val accsFile: File by lazy { File(setspath, "accs.db") }

    val replacement = ServerReplacement(this, File(App.context.filesDir, "torrserver_previous"))

    fun run() {
        if (!exists())
            return
        synchronized(lock) {
            // The old shellJob guard was per-instance and could get out of sync
            // when stop() was called on a different ServerFile instance than run().
            // Check the actual process instead, so any instance can run() safely.
            if (isRunning()) {
                if (BuildConfig.DEBUG) Log.d(TAG, "run(): already running, skip")
                return
            }

            val argsArr = mutableListOf<String>()
            if (useLocalAuth()) {
                // better no server than an open one the user believes to be protected
                val credentials = Credentials.parse(Settings.getServerAuth())
                    ?: throw ServerLoginException("no login for the local server")
                storeAccs(credentials)
                argsArr.add("--httpauth")
            }
            if (Settings.isWebDAVStart())
                argsArr.add("--webdav")
            val args = argsArr.joinToString(" ")

            Shell.enableVerboseLogging = BuildConfig.DEBUG
            if (BuildConfig.DEBUG) Log.d(TAG, "CMD: $path -k --path $setspath --logpath $logfile $args 1>>$logfile 2>&1 &")
            val shell = if (Settings.isRootStart())
                Shell.Builder.create().build()
            else
                Shell.Builder.create()
                    .setFlags(Shell.FLAG_NON_ROOT_SHELL)
                    .build()
            shell.newJob()
                .add("export GODEBUG=madvdontneed=1")
                .add("$path -k --path $setspath --logpath $logfile $args 1>>$logfile 2>&1 &")
                .exec()
        }
    }

    /** Asks the local server to stop and kills it when it doesn't. Returns false when it still runs. */
    fun shutdown(): Boolean {
        // with a remote server selected the request would stop that one
        if (TorrService.isLocal() && Api.echo().isNotEmpty()) {
            Api.shutdown()
            waitUntil(3000) { Api.echo().isEmpty() }
        }
        if (!isRunning()) {
            return true
        }
        Log.w(TAG, "process alive after shutdown request, forcing kill")
        stop()
        return waitUntil(2000) { !isRunning() }
    }

    private fun waitUntil(timeoutMs: Long, isDone: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!isDone()) {
            if (System.currentTimeMillis() >= deadline) {
                return false
            }
            Thread.sleep(100)
        }
        return true
    }

    fun stop() {
        if (!exists())
            return
        synchronized(lock) {
            Shell.enableVerboseLogging = BuildConfig.DEBUG
            // killall matches the kernel comm name, which is truncated to 15 chars.
            val procName = this.name.take(15)
            var killed = false
            if (Shell.rootAccess()) {
                try {
                    Shell.su("killall -9 $procName").exec()
                    killed = true
                } catch (e: Exception) {
                    if (BuildConfig.DEBUG) Log.w(TAG, "su kill failed: ${e.message}")
                }
            }
            // do nothing with -k startup switch?
            if (!killed) {
                try {
                    Shell.sh("killall -9 $procName").exec()
                } catch (e: Exception) {
                    if (BuildConfig.DEBUG) Log.w(TAG, "sh kill failed: ${e.message}")
                }
            }
        }
    }

    fun isRunning(): Boolean {
        if (!exists()) return false
        val procName = this.name

        // 1. /proc scan — kernel interface, present on every Android.
        val dirs = File("/proc").listFiles { f -> f.isDirectory && f.name.all(Char::isDigit) }
        if (dirs != null) {
            for (dir in dirs) {
                try {
                    if (File(dir, "comm").readText().trim() == procName) return true
                } catch (_: Exception) {
                    // process vanished between listing and read, or unreadable — skip
                }
            }
            // A negative /proc result is trustworthy only if /proc isn't filtered
            // for our UID, and we're not looking for a root-owned process we may
            // not be able to see. Otherwise fall back to the shell.
            if (canSeeOtherUids() && !Settings.isRootStart()) return false
        }
        // 2. Filtered /proc, enumeration failed, or root-started server — shell fallback.
        return isRunningViaShell(procName)
    }

    private fun canSeeOtherUids(): Boolean =
        try {
            File("/proc/1/comm").canRead()
        } catch (_: Exception) {
            false
        }

    private fun isRunningViaShell(procName: String): Boolean {
        val truncated = procName.take(15)

        // pidof: exit 0 + output => found; exit 1 => not found; exit 127 => command missing.
        try {
            val r = Shell.sh("pidof $truncated").exec()
            if (r.isSuccess && r.out.any { it.isNotBlank() }) return true
            if (r.code == 1) return false
        } catch (_: Exception) {
        }

        // ps + grep (exclude the grep process itself). grep exit 1 => not found.
        for (cmd in listOf(
            "ps -A | grep -w $truncated | grep -v grep",
            "ps | grep -w $truncated | grep -v grep"
        )) {
            try {
                val r = Shell.sh(cmd).exec()
                if (r.isSuccess && r.out.any { it.isNotBlank() }) return true
                if (r.code == 1) return false
            } catch (_: Exception) {
            }
        }

        // Last resort for root-started servers: ask root. If su is unavailable
        // (stub, prompt, permission) we can't tell — err toward "running" so the
        // stop path still attempts the kill.
        if (Settings.isRootStart()) {
            try {
                val r = Shell.su("pidof $truncated").exec()
                if (r.isSuccess && r.out.any { it.isNotBlank() }) return true
                if (r.code == 1) return false
            } catch (_: Exception) {
            }
        }

        // Could not determine liveness — err toward "running".
        return true
    }

    // Without a readable accounts file the server streams to everyone, even with --httpauth.
    private fun storeAccs(credentials: Credentials) {
        val newFile = File(setspath, "accs.db.new")
        try {
            newFile.writeText(credentials.toAccountsJson())
        } catch (e: IOException) {
            throw ServerLoginException("can't write the server accounts: ${e.message}")
        }
        if (!newFile.renameTo(accsFile)) {
            throw ServerLoginException("can't replace the server accounts")
        }
    }
}
