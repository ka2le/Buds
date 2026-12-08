package dev.kalle.podcasts

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Test

class FeedNetworkTest {
    private fun server(test: (MockWebServer, String) -> Unit) {
        val server = MockWebServer()
        server.start()
        try { test(server, server.url("/").toString().removeSuffix("/")) }
        finally { server.shutdown() }
    }

    @Test fun followsPodcastTrackingChainAndRelativeDestinations() = server { server, base ->
        val statuses = listOf(301, 302, 303, 307, 308, 302, 302, 302)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val step = request.path!!.removePrefix("/").toInt()
                return if (step < statuses.size) MockResponse().setResponseCode(statuses[step]).addHeader("Location", "${step + 1}")
                else MockResponse().setResponseCode(200).setBody("audio")
            }
        }
        val connection = FeedNetwork.connection("$base/0")
        try {
            assertEquals(200, connection.responseCode)
            assertEquals("audio", connection.inputStream.bufferedReader().use { it.readText() })
            repeat(statuses.size + 1) { assertEquals("Buds/1.0.0 (Android RSS reader)", server.takeRequest().getHeader("User-Agent")) }
        } finally { connection.disconnect() }
    }

    @Test fun stopsAnActualRedirectLoop() = server { server, base ->
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(302)
                .addHeader("Location", if (request.path == "/a") "/b" else "/a")
        }
        val error = assertThrows(IllegalArgumentException::class.java) { FeedNetwork.connection("$base/a") }
        assertTrue(error.message.orEmpty().contains("loop"))
        assertEquals(2, server.requestCount)
    }

    @Test fun boundsRedirectsEvenWhenEveryDestinationIsDifferent() = server { server, base ->
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val step = request.path!!.removePrefix("/").toInt()
                return MockResponse().setResponseCode(302).addHeader("Location", "/${step + 1}")
            }
        }
        val error = assertThrows(IllegalArgumentException::class.java) { FeedNetwork.connection("$base/0") }
        assertTrue(error.message.orEmpty().contains("Too many redirects"))
        assertEquals(FeedNetwork.MAX_REDIRECTS + 1, server.requestCount)
    }

    @Test fun distinguishesMissingDestinationAndPreservesHttpErrors() = server { server, base ->
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(if (request.path == "/missing") 302 else 429)
        }
        val error = assertThrows(IllegalArgumentException::class.java) { FeedNetwork.connection("$base/missing") }
        assertTrue(error.message.orEmpty().contains("without a destination"))
        val connection = FeedNetwork.connection("$base/blocked")
        try { assertEquals(429, connection.responseCode) }
        finally { connection.disconnect() }
    }

    @Test fun acceptsLargePublisherCoverAndStillBoundsUnknownLengthImages() {
        // The live Land of the Giants PNG is 12,002,494 bytes, above the old 5 MB cap.
        val cover = ByteArray(12_002_494) { (it % 251).toByte() }
        assertArrayEquals(cover, ArtworkSource.read(cover.inputStream()))
        val oversized = object : java.io.InputStream() {
            override fun read(): Int = 0
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = length
        }
        assertThrows(IllegalArgumentException::class.java) { ArtworkSource.read(oversized) }
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            ArtworkSource.read(cover.inputStream()) { throw java.util.concurrent.CancellationException() }
        }
    }

    @Test fun failedAndSuccessfulFeedsBothWaitThirtyMinutesBeforeAutomaticRetry() {
        val now = 100_000_000L
        val show = Podcast("id", "https://example.com/feed", "Show", refreshedAt = now - 60 * 60 * 1000)
        assertTrue(show.isRefreshDue(now))
        val failed = show.copy(refreshAttemptedAt = now, error = "Offline")
        assertFalse(failed.isRefreshDue(now + 5 * 60 * 1000))
        assertFalse(failed.isRefreshDue(now + 30 * 60 * 1000 - 1))
        assertTrue(failed.isRefreshDue(now + 30 * 60 * 1000))
        assertFalse(show.copy(refreshedAt = now).isRefreshDue(now + 5 * 60 * 1000))
    }
}
