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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.yourok.torrserve.BuildConfig
import ru.yourok.torrserve.R
import ru.yourok.torrserve.app.App
import ru.yourok.torrserve.atv.Utils
import ru.yourok.torrserve.server.api.Api
import ru.yourok.torrserve.server.local.services.NotificationHolder
import ru.yourok.torrserve.server.local.services.NTS
import ru.yourok.torrserve.settings.ServerAddress
import ru.yourok.torrserve.settings.Settings
import ru.yourok.torrserve.settings.Settings.isAccessibilityOn
import ru.yourok.torrserve.utils.Accessibility
import kotlin.coroutines.EmptyCoroutineContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.seconds

class TorrService : Service() {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)
    private val serviceScope = CoroutineScope(EmptyCoroutineContext)
    private var watchdog: Job? = null
    private var restartJob: Job? = null
    private val isNotificationShown = AtomicBoolean()

    // Starting and stopping take seconds and are never mixed: a stop must not hit the server a later start launches.
    private val serverMutex = Mutex()

    @Volatile
    private var isLaunched = false
    private val TAG = "TorrService"

    // LAZY: never constructed on the main thread during Service instantiation.
    // First access happens inside serviceScope.launch (IO / shell thread).
    private val serverFile by lazy { ServerFile() }

    override fun onBind(p0: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        job.cancel()
        hideNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            // Resurrected by the OS after the process died. The server died with it, and only
            // Exit may keep it off; Exit itself never gets here, ACTION_STOP isn't sticky.
            if (!isLocal()) {
                stopSelf()
                return START_NOT_STICKY
            }
            Log.w(TAG, "null intent (resurrected) — starting the server again")
            startServer(isResurrected = true)
            startWatchdog()
            return START_STICKY
        }
        if (intent.getBooleanExtra(NEED_FOREGROUND_KEY, false)) {
            moveToForeground()
        }
        when (intent.action) {
            ACTION_START -> {
                startServer()
                startWatchdog()
                return START_STICKY
            }
            ACTION_RESTART -> {
                restartServer()
                startWatchdog()
                return START_STICKY
            }
            ACTION_STOP -> {
                watchdog?.cancel()
                restartJob?.cancel()
                stopServer(intent.hasExtra("forceclose"), startId)
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    // startForegroundService() obliges the service to get here at once, whatever happens to the server
    private fun moveToForeground() {
        NTS.createChannel(this)
        val builder = NotificationCompat.Builder(this, NTS.CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Start Foreground")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        ServiceCompat.startForeground(
            this,
            NTS.NOTIFICATION_ID,
            builder.build(),
            FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    private fun startServer(isResurrected: Boolean = false) {
        serviceScope.launch {
            val accSwitchOn = isAccessibilityOn()
            if (BuildConfig.DEBUG) Log.d(TAG, "startServer(isResurrected:$isResurrected) accSwitshOn: $accSwitchOn")

            // it may open the system settings, which mustn't cover a running player
            if (!isResurrected && isLocal() && accSwitchOn && !Accessibility.isEnabledService(App.context)) {
                if (BuildConfig.DEBUG) Log.d(TAG, "Try to enable AssessibilityService")
                Accessibility.enableService(App.context, true)
            }

            serverMutex.withLock {
                if (serverFile.exists() && isLocal()) {
                    if (Api.echo().isEmpty()) {
                        launchServer()
                    }
                    showNotification()
                } else {
                    ServiceCompat.stopForeground(this@TorrService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                }
            }

            Utils.updateAtvCards()
        }
    }

    private fun launchServer() {
        isLaunched = false
        try {
            serverFile.run()
            isLaunched = true
        } catch (e: ServerLoginException) {
            Log.e(TAG, "server not launched: ${e.message}")
            App.toast(R.string.server_login_missing, true)
        } catch (e: Exception) {
            // no shell can be started, e.g. when memory is short; the watchdog tries again
            Log.w(TAG, "server launch failed: ${e.message}")
        }
    }

    private fun restartServer() {
        restartJob?.cancel()
        restartJob = scope.launch {
            serverMutex.withLock {
                if (isLocal() && serverFile.exists()) {
                    relaunchServer()
                    showNotification()
                }
            }
        }
    }

    // The holder counts its clients, this service is one of them however often it is started.
    private fun showNotification() {
        if (isNotificationShown.compareAndSet(false, true)) {
            NotificationHolder.bind(this)
        }
    }

    private fun hideNotification() {
        if (isNotificationShown.compareAndSet(true, false)) {
            NotificationHolder.unbind(this)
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
            var installedAt = serverFile.lastModified()
            while (isActive) {
                delay(WATCHDOG_INTERVAL)
                if (!isLocal() || !serverFile.exists()) {
                    policy.onAnswer()
                    continue
                }
                if (serverFile.lastModified() != installedAt) {
                    // the silence so far was about the server that has been replaced
                    installedAt = serverFile.lastModified()
                    policy.onAnswer()
                }
                // read before the ping: an update installed during it hasn't answered yet
                val isUnproven = serverFile.replacement.isUnproven
                if (Api.echo().isNotEmpty()) {
                    policy.onAnswer()
                    if (isUnproven) {
                        serverFile.replacement.confirm(installedAt)
                    }
                    continue
                }
                when (policy.onSilence(serverFile.isRunning())) {
                    WatchdogAction.WAIT -> {}
                    WatchdogAction.RELAUNCH -> {
                        Log.w(TAG, "Watchdog: server not responding, restarting")
                        // without a launch, e.g. for want of a shell, the silence says nothing about the update
                        val isUpdateBroken = isUnproven && isLaunched
                        serverMutex.withLock {
                            relaunchServer(brokenUpdate = if (isUpdateBroken) installedAt else null)
                        }
                    }
                    WatchdogAction.GIVE_UP -> {
                        Log.e(TAG, "Watchdog: server doesn't come back, giving up")
                        return@launch
                    }
                }
            }
        }
    }

    /** Only with [serverMutex] held. [brokenUpdate]: install time of an update that never answered and is to be undone. */
    private suspend fun relaunchServer(brokenUpdate: Long? = null) {
        // the pings also fail when the server is being stopped on purpose, and
        // by now a new start may already have launched another one
        currentCoroutineContext().ensureActive()
        // run() does nothing while the killed process is still listed
        if (!serverFile.shutdown()) {
            Log.e(TAG, "server survived killall — it keeps running with its old settings")
        }
        currentCoroutineContext().ensureActive()
        if (brokenUpdate != null) {
            if (serverFile.replacement.undo(brokenUpdate)) {
                Log.w(TAG, "the new server never answered, the previous one is back")
                Settings.setServerUpdateUndone(true)
            } else {
                Log.e(TAG, "the update can't be undone")
            }
        }
        launchServer()
    }

    private fun stopServer(forceClose: Boolean, startId: Int) {
        if (BuildConfig.DEBUG) Log.d(TAG, "stopServer ENTERED forceClose=$forceClose acc=${isAccessibilityOn()}")
        serviceScope.launch {
            serverMutex.withLock {
                if (!serverFile.shutdown()) {
                    Log.e(TAG, "server survived killall — kill guard active; state uncertain")
                }
                hideNotification()
                // Exit the process after the stop sequence:
                if (forceClose) {
                    stopSelf()
                    exitProcess(0)
                }
                stopSelf(startId) // a start that came in meanwhile keeps the service
            }
        }
    }

    companion object {
        const val ACTION_START = "ru.yourok.torrserve.server.action_start"
        const val ACTION_STOP = "ru.yourok.torrserve.server.action_stop"
        const val ACTION_RESTART = "ru.yourok.torrserve.server.action_restart"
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

        /**
         * Stops the local server and starts it again with the current settings; only from a visible screen.
         * A preference listener may call it before its change is saved, the service gets the request afterwards.
         */
        fun restart() {
            val context = App.context
            val intent = Intent(context, TorrService::class.java)
            intent.action = ACTION_RESTART
            context.startService(intent)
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

        fun isLocal(): Boolean = ServerAddress.isLocal(Settings.getHost())

        fun isInstalled(): Boolean = ServerFile().exists()
    }
}