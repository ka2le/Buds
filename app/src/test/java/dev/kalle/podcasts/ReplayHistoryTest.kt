package dev.kalle.podcasts

import org.junit.Assert.*
import org.junit.Test

class ReplayHistoryTest {
    private val show = Podcast("show", "", "Low Tide")
    private val finished = Episode("a", show.id, "a", "Shell", "", "", played = true, position = 24_000)
    private val original = Library(episodes = listOf(finished), podcasts = listOf(show), selectedEpisode = "a")
    private val history = ReplayHistory()
    private val attempt = ReplayHistory.Attempt("a")

    @Test fun failedReplayRestoresOnlyTheCheckAndKeepsRetryOutOfTheBacklogCount() {
        val starting = history.begin(original, "a", attempt)
        assertFalse(starting.episodes.single().played)
        val failed = history.playbackEnded(starting, attempt, failedAtStart = true)
        assertEquals(finished.copy(position = 0), failed.episodes.single())
        assertEquals("a", failed.selectedEpisode)
        assertEquals(0, failed.episodes.count { !it.played })
        assertTrue(failed.visibleEpisodes(show).isEmpty())
        assertEquals("a", failed.visibleEpisodes(show, playbackErrorId = "a").single().id)
        val retry = ReplayHistory.Attempt("a")
        val again = history.begin(failed, "a", retry)
        assertEquals(failed, history.playbackEnded(again, retry, true))
    }

    @Test fun failureAfterProgressOrAFileCannotRestoreHistory() {
        val starting = history.begin(original, "a", attempt)
        val progressed = starting.withPosition("a", 123, null)
        assertSame(progressed, history.playbackEnded(progressed, attempt, true))
        history.begin(original, "a", attempt)
        assertSame(starting, history.playbackEnded(starting, attempt, false))
        val saved = starting.copy(episodes = listOf(starting.episodes.single().copy(localFile = "good.audio")))
        history.begin(original, "a", attempt)
        assertSame(saved, history.playbackEnded(saved, attempt, true, "old.audio"))
        history.begin(original, "a", attempt)
        assertTrue(history.playbackEnded(saved, attempt, true, "good.audio").episodes.single().played)
    }

    @Test fun laterEditsProgressFollowedByRewindAndCancellationAllSupersedeTheAttempt() {
        val starting = history.begin(original, "a", attempt)
        history.forget("a")
        val edited = starting.markSelected(setOf("a"), true).markSelected(setOf("a"), false)
        assertSame(edited, history.playbackEnded(edited, attempt, true))
        val transfer = history.begin(original, "a")
        history.forget("a")
        assertSame(transfer, history.downloadFailed(transfer, "a"))
        val rewound = history.begin(original, "a", attempt).withPosition("a", 123, null).withPosition("a", 0, null)
        history.playbackEnded(rewound, attempt, false)
        assertSame(rewound, history.playbackEnded(rewound, attempt, true))
    }

    @Test fun downloadErrorSurvivesFilteringAndSuccessfulRetryReopensEpisode() {
        val starting = history.begin(original, "a")
        val failed = history.downloadFailed(starting, "a")
        val error = failed.episodes.single().copy(downloadError = "offline")
        assertTrue(error.played)
        assertEquals(error, failed.copy(episodes = listOf(error)).visibleEpisodes(show).single())
        val marked = failed.copy(episodes = listOf(error)).markSelected(setOf("a"), true)
        assertTrue(marked.visibleEpisodes(show, playbackErrorId = "a").isEmpty())
        assertEquals(error, marked.visibleEpisodes(show.copy(hidePlayed = false)).single())
        val next = history.begin(failed, "a")
        history.forget("a")
        assertFalse(next.episodes.single().played)
        assertSame(next, history.downloadFailed(next, "a"))
        assertSame(next, history.downloadFailed(history.begin(next, "a"), "a"))
    }

    @Test fun overlappingFileAndPlaybackWaitForBothFailuresAndIgnoreOutdatedCallbacks() {
        val transfer = history.begin(original, "a")
        val stream = history.begin(transfer, "a", attempt)
        val retry = ReplayHistory.Attempt("a")
        history.begin(stream, "a", retry)
        assertSame(stream, history.playbackEnded(stream, attempt, true))
        assertSame(stream, history.downloadFailed(stream, "a"))
        assertTrue(history.playbackEnded(stream, retry, true).episodes.single().played)
        val again = history.begin(original, "a", attempt)
        history.begin(again, "a")
        assertSame(again, history.playbackEnded(again, attempt, true))
        assertTrue(history.downloadFailed(again, "a").episodes.single().played)
    }
}
