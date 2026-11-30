package dev.kalle.podcasts

import org.junit.Assert.*
import org.junit.Test

class PodcastContractsTest {
    private val podcast = Podcast("show", "https://example.com/rss", "Show")
    private fun raw(identity: String = "one", published: Long = 100) = ParsedEpisode(identity, "Episode", "Description", "https://example.com/$identity.mp3", null, published, 60000)
    @Test fun rssNamespacesRelativeUrlsAndHtml() {
        val rss = """<rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"><channel><title>Field &amp; Notes</title><description>Words</description><itunes:image href="../art.png"/><item><guid>stable</guid><title>One</title><description><![CDATA[<p>Hello &amp; world</p><br>Next]]></description><pubDate>Mon, 30 Nov 2026 12:00:00 +0000</pubDate><itunes:duration>1:02:03</itunes:duration><enclosure type="audio/mpeg" url="../audio.mp3"/><itunes:image href="/episode.png"/></item></channel></rss>"""
        val parsed = FeedParser.parse(rss.toByteArray(), "https://example.com/feeds/rss.xml")
        assertEquals("Field & Notes", parsed.title)
        assertEquals("https://example.com/art.png", parsed.artwork)
        val episode = parsed.episodes.single()
        assertEquals("https://example.com/audio.mp3", episode.audio)
        assertEquals("https://example.com/episode.png", episode.artwork)
        assertEquals(3723000L, episode.duration)
        assertEquals("Hello & world\n\nNext", episode.description)
        assertTrue(episode.published > 0)
    }
    @Test fun atomDefaultNamespaceAndId() {
        val atom = """<feed xmlns="http://www.w3.org/2005/Atom"><title>Atom</title><logo>/cover.png</logo><entry><id>tag:one</id><title>Hello</title><summary>Audio</summary><published>2026-11-29T10:00:00Z</published><link rel="alternate" href="/page"/><link rel="enclosure" type="audio/ogg" href="audio.ogg"/></entry></feed>"""
        val feed = FeedParser.parse(atom.toByteArray(), "https://example.com/feed.xml")
        assertEquals("tag:one", feed.episodes.single().identity)
        assertEquals("https://example.com/audio.ogg", feed.episodes.single().audio)
        assertNull(feed.episodes.single().duration)
        assertEquals("https://example.com/cover.png", feed.artwork)
    }
    @Test fun stableAudioFallbackAndSkipNonAudio() {
        val rss = """<rss><channel><title>T</title><item><title>No id</title><enclosure url="/a.mp3" type="audio/mpeg"/></item><item><title>Video</title><enclosure url="/v.mp4" type="video/mp4"/></item></channel></rss>"""
        assertEquals("https://example.com/a.mp3", FeedParser.parse(rss.toByteArray(), "https://example.com/rss").episodes.single().identity)
    }
    @Test fun rejectsHtmlAndExternalEntities() {
        for (xml in listOf("<html><head/><body>Not a feed</body></html>", "<!DOCTYPE rss [<!ENTITY x SYSTEM 'file:///secret'>]><rss><channel><title>&x;</title></channel></rss>")) {
            assertTrue(runCatching { FeedParser.parse(xml.toByteArray(), "https://example.com/") }.isFailure)
        }
    }
    @Test fun durationAndDateAreNotInvented() {
        assertNull(FeedParser.parseDuration("")); assertNull(FeedParser.parseDuration("unknown")); assertNull(FeedParser.parseDuration("0"))
        assertEquals(90500L, FeedParser.parseDuration("90.5")); assertEquals(0L, FeedParser.parseDate("nonsense"))
    }
    @Test fun mergePreservesListeningAndOfflineStateAcrossRollingFeed() {
        val initial = mergeFeed(Library(podcasts = listOf(podcast)), podcast, ParsedFeed("Show", "", null, listOf(raw(), raw("gone"))), 1).library
        val old = initial.episodes.first().copy(position = 24000, played = true, localFile = "download.audio")
        val state = initial.copy(episodes = listOf(old, initial.episodes.last()))
        val refreshed = mergeFeed(state, podcast, ParsedFeed("Updated", "New description", null, listOf(raw().copy(audio = "https://example.com/moved.mp3"), raw("new"))), 2)
        assertEquals(3, refreshed.library.episodes.size)
        val kept = refreshed.library.episode(old.id)!!
        assertEquals(24000L, kept.position); assertTrue(kept.played); assertEquals("download.audio", kept.localFile)
        assertEquals("https://example.com/moved.mp3", kept.audio)
        assertEquals(1, refreshed.newEpisodeIds.size)
        assertNotNull(refreshed.library.episodes.find { it.identity == "gone" })
    }
    @Test fun independentOverridesContinueToInherit() {
        val custom = Overrides(speed = 1.5f)
        val global = Preferences(speed = 2f, autoDownload = true, deleteFinished = false, order = EpisodeOrder.NEWEST)
        assertEquals(Preferences(1.5f, true, false, EpisodeOrder.NEWEST), custom.effective(global))
        assertEquals(2f, custom.copy(speed = null).effective(global).speed)
    }
    @Test fun sortUpdateOnlyClearsSortOverride() {
        val p = podcast.copy(overrides = Overrides(speed = 1.75f, autoDownload = true, order = EpisodeOrder.OLDEST))
        val library = Library(podcasts = listOf(p))
        assertEquals(EpisodeOrder.OLDEST, library.globalOrder(EpisodeOrder.NEWEST, false).podcasts.single().overrides.order)
        val all = library.globalOrder(EpisodeOrder.NEWEST, true)
        assertNull(all.podcasts.single().overrides.order)
        assertEquals(1.75f, all.effective(p.id).speed); assertTrue(all.effective(p.id).autoDownload)
        assertEquals(EpisodeOrder.NEWEST, all.effective(p.id).order)
    }
    @Test fun playedFilterKeepsDownloadedAndSortsUsingEffectiveOrder() {
        val p = podcast.copy(hidePlayed = true)
        val episodes = mergeFeed(Library(podcasts = listOf(p)), p, ParsedFeed("Show", "", null, listOf(raw("old", 1), raw("middle", 2), raw("new", 3))), 1).library.episodes.map { e -> if (e.identity == "old") e.copy(played = true) else if (e.identity == "middle") e.copy(played = true, localFile = "a.audio") else e }
        val library = Library(podcasts = listOf(p), episodes = episodes)
        assertEquals(listOf("middle", "new"), library.visibleEpisodes(p).map { it.identity })
        assertEquals(listOf("new", "middle"), library.copy(preferences = Preferences(order = EpisodeOrder.NEWEST)).visibleEpisodes(p).map { it.identity })
    }
    @Test fun finishedDeletionPolicyRequiresPlayedDownloadedAndEnabled() {
        val e = mergeFeed(Library(podcasts = listOf(podcast)), podcast, ParsedFeed("Show", "", null, listOf(raw())), 1).library.episodes.single()
        assertFalse(shouldDeleteFinished(e.copy(localFile = "file"), Preferences()))
        assertFalse(shouldDeleteFinished(e.copy(played = true), Preferences()))
        assertTrue(shouldDeleteFinished(e.copy(played = true, localFile = "file"), Preferences()))
        assertFalse(shouldDeleteFinished(e.copy(played = true, localFile = "file"), Preferences(deleteFinished = false)))
    }
}
