package ru.yourok.torrserve.server.local

enum class WatchdogAction { WAIT, RELAUNCH, GIVE_UP }

/** Decides from consecutive pings when the local server has to be relaunched. */
class WatchdogPolicy {
    private var hungPings = 0
    private var deadPings = 0
    private var relaunches = 0

    fun onAnswer() {
        hungPings = 0
        deadPings = 0
        relaunches = 0
    }

    fun onSilence(processRunning: Boolean): WatchdogAction {
        if (processRunning) {
            hungPings++
            deadPings = 0
        } else {
            deadPings++
            hungPings = 0
        }
        if (hungPings < HUNG_PINGS && deadPings < DEAD_PINGS) {
            return WatchdogAction.WAIT
        }
        if (relaunches == MAX_RELAUNCHES) {
            return WatchdogAction.GIVE_UP
        }
        hungPings = 0
        deadPings = 0
        relaunches++
        return WatchdogAction.RELAUNCH
    }

    companion object {
        // The app itself restarts the server with a pause of a few seconds (new password,
        // accessibility service), so one ping without a process doesn't mean it died.
        const val DEAD_PINGS = 2

        // A live process may be busy with playback, or still waiting for DNS on startup.
        const val HUNG_PINGS = 8

        // Without an answer in between, more relaunches would only loop.
        const val MAX_RELAUNCHES = 5
    }
}
