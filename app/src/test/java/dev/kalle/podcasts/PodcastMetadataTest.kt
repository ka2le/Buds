package dev.kalle.podcasts

import org.junit.Assert.*
import org.junit.Test

class PodcastMetadataTest {
    @Test fun itunesNumberAndSeasonAreParsedAndSurviveRollingFeeds() {
        val xml = """<rss xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"><channel><title>Show</title>
            <item><guid>ep</guid><title>Episode</title><itunes:episode>12</itunes:episode><itunes:season>2</itunes:season>
            <enclosure url="https://example.invalid/audio.mp3" type="audio/mpeg"/></item></channel></rss>"""
        val parsed = FeedParser.parse(xml.toByteArray(), "https://example.invalid/feed")
        val podcast = Podcast("show", "https://example.invalid/feed", "Show")
        val initial = mergeFeed(Library(podcasts = listOf(podcast)), podcast, parsed, 1).library
        val episode = initial.episodes.single()
        assertEquals(12, episode.episodeNumber)
        assertEquals(2, episode.seasonNumber)
        val missingMetadata = parsed.copy(episodes = parsed.episodes.map { it.copy(episodeNumber = null, seasonNumber = null) })
        val updated = mergeFeed(initial, podcast, missingMetadata, 2).library
        assertEquals(12, updated.episodes.single().episodeNumber)
        assertEquals(2, updated.episodes.single().seasonNumber)
        assertEquals(episode.id, updated.episodes.single().id)
        assertEquals(episode, mergeFeed(initial, podcast, parsed.copy(episodes = emptyList()), 3).library.episodes.single())
    }
    @Test fun feedsWithoutEpisodeNumbersDoNotInventThem() {
        val xml = """<rss><channel><title>Show</title><item><title>A title with 42 in it</title><enclosure url="https://example.invalid/audio.mp3"/></item></channel></rss>"""
        assertNull(FeedParser.parse(xml.toByteArray(), "https://example.invalid/feed").episodes.single().episodeNumber)
    }
}
