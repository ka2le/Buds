package dev.kalle.podcasts

import org.junit.Assert.*
import org.junit.Test

class SleepTimerTest {
    @Test fun countsListeningTimeAndExpiresOnlyOnce() {
        val timer = SleepTimer()
        timer.set(SleepTimerState(remainingMs = 1000), 0, true)
        assertFalse(timer.update(400, false))
        assertEquals(600L, timer.state.remainingMs)
        assertFalse(timer.update(60_000, true)) // pause/buffering, independent of media position/speed
        assertTrue(timer.update(60_600, false)) // accounts final interval even on isPlaying=false
        assertFalse(timer.state.active)
        assertFalse(timer.update(90_000, true))
    }
    @Test fun endLimitIsBoundToSelectedEpisodeAndConsumedOnce() {
        val timer = SleepTimer()
        timer.set(SleepTimerState(episodeId = "a"), 0, true)
        assertFalse(timer.update(60_000, false))
        assertFalse(timer.ended("b"))
        assertTrue(timer.ended("a"))
        assertFalse(timer.ended("a"))
        timer.set(SleepTimerState(episodeId = "a"), 60_000, false)
        timer.transition("b")
        assertFalse(timer.state.active)
    }
    @Test fun durationSurvivesEpisodeChangeAndOffNeverRearms() {
        val timer = SleepTimer()
        timer.set(SleepTimerState(remainingMs = 1000), 0, true)
        timer.transition("b")
        assertFalse(timer.update(500, true))
        timer.set(timer.state.copy(remainingMs = timer.state.remainingMs!! + 300_000), 500, true)
        assertEquals(300_500L, timer.state.remainingMs)
        timer.set(SleepTimerState(), 500, true)
        assertFalse(timer.update(999_999, true))
        assertFalse(timer.state.active)
    }
}
