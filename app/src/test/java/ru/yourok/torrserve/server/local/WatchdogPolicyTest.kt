package ru.yourok.torrserve.server.local

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchdogPolicyTest {
    private val policy = WatchdogPolicy()

    private fun silence(pings: Int, processRunning: Boolean): List<WatchdogAction> {
        return List(pings) { policy.onSilence(processRunning) }
    }

    @Test
    fun dead_server_is_relaunched_on_the_second_silent_ping() {
        assertEquals(listOf(WatchdogAction.WAIT, WatchdogAction.RELAUNCH), silence(2, processRunning = false))
    }

    @Test
    fun live_process_gets_eight_pings_before_it_is_relaunched() {
        assertEquals(List(7) { WatchdogAction.WAIT } + WatchdogAction.RELAUNCH, silence(8, processRunning = true))
    }

    @Test
    fun one_ping_without_a_process_after_a_slow_live_server_waits() {
        silence(7, processRunning = true)
        assertEquals(listOf(WatchdogAction.WAIT, WatchdogAction.RELAUNCH), silence(2, processRunning = false))
    }

    @Test
    fun new_process_gets_the_full_time_after_a_ping_without_one() {
        silence(7, processRunning = true)
        silence(1, processRunning = false)
        assertEquals(List(7) { WatchdogAction.WAIT }, silence(7, processRunning = true))
    }

    @Test
    fun an_answer_starts_the_count_again() {
        silence(7, processRunning = true)
        policy.onAnswer()
        assertEquals(List(7) { WatchdogAction.WAIT }, silence(7, processRunning = true))
    }

    @Test
    fun relaunched_server_gets_the_full_time_to_start() {
        silence(2, processRunning = false)
        assertEquals(List(7) { WatchdogAction.WAIT }, silence(7, processRunning = true))
    }

    @Test
    fun gives_up_after_five_relaunches_without_an_answer() {
        val relaunches = silence(10, processRunning = false).count { it == WatchdogAction.RELAUNCH }
        assertEquals(5, relaunches)
        assertEquals(listOf(WatchdogAction.WAIT, WatchdogAction.GIVE_UP), silence(2, processRunning = false))
    }

    @Test
    fun an_answer_allows_five_more_relaunches() {
        silence(10, processRunning = false)
        policy.onAnswer()
        assertEquals(5, silence(10, processRunning = false).count { it == WatchdogAction.RELAUNCH })
    }
}
