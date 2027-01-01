package dev.kalle.podcasts

import org.junit.Assert.*
import org.junit.Test

class SleepTimerTest {
    @Test fun onlyAnExplicitUnresolvedStopSurvivesSavingAndRestoringTheEndpoint() {
        val episode = Episode("a", "show", "a", "A", "", "", duration = 310_000, localFile = "a.audio")
        val next = episode.copy(id = "b", localFile = "b.audio")
        val original = Library(podcasts = listOf(Podcast("show", "", "Show")), episodes = listOf(episode, next), selectedEpisode = "a")
        val end = original.withPosition("a", 310_000, 310_000)
        assertNull(end.sleepFinish())
        val stopped = end.withPosition("a", 310_000, 310_000, sleepStop = true)
        val restored = stopped.withPosition("a", 310_000, null).validatedSleepStop()
        assertEquals(SleepFinish("a", "b", true), restored.sleepFinish())
        assertEquals(restored.sleepFinish(), restored.withPosition("a", 310_019, 310_000).sleepFinish())
        assertEquals(SleepFinish("a", null, false),
            restored.copy(preferences = Preferences(deleteFinished = false, playNext = false)).sleepFinish())
        assertNull(restored.withPosition("a", 0, null).sleepFinish())
        assertNull(restored.withPosition("a", 295_000, null).sleepFinish())
        assertNull(restored.markSelected(setOf("a"), true).sleepStoppedAtEnd)
        assertNull(restored.copy(selectedEpisode = "b").validatedSleepStop().sleepStoppedAtEnd)
        assertNull(restored.copy(episodes = listOf(next)).validatedSleepStop().sleepStoppedAtEnd)
        assertNull(original.withPosition("b", 310_000, null, sleepStop = true).sleepStoppedAtEnd)
        assertSame(restored, restored.withPosition("b", 0, null))
    }

    @Test fun activeModesHaveDistinctCompactLabels() {
        assertNull(SleepTimerState().shortLabel)
        assertEquals("End", SleepTimerState(episodeId = "a").shortLabel)
        assertEquals("5m", SleepTimerState(remainingMs = 241_000).shortLabel)
        assertEquals("1m", SleepTimerState(remainingMs = 60_000).shortLabel)
        assertEquals("1s", SleepTimerState(remainingMs = 1).shortLabel)
    }

    @Test fun finishingIsOnlyOfferedForTheMatchingSleepStopAndRespectsCleanupAndAutoplay() {
        val show = Podcast("show", "", "Show")
        val stopped = Episode("a", "show", "a", "Last", "", "", duration = 17_000, position = 17_000, localFile = "a.audio")
        val next = stopped.copy(id = "b", position = 0, localFile = "b.audio")
        val library = Library(podcasts = listOf(show), episodes = listOf(stopped, next), selectedEpisode = "a")
        assertNull(library.sleepFinish(null))
        assertNull(library.sleepFinish("b"))
        assertNull(library.markSelected(setOf("a"), true).sleepFinish("a"))
        assertEquals(SleepFinish("a", "b", true), library.sleepFinish("a"))
        assertEquals(SleepFinish("a", null, true), library.copy(episodes = listOf(stopped)).sleepFinish("a"))
        val keep = library.copy(podcasts = listOf(show.copy(overrides = Overrides(deleteFinished = false))))
        assertEquals(SleepFinish("a", null, false), keep.copy(preferences = Preferences(playNext = false)).sleepFinish("a"))
        assertEquals(stopped, library.episode("a"))
    }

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
