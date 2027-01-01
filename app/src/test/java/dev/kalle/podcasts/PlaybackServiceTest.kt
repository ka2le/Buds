package dev.kalle.podcasts

import android.view.KeyEvent
import androidx.media3.common.PlaybackException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackServiceTest {
    @Test fun warningSwallowsToggleAndPauseUntilThreeSecondsAfterSpeechWithoutExtendingIt() = runTest {
        val warning = ListeningWarning { currentTime }
        val keys = listOf(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT)
        assertTrue(keys.none { warning.consumeKey(it, 0, currentTime) })
        warning.begin("challenge")
        advanceTimeBy(8_000)
        assertTrue(keys.all { warning.consumeKey(it, 0, currentTime) })
        assertFalse(warning.consumeKey(KeyEvent.KEYCODE_MEDIA_STOP, 0, currentTime))
        assertNull(warning.confirmation(visible = true))
        warning.finished()
        repeat(3) {
            assertTrue(keys.all { warning.consumeKey(it, 0, currentTime) })
            assertNull(warning.confirmation(visible = false))
            advanceTimeBy(999)
        }
        assertTrue(warning.blocksPress)
        val held = currentTime
        assertTrue(warning.consumeKey(KeyEvent.KEYCODE_MEDIA_PLAY, 0, held))
        advanceTimeBy(3)
        assertFalse(warning.blocksPress)
        assertTrue(warning.consumeKey(KeyEvent.KEYCODE_MEDIA_PLAY, 1, held))
        assertTrue(keys.none { warning.consumeKey(it, 0, currentTime) })
        assertFalse(warning.consumeKey(KeyEvent.KEYCODE_MEDIA_PLAY, 1, currentTime))
        assertEquals("challenge", warning.confirmation(visible = false))
        warning.clear()
        assertNull(warning.confirmation(visible = false))
        assertFalse(warning.consumeKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 1, held))
    }

    @Test fun screenOnlyBlockAllowsFreshRuleCheckAndNeverProvidesConfirmation() = runTest {
        val warning = ListeningWarning { currentTime }
        warning.begin(null)
        warning.finished()
        assertTrue(warning.blocksPress)
        advanceTimeBy(3_000)
        assertFalse(warning.blocksPress)
        assertNull(warning.confirmation(visible = true))
        warning.clear() // Allowed in the app after the rule changed, then paused.
        assertFalse(warning.consumeKey(KeyEvent.KEYCODE_MEDIA_PLAY, 0, currentTime))
        assertFalse(warning.consumeKey(KeyEvent.KEYCODE_HEADSETHOOK, 0, currentTime))
    }

    @Test fun failedVoiceStillRequiresVisibleWarningAndCancellationDiscardsApproval() {
        val warning = ListeningWarning { 0L }
        warning.begin("challenge")
        warning.voiceFailed()
        assertFalse(warning.blocksPress)
        assertNull(warning.confirmation(visible = false))
        assertEquals("challenge", warning.confirmation(visible = true))
        warning.begin("replacement")
        warning.clear()
        assertFalse(warning.blocksPress)
        assertNull(warning.confirmation(visible = true))
    }

    private val episode = Episode("b", "show", "b", "Second", "", "https://example.test/second",
        position = 12_000, duration = 120_000)

    private class Output : EpisodeOutput {
        override var id: String? = "a"
        override var position = 47_000L
        override var playWhenReady = false
        override var ended = false
        override var idle = false
        override var remote = false
        override var localFile: String? = null
        val replacements = mutableListOf<String>()
        override fun pause() { playWhenReady = false }
        override fun replace(episode: Episode, position: Long) {
            // Media3 retains the previous intent, including while preparing a different item.
            check(!playWhenReady || id == episode.id) { "New episode inherited audible playback" }
            replacements += episode.id
            id = episode.id
            localFile = episode.localFile
            this.position = position
        }
        override fun seek(position: Long) { this.position = position }
    }

    @Test fun playAfterRestoringASleepStopRewindsAnIdleSourceButRespectsAnImmediateSeek() {
        val saved = episode.copy(position = 120_000, localFile = "b.audio")
        fun restored(at: Long) = Output().apply {
            id = saved.id
            idle = true
            position = at
            localFile = saved.localFile
        }
        val output = restored(saved.position)
        assertTrue(output.selectForPlay(saved, busy = false, sleepStoppedAtEnd = "b"))
        assertEquals(0L, output.position)
        assertEquals(listOf("b"), output.replacements)
        assertEquals("b", output.id)
        val sought = restored(105_000)
        assertTrue(sought.selectForPlay(saved, busy = false, sleepStoppedAtEnd = "b"))
        assertEquals(105_000L, sought.position)
        val ordinary = restored(saved.position)
        assertTrue(ordinary.selectForPlay(saved, busy = false, sleepStoppedAtEnd = "a"))
        assertEquals(saved.position, ordinary.position)
    }

    @Test fun onlyReadFailuresOfTheActiveLocalFileAreIdentifiedAsDownloadErrors() {
        val saved = episode.copy(localFile = "b.audio")
        val badContainer = PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
        assertEquals("b", unreadableDownload(saved, "b.audio", false, badContainer))
        assertEquals("b", unreadableDownload(saved, "b.audio", false, PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
        assertNull(unreadableDownload(saved, null, false, badContainer))
        assertNull(unreadableDownload(saved, "a.audio", false, badContainer))
        assertNull(unreadableDownload(saved, "b.audio", true, badContainer))
        assertNull(unreadableDownload(saved, "b.audio", false, PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertNull(unreadableDownload(episode, null, false, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
    }

    @Test fun rapidSkipsUseTheLastOutputSeekEvenBeforeTheControllerRefreshes() {
        for (file in listOf(null, "b.audio")) {
            val source = episode.copy(localFile = file)
            val output = Output().apply { id = "b"; position = 74_534L }
            fun skip(delta: Long) = output.skipEpisode(source, delta, source.duration, busy = false)
            assertEquals(59_534L, skip(-15_000))
            assertEquals(44_534L, skip(-15_000))
            assertEquals(0L, skip(-60_000))
            assertEquals(30_000L, skip(30_000))
            assertEquals(90_000L, skip(60_000))
            assertEquals(120_000L, skip(60_000))
            assertNull(output.skipEpisode(source, -15_000, source.duration, busy = true))
            assertEquals(120_000L, output.position)
            output.id = "a"
            assertNull(skip(-15_000))
        }
    }

    @Test fun warningAndReadinessRefuseSelectionsUntilRestoredAndRequireFreshPlay() = runTest {
        for (temporary in listOf(ListeningGate.WARNING_ID, ListeningGate.READY_ID)) {
            val output = Output().apply { id = temporary; playWhenReady = true }
            val restore = launch {
                delay(500)
                output.pause()
                output.id = "a"
            }
            assertFalse(output.selectForPlay(episode, busy = true))
            output.seekEpisode(episode, 30_000, busy = true)
            assertEquals(temporary, output.id)
            restore.join()
            assertTrue(output.replacements.isEmpty())
            assertFalse(output.playWhenReady)
            assertTrue(output.selectForPlay(episode, busy = false))
            assertEquals("b", output.id)
            assertFalse(output.playWhenReady)
        }
    }

    @Test fun pendingCheckKeepsTheOriginalAndAnAudibleSwitchAlwaysPausesFirst() {
        val output = Output()
        assertFalse(output.selectForPlay(episode, busy = true))
        assertEquals("a", output.id)
        output.playWhenReady = true
        assertTrue(output.selectForPlay(episode, busy = false))
        assertFalse(output.playWhenReady)
        assertEquals(12_000L, output.position)
        assertTrue(output.selectForPlay(episode.copy(played = true), busy = false))
        assertEquals(0L, output.position)
    }

    @Test fun sameIdResumeAndFailedRetryUseNewDownloadAtLivePositionButCastKeepsNetwork() {
        val downloaded = episode.copy(localFile = "b.audio")
        for (error in listOf(false, true)) {
            val output = Output().apply { id = "b"; idle = error; playWhenReady = error }
            assertTrue(output.selectForPlay(downloaded, busy = false))
            assertEquals("b.audio", output.localFile)
            assertEquals(47_000L, output.position)
            assertFalse(output.playWhenReady)
            assertTrue(output.selectForPlay(downloaded, busy = false))
            assertEquals(listOf("b"), output.replacements)
        }
        val cast = Output().apply { id = "b"; remote = true }
        assertTrue(cast.selectForPlay(downloaded, busy = false))
        assertTrue(cast.replacements.isEmpty())
    }

    @Test fun pausedOfflineSeekSwitchesToFileBeforeSeekingAndDoesNotPlay() {
        val output = Output().apply { id = "b" }
        val downloaded = episode.copy(localFile = "b.audio")
        output.seekEpisode(downloaded, 95_000, busy = false)
        assertEquals("b.audio", output.localFile)
        assertEquals(95_000L, output.position)
        assertFalse(output.playWhenReady)
        assertTrue(output.selectForPlay(downloaded, busy = false))
        assertEquals(95_000L, output.position)
        assertEquals(listOf("b"), output.replacements)
    }

    @Test fun headsetPrepareAndLateDownloadRespectTheLiveSourceAndPosition() {
        val downloaded = episode.copy(localFile = "b.audio")
        val output = Output().apply { id = "b"; idle = true; playWhenReady = true }
        output.refreshDownload(downloaded)
        assertEquals("b.audio", output.localFile)
        assertFalse(output.playWhenReady)
        assertTrue(output.selectForPlay(downloaded, busy = false))
        assertEquals(47_000L, output.position)
        assertEquals(listOf("b"), output.replacements)

        val late = Output().apply { id = "b" }
        assertTrue(late.selectForPlay(episode, busy = false))
        late.position = 59_000
        late.refreshDownload(downloaded)
        assertEquals(59_000L, late.position)
        assertFalse(late.playWhenReady)
        late.id = "new"
        late.localFile = null
        late.refreshDownload(downloaded)
        assertEquals("new", late.id)
        assertNull(late.localFile)
    }

    @Test fun lastTransferSignalsIdleInEitherOrderAndDuplicatesDoNotOwnIt() = runTest {
        for (first in listOf("manual", "refresh")) {
            val jobs = DownloadJobs(this)
            val signals = mutableListOf<Boolean>()
            val observer = backgroundScope.launch { jobs.running.toList(signals) }
            runCurrent()
            val transfers = listOf("manual", "refresh").associateWith { CompletableDeferred<Unit>() }
            transfers.forEach { (id, done) -> jobs.start(id) { done.await() } }
            runCurrent()
            assertNull(jobs.start(first) { fail("duplicate") })
            transfers.getValue(first).complete(Unit)
            runCurrent()
            assertEquals(listOf(false, true), signals)
            transfers.values.forEach { it.complete(Unit) }
            runCurrent()
            assertEquals(listOf(false, true, false), signals)
            observer.cancel()
        }
    }

    @Test fun cancelledBeforeDispatchReleasesJobAndAllowsRetry() = runTest {
        val jobs = DownloadJobs(this)
        val cancelled = requireNotNull(jobs.start("manual") { fail("should not start") })
        cancelled.cancel()
        runCurrent()
        assertNull(jobs["manual"])
        assertFalse(jobs.running.value)
        var retries = 0
        val retry = requireNotNull(jobs.start("manual") { retries++ })
        cancelled.cancel()
        assertSame(retry, jobs["manual"])
        retry.join()
        assertEquals(1, retries)
        assertFalse(jobs.running.value)
    }

    @Test fun standbyAndPauseHaveNoTicksAndResumeKeepsBothCadences() = runTest {
        var saves = 0
        var updates = 0
        val ticks = PlaybackTicks(backgroundScope, { saves++ }, { updates++ })
        val timer = SleepTimerState(remainingMs = 60_000)
        ticks.update(false, timer)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(0, saves)
        assertEquals(0, updates)

        ticks.update(true, SleepTimerState())
        advanceTimeBy(2_500)
        ticks.update(true, SleepTimerState(episodeId = "a"))
        advanceTimeBy(2_500)
        runCurrent()
        assertEquals(1, saves)
        assertEquals(0, updates)

        ticks.update(true, timer)
        advanceTimeBy(4_999)
        ticks.update(false, timer)
        advanceTimeBy(60_000)
        assertEquals(1, saves)
        assertEquals(19, updates)
        ticks.update(true, timer)
        repeat(50) {
            advanceTimeBy(100)
            ticks.update(true, timer) // repeated playback events must not reset or duplicate jobs
        }
        runCurrent()
        assertEquals(2, saves)
        assertEquals(39, updates)
        backgroundScope.cancel()
        advanceTimeBy(60_000)
        assertEquals(2, saves)
        assertEquals(39, updates)
    }

    @Test fun turningDurationOffAndBackOnDoesNotMoveTheNextSave() = runTest {
        val saves = mutableListOf<Long>()
        val updates = mutableListOf<Long>()
        val ticks = PlaybackTicks(backgroundScope, { saves.add(currentTime) }, { updates.add(currentTime) })
        val timer = SleepTimerState(remainingMs = 30_000)
        ticks.update(true, timer)
        advanceTimeBy(300)
        ticks.update(true, SleepTimerState())
        advanceTimeBy(4_400)
        ticks.update(true, timer)
        advanceTimeBy(301)
        assertEquals(listOf(250L, 4_950L), updates)
        assertEquals(listOf(5_000L), saves)
    }

    @Test fun expiryStopsItsOwnTickAndManualResumeOnlyRestartsProgress() = runTest {
        val timer = SleepTimer()
        var updates = 0
        var saves = 0
        var playing = true
        lateinit var ticks: PlaybackTicks
        ticks = PlaybackTicks(backgroundScope, { saves++ }) {
            updates++
            if (timer.update(currentTime, playing)) playing = false
            ticks.update(playing, timer.state)
        }
        timer.set(SleepTimerState(remainingMs = 500), currentTime, playing)
        ticks.update(playing, timer.state)
        advanceTimeBy(10_000)
        assertFalse(playing)
        assertEquals(2, updates)
        assertEquals(0, saves)
        playing = true
        ticks.update(playing, timer.state)
        advanceTimeBy(5_001)
        assertEquals(2, updates)
        assertEquals(1, saves)
    }

    @Test fun repeatedPositionIsANoOpButDurationAndBackwardSeeksAreSaved() {
        val episode = Episode("a", "show", "a", "Title", "", "audio", duration = 500L, position = 100L)
        val library = Library(episodes = listOf(episode), selectedEpisode = "a")
        assertSame(library, library.withPosition("a", 100, null))
        assertSame(library, library.withPosition("a", 100, -1))
        assertSame(library, library.withPosition("missing", 200, 500))
        val corrected = library.withPosition("a", 100, 550)
        assertEquals(550L, corrected.episode("a")?.duration)
        val sought = corrected.withPosition("a", -10, null)
        assertEquals(episode.copy(position = 0, duration = 550), sought.episode("a"))
        assertSame(sought, sought.withPosition("a", 0, 550))
        assertEquals(corrected, sought.withPosition("a", 100, null))
    }

    @Test fun notificationsIgnoreBytesButKeepCountLanguageAndRestarts() = runTest {
        val previous = AppLanguage.swedish
        try {
            AppLanguage.restore("en")
            val texts = flow {
                repeat(100) { emit(mapOf("a" to DownloadProgress(it.toLong()))) }
                emit(mapOf("a" to DownloadProgress(), "b" to DownloadProgress()))
                AppLanguage.restore("sv")
                emit(mapOf("a" to DownloadProgress(1), "b" to DownloadProgress()))
                emit(mapOf("b" to DownloadProgress()))
                emit(emptyMap())
                emit(mapOf("c" to DownloadProgress()))
            }.downloadNotifications().toList()
            assertEquals(listOf("Downloading episode", "Downloading 2 episodes", "Hämtar 2 avsnitt",
                "Hämtar avsnitt", "Hämtar avsnitt"), texts)
        } finally {
            AppLanguage.restore(if (previous) "sv" else "en")
        }
    }
}
