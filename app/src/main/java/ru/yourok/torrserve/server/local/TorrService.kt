package ru.yourok.torrserve.server.local

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import ru.yourok.torrserve.BuildConfig
import ru.yourok.torrserve.R
import ru.yourok.torrserve.ad.ADManager
import ru.yourok.torrserve.app.App
import ru.yourok.torrserve.atv.Utils
import ru.yourok.torrserve.server.api.Api
import ru.yourok.torrserve.server.local.services.NotificationHolder
import ru.yourok.torrserve.server.local.services.NTS
import ru.yourok.torrserve.settings.Settings
import ru.yourok.torrserve.settings.Settings.isAccessibilityOn
import ru.yourok.torrserve.utils.Accessibility
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class TorrService : Service() {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)
    private val serviceScope = CoroutineScope(EmptyCoroutineContext)
    private var watchdog: Job? = null
    private val TAG = "TorrService"

    // LAZY: never constructed on the main thread during Service instantiation.
    // First access happens inside serviceScope.launch (IO / shell thread).
    private val serverFile by lazy { ServerFile() }

    override fun onBind(p0: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            try {
                ADManager.get()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        job.cancel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            // Resurrected by the OS after a crash — do NOT restart the server.
            // Note: serverFile is lazy, so this path never touches storage.
            Log.w(TAG, "null intent (resurrected) — stopping")
            stopSelf()
            return START_NOT_STICKY
        }
        val needToMoveToForeground = intent.getBooleanExtra(NEED_FOREGROUND_KEY, false)
        when (intent.action) {
            ACTION_START -> {
                startServer(needToMoveToForeground)
                startWatchdog()
                return START_STICKY
            }
            ACTION_STOP -> {
                watchdog?.cancel()
                stopServer(intent.hasExtra("forceclose"))
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun startServer(needForeground: Boolean = false) {
        serviceScope.launch {
            val accSwitchOn = isAccessibilityOn()
            if (BuildConfig.DEBUG) Log.d(TAG, "startServer(needForeground:$needForeground) accSwitshOn: $accSwitchOn")

            if (isLocal() && accSwitchOn && !Accessibility.isEnabledService(App.context)) {
                if (BuildConfig.DEBUG) Log.d(TAG, "Try to enable AssessibilityService")
                Accessibility.enableService(App.context, true)
            }

            if (serverFile.exists() && isLocal() && Api.echo().isEmpty()) {
                if (needForeground) { // fix start local server on boot
                    val builder = NotificationCompat.Builder(this@TorrService, NTS.CHANNEL_ID)
                        .setSmallIcon(R.mipmap.ic_launcher)
                        .setContentTitle(getString(R.string.app_name))
                        .setContentText("Start Foreground")
                        .setPriority(NotificationCompat.PRIORITY_DEFAULT)

                    ServiceCompat.startForeground(
                        this@TorrService,
                        NTS.NOTIFICATION_ID,
                        builder.build(),
                        FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                }
                serverFile.run()
                NotificationHolder.bind(this@TorrService)
            }

            Utils.updateAtvCards()
        }
    }

    // Android can kill the server binary at any time (OOM killer, phantom
    // process killer). While this service is alive, ping the server and relaunch
    // it when it's gone or hangs; the next start() resumes after giving up.
    // Main thread only, so concurrent starts can't leave a second watchdog behind.
    private fun startWatchdog() {
        if (watchdog?.isActive == true) {
            return
        }
        watchdog = scope.launch {
            val policy = WatchdogPolicy()
            while (isActive) {
                delay(WATCHDOG_INTERVAL)
                if (!isLocal() || !serverFile.exists() || Api.echo().isNotEmpty()) {
                    policy.onAnswer()
                    continue
                }
                when (policy.onSilence(serverFile.isRunning())) {
                    WatchdogAction.WAIT -> {}
                    WatchdogAction.RELAUNCH -> relaunchServer()
                    WatchdogAction.GIVE_UP -> {
                        Log.e(TAG, "Watchdog: server doesn't come back, giving up")
                        return@launch
                    }
                }
            }
        }
    }

    private suspend fun relaunchServer() {
        // the pings also fail when the server is being stopped on purpose, and
        // by now a new start may already have launched another one
        currentCoroutineContext().ensureActive()
        Log.w(TAG, "Watchdog: server not responding, restarting")
        serverFile.stop()
        // run() does nothing while the killed process is still listed
        withTimeoutOrNull(2000.milliseconds) {
            while (serverFile.isRunning()) {
                delay(100.milliseconds)
            }
        }
        currentCoroutineContext().ensureActive()
        try {
            serverFile.run()
        } catch (e: Exception) {
            // no shell can be started, e.g. when memory is short
            Log.w(TAG, "Watchdog: restart failed: ${e.message}")
        }
    }

    private fun stopServer(forceClose: Boolean) {
        if (BuildConfig.DEBUG) Log.d(TAG, "stopServer ENTERED forceClose=$forceClose acc=${isAccessibilityOn()}")
        serviceScope.launch {
            // val accOn = isAccessibilityOn()
            if (isLocal()) {
                var shutdownAttempted = false
                try {
                    if (Api.echo().isNotEmpty()) {
                        shutdownAttempted = true
                        withTimeoutOrNull(2000.milliseconds) { Api.shutdown() }
                        val deadline = System.currentTimeMillis() + 3000
                        while (System.currentTimeMillis() < deadline && Api.echo().isNotEmpty()) {
                            delay(200.milliseconds)
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "graceful shutdown failed: ${e.message}")
                }
                // Kill fallback — for HTTP-hung (echo empty but process up)
                // or shutdown() didn't actually stop it.
                if (serverFile.isRunning()) {
                    Log.w(TAG, "process alive after shutdown(attempted=$shutdownAttempted) — forcing kill")
                    serverFile.stop()
                    val deadline = System.currentTimeMillis() + 2000
                    while (System.currentTimeMillis() < deadline && serverFile.isRunning()) {
                        delay(100.milliseconds)
                    }
                    if (serverFile.isRunning()) {
                        Log.e(TAG, "server survived killall — kill guard active; state uncertain")
                    }
                }
            }
            NotificationHolder.unbind(this@TorrService)
            stopSelf()
            // Exit the process after the stop sequence:
            if (forceClose) {
                exitProcess(0)
            }
        }
    }

    companion object {
        const val ACTION_START = "ru.yourok.torrserve.server.action_start"
        const val ACTION_STOP = "ru.yourok.torrserve.server.action_stop"
        const val NEED_FOREGROUND_KEY = "need_foreground"
        private val WATCHDOG_INTERVAL = 15.seconds

        fun start() {
            val context = App.context
            val intent = Intent(context, TorrService::class.java)
            intent.action = ACTION_START
            intent.putExtra(NEED_FOREGROUND_KEY, false)
            try {
                context.startService(intent)
            } catch (_: IllegalStateException) {
                if (isLocal()) { // avoid ANR on remote
                    intent.putExtra(NEED_FOREGROUND_KEY, true)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        try {
                            context.startForegroundService(intent)
                        } catch (_: Exception) {
                            // need then call Service.startForeground() or ANR
                        }
                    }
                }
            }
        }

        fun stop(forceClose: Boolean = false) {
            val context = App.context
            val intent = Intent(context, TorrService::class.java)
            intent.action = ACTION_STOP
            if (forceClose) intent.putExtra("forceclose", true)
            try {
                context.startService(intent)
            } catch (ex: Exception) {
                ex.printStackTrace()
            }
        }

        fun wait(timeout: Int = -1): Boolean {
            var count = 0
            if (timeout < 0)
                count = -20
            while (Api.echo() == "") {
                Thread.sleep(1000)
                count++
                if (count > timeout)
                    return false
            }
            return true
        }

        fun isLocal(): Boolean {
            val host = Settings.getHost()
            return host.contains("://127.0.0.1") || host.contains("://localhost")
        }

        fun isInstalled(): Boolean = ServerFile().exists()
    }
}