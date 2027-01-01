package dev.kalle.podcasts

import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class FeedNetworkTest {
    private data class Reply(val status: Int = 200, val location: String? = null, val body: String = "")
    private fun server(reply: (String, Map<String, String>) -> Reply, test: (String) -> Unit) {
        val server = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        val failure = AtomicReference<Throwable>()
        val worker = thread(isDaemon = true) {
            try {
                while (!server.isClosed) server.accept().use { socket ->
                    socket.soTimeout = 5000
                    val reader = socket.getInputStream().bufferedReader()
                    val path = reader.readLine().split(' ')[1]
                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        headers[line.substringBefore(':').lowercase()] = line.substringAfter(':').trim()
                    }
                    val response = reply(path, headers)
                    val body = response.body.toByteArray()
                    val head = "HTTP/1.1 ${response.status} Test\r\nConnection: close\r\nContent-Length: ${body.size}\r\n" +
                        (response.location?.let { "Location: $it\r\n" } ?: "") + "\r\n"
                    socket.getOutputStream().apply { write(head.toByteArray()); write(body); flush() }
                }
            } catch (e: Exception) { if (!server.isClosed) failure.set(e) }
        }
        try { test("http://127.0.0.1:${server.localPort}") }
        finally { server.close(); worker.join(2000) }
        failure.get()?.let { throw AssertionError("Fixture server failed", it) }
    }

    @Test fun followsPodcastTrackingChainAndRelativeDestinations() {
        val statuses = listOf(301, 302, 303, 307, 308, 302, 302, 302)
        val agent = AtomicReference<String>()
        server({ path, headers ->
            agent.set(headers["user-agent"])
            val step = path.removePrefix("/").toInt()
            if (step < statuses.size) {
                Reply(statuses[step], "${step + 1}")
            } else Reply(body = "audio")
        }) { base ->
            val connection = FeedNetwork.connection("$base/0")
            try {
                assertEquals(200, connection.responseCode)
                assertEquals("audio", connection.inputStream.bufferedReader().use { it.readText() })
                assertEquals("Buds/1.0.0 (Android RSS reader)", agent.get())
            } finally { connection.disconnect() }
        }
    }

    @Test fun onlyWebpagesGetThePasteFeedLinkHint() {
        server({ path, _ -> Reply(body = when (path) {
            "/page" -> " \n<!DOCTYPE html><html><body>Unclosed"
            "/plain" -> "<HTML lang='sv'><body/></HTML>"
            "/other" -> "<unrelated/>"
            "/doctype" -> "<!DOCTYPE rss><rss/>"
            else -> "<rss><channel><title>Real feed</title><description><![CDATA[<html>Notes</html>]]></description></channel></rss>"
        }) }) { base ->
            fun failure(path: String) = assertThrows(IllegalArgumentException::class.java) { FeedNetwork.fetch(base + path) }.message!!
            assertEquals(WEBPAGE_EN, failure("/page"))
            assertEquals(WEBPAGE_EN, failure("/plain"))
            assertTrue(failure("/other").contains("not an RSS or Atom feed"))
            assertTrue(failure("/doctype").contains("document type"))
            assertEquals("Real feed", FeedNetwork.fetch("$base/feed").title)
        }
    }

    @Test fun stopsAnActualRedirectLoop() {
        val requests = AtomicInteger()
        server({ path, _ ->
            requests.incrementAndGet()
            Reply(302, if (path == "/a") "/b" else "/a")
        }) { base ->
            val error = assertThrows(IllegalArgumentException::class.java) { FeedNetwork.connection("$base/a") }
            assertTrue(error.message.orEmpty().contains("loop"))
            assertEquals(2, requests.get())
        }
    }

    @Test fun boundsRedirectsEvenWhenEveryDestinationIsDifferent() {
        val requests = AtomicInteger()
        server({ path, _ ->
            requests.incrementAndGet()
            Reply(302, "/${path.removePrefix("/").toInt() + 1}")
        }) { base ->
            val error = assertThrows(IllegalArgumentException::class.java) { FeedNetwork.connection("$base/0") }
            assertTrue(error.message.orEmpty().contains("Too many redirects"))
            assertEquals(FeedNetwork.MAX_REDIRECTS + 1, requests.get())
        }
    }

    @Test fun distinguishesMissingDestinationAndPreservesHttpErrors() {
        server({ path, _ -> Reply(if (path == "/missing") 302 else 429) }) { base ->
            val error = assertThrows(IllegalArgumentException::class.java) { FeedNetwork.connection("$base/missing") }
            assertTrue(error.message.orEmpty().contains("without a destination"))
            val connection = FeedNetwork.connection("$base/blocked")
            try { assertEquals(429, connection.responseCode) }
            finally { connection.disconnect() }
        }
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
