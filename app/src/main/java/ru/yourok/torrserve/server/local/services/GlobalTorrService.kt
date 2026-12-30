package ru.yourok.torrserve.server.local.services

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Intent
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import ru.yourok.torrserve.BuildConfig
import ru.yourok.torrserve.server.api.Api
import ru.yourok.torrserve.server.local.ServerFile
import ru.yourok.torrserve.server.local.TorrService

@SuppressLint("AccessibilityPolicy")
class GlobalTorrService : AccessibilityService() {
    private val serverFile = ServerFile()
    private val TAG = javaClass.simpleName.take(21)

    override fun onServiceConnected() {
        if (!serverFile.exists() || !TorrService.isLocal()) return
        if (BuildConfig.DEBUG) Log.d(TAG, "onServiceConnected()")
        // Don't block the main thread: do the shutdown/wait/start on a background thread.
        Thread {
            // a silent one is left alone, it may just be starting
            if (Api.echo().isNotEmpty()) {
                serverFile.shutdown()
            }
            // not serverFile.run(): the watchdog lives in TorrService, and after a crash
            // the system may bring back this service only
            TorrService.start()
        }.start()
        NotificationHolder.bind(this)
        NotificationHolder.refresh()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        NotificationHolder.unbind(this)
        if (BuildConfig.DEBUG) Log.d(TAG, "onUnbind: stopping server")
        // Accessibility is the keep-alive in this mode. If the service unbinds,
        // the user disabled accessibility (or the binding is being torn down) —
        // stop the server symmetrically with onServiceConnected starting it.
        Thread {
            serverFile.shutdown()
        }.start()
        return false
    }
}