package dev.kalle.podcasts

import androidx.media3.common.Player
import org.junit.Assert.*
import org.junit.Test

class PlaybackOutputLockTest {
    private val speaker = 10
    private val car = 11

    @Test fun captureOnlyAnActualSingleOutput() {
        assertEquals(RouteAction.RETRY, routeAction(null, emptyList(), false))
        assertEquals(RouteAction.CAPTURE, routeAction(null, listOf(speaker), false))
        assertEquals(RouteAction.PAUSE, routeAction(null, emptyList(), true))
    }

    @Test fun retryDoesNotAdoptTheCarAndCanRecover() {
        assertEquals(RouteAction.KEEP, routeAction(speaker, listOf(speaker), false))
        assertEquals(RouteAction.RETRY, routeAction(speaker, listOf(car), false))
        assertEquals(RouteAction.KEEP, routeAction(speaker, listOf(speaker), true))
    }

    @Test fun pauseOnLostSwitchedOrDuplicatedOutput() {
        for (devices in listOf(emptyList(), listOf(car), listOf(speaker, car))) {
            assertEquals(RouteAction.PAUSE, routeAction(speaker, devices, true))
        }
    }

    @Test fun keepAcrossBufferingButReleaseOnPauseStopOrEnd() {
        assertTrue(shouldLockOutput(true, true, Player.STATE_READY, "episode"))
        assertTrue(shouldLockOutput(true, true, Player.STATE_BUFFERING, "episode"))
        assertFalse(shouldLockOutput(true, false, Player.STATE_READY, "episode"))
        assertFalse(shouldLockOutput(true, true, Player.STATE_IDLE, "episode"))
        assertFalse(shouldLockOutput(true, true, Player.STATE_ENDED, "episode"))
    }

    @Test fun optInOnlyForPodcasts() {
        assertFalse(shouldLockOutput(false, true, Player.STATE_READY, "episode"))
        for (id in listOf(null, ListeningGate.READY_ID, ListeningGate.WARNING_ID)) {
            assertFalse(shouldLockOutput(true, true, Player.STATE_READY, id))
        }
    }
}
