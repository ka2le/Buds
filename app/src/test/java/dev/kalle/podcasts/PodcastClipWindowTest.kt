package dev.kalle.podcasts

import org.junit.Assert.*
import org.junit.Test

class PodcastClipWindowTest {
    @Test fun queuedAudioIsNotAnActiveExportAndTimestampOnlyHasNoAudioStatus() {
        assertEquals("Waiting for Sir Knote", clipStatus("queued", true))
        assertEquals("Audio clip queued", clipStatus("queued", false))
        assertEquals("Creating audio clip…", clipStatus("exporting", false))
        assertEquals("Sending audio clip…", clipStatus("uploading", false))
        assertEquals("", clipStatus("none", true))
        assertEquals("", clipStatus("editing", false))
        assertTrue(clipStatus("error", false).isClipFailure())
    }

    @Test fun noteWindowCapturesTenSecondsBeforeAndSixtyAfter() {
        assertEquals(ClipWindow(82_345,152_345),podcastClipWindow(92_345,180_000))
    }
    @Test fun beginningAndEndClampToTheRealEpisode() {
        assertEquals(ClipWindow(0,63_000),podcastClipWindow(3_000,180_000))
        assertEquals(ClipWindow(160_000,180_000),podcastClipWindow(170_000,180_000))
    }
    @Test fun selectedRangeClampsAndCanCollapseAnywhere() {
        assertEquals(ClipWindow(0, 180_000), selectedPodcastClipWindow(-400, 200_000, 180_000))
        assertEquals(ClipWindow(50_000, 50_000), selectedPodcastClipWindow(50_000, 20_000, 180_000))
        assertEquals(ClipWindow(180_000, 180_000), selectedPodcastClipWindow(200_000, 200_000, 180_000))
    }
    @Test fun rangeHeaderLeavesTheCommentEditableAndShowsBothEndpoints() {
        val range = ClipWindow(82_000, 152_000)
        val body = "A thought\nwith another line"
        assertEquals("1:22 – 2:32\n" + body, clipNoteText(body, range))
        assertEquals(body, clipNoteBody(clipNoteText(body, range), range))
        assertEquals(body, clipNoteBody(body, range))
    }
    @Test fun listeningExpandsOnlyTheBoundaryThatWasPassed() {
        val range = ClipWindow(60_000, 150_000)
        assertEquals(range, range.including(92_000, 180_000))
        assertEquals(ClipWindow(30_000, 150_000), range.including(30_000, 180_000))
        assertEquals(ClipWindow(60_000, 170_000), range.including(170_000, 180_000))
        assertEquals(ClipWindow(60_000, 180_000), range.including(200_000, 180_000))
        assertEquals(ClipWindow(75_000, 95_000), ClipWindow(75_000, 75_000).including(95_000))
    }
    @Test fun zeroDurationSendsOnlyTheCommentAndOneTimestamp() {
        val range = ClipWindow(92_345, 92_345)
        assertFalse(range.hasAudio)
        assertEquals("1:32", range.noteRange())
        assertEquals("My thought", clipNoteText("My thought", range))
        assertEquals("1:32\nMy thought", clipNoteBody("1:32\nMy thought", range))
        assertTrue(ClipWindow(92_345, 92_346).hasAudio)
    }
    @Test fun endpointInputAcceptsMinutesOrHoursAndRejectsBrokenTimes() {
        assertEquals(82_000L, parsePodcastClipTime("1:22"))
        assertEquals(4_892_000L, parsePodcastClipTime("1:21:32"))
        assertEquals(4_892_000L, parsePodcastClipTime("81:32"))
        assertNull(parsePodcastClipTime("1:62"))
        assertNull(parsePodcastClipTime("-1:00"))
        assertNull(parsePodcastClipTime("1:"))
        assertNull(parsePodcastClipTime("99999999999999999:00"))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectPositionsOutsideAvailableAudio() {
        podcastClipWindow(300_000,180_000)
    }
}
