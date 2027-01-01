package dev.kalle.podcasts

import org.junit.Assert.*
import org.junit.Test

class PodcastContractsTest {
    private val podcast = Podcast("show", "https://example.com/rss", "Show")

    @Test fun expansionOnlyRevealsMissingPixelsAndKeepsTheActionIfPossible() {
        assertEquals(0, expansionScroll(top = 120, titleInset = 0, detailBottom = 280, viewport = 800))
        assertEquals(0, expansionScroll(520, 0, 280, 800))
        assertEquals(21, expansionScroll(541, 0, 280, 800))
        assertEquals(171, expansionScroll(541, 150, 430, 800))
        assertEquals(491, expansionScroll(300, 210, 991, 800))
        assertEquals(510, expansionScroll(300, 210, 1200, 800))
        assertEquals(-16, expansionScroll(-16, 0, 280, 800))
    }

    @Test fun downloadedTitleCollisionNeedsTwoShowsAndGoesAwayWithTheSecondFile() {
        val main = Episode("a", "main", "a", "First light", "", "", localFile = "a.audio")
        val another = main.copy(id = "b", localFile = "b.audio")
        val unique = main.copy(id = "c", title = "Ferry at dawn", localFile = "c.audio")
        val extra = main.copy(id = "d", podcastId = "extra", localFile = "d.audio", played = true)
        val episodes = listOf(main, another, unique, extra)
        val library = Library(episodes = episodes)
        assertEquals(setOf("First light"), library.downloaded().titlesSharedAcrossShows())
        val removed = library.copy(episodes = episodes.dropLast(1) + extra.copy(localFile = null))
        assertTrue(removed.downloaded().titlesSharedAcrossShows().isEmpty())
    }

    @Test fun playerDeleteSelectsInPodcastOrderEvenWhenAutoplayAndCleanupAreOff() {
        val current = Episode("a", "show", "a", "A", "", "", localFile = "a.audio")
        val oldest = current.copy(id = "b", published = 1, localFile = "b.audio")
        val newest = current.copy(id = "c", published = 2, localFile = "c.audio", position = 12_000)
        val library = Library(
            preferences = Preferences(playNext = false, deleteFinished = false),
            podcasts = listOf(podcast.copy(overrides = Overrides(order = EpisodeOrder.NEWEST))),
            episodes = listOf(current, oldest, newest, current.copy(id = "d", published = 3, localFile = null),
                current.copy(id = "e", published = 4, localFile = "e.audio", played = true)),
            selectedEpisode = "a", sleepStoppedAtEnd = "a",
        )
        val changed = library.afterPlayerDelete("a")
        assertEquals("c", changed.selectedEpisode)
        assertEquals(newest, changed.episode(changed.selectedEpisode))
        assertEquals(current.copy(played = true, localFile = null), changed.episode("a"))
        assertNull(changed.sleepStoppedAtEnd)
        assertSame(changed, changed.afterPlayerDelete("a"))
        assertSame(changed, changed.afterPlayerDelete("b"))
        assertEquals("b", changed.afterPlayerDelete("c").selectedEpisode)
    }

    @Test fun deletingLastDownloadClearsThePlayerAndLeavesThePodcastEmptyEvenInAGroup() {
        val current = Episode("a", "show", "a", "A", "", "", localFile = "a.audio")
        val other = current.copy(id = "b", podcastId = "other", localFile = "b.audio")
        val library = Library(podcasts = listOf(podcast, podcast.copy(id = "other")),
            episodes = listOf(current, other), selectedEpisode = "a",
            playbackGroups = listOf(listOf("other", "show")), pendingDeletes = listOf("a"))
        assertEquals(other, library.nextDownloaded("a"))
        val changed = library.afterPlayerDelete("a")
        assertNull(changed.selectedEpisode)
        assertTrue(changed.visibleEpisodes(podcast).isEmpty())
        assertTrue(changed.pendingDeletes.isEmpty())
        assertEquals(listOf(other), changed.downloaded())
        assertEquals("a", changed.visibleEpisodes(podcast.copy(hidePlayed = false)).single().id)
    }

    @Test fun selectionKeepsJustItsOwnFilteredRowsInFeedOrderUntilDeselected() {
        val current = Episode("a", "show", "a", "A", "", "", published = 20)
        val hidden = current.copy(id = "b", played = true, published = 10)
        val saved = current.copy(id = "c", localFile = "c.audio", published = 30)
        val other = hidden.copy(id = "d", podcastId = "other")
        val library = Library(podcasts = listOf(podcast), episodes = listOf(saved, hidden, other, current))
        val selected = setOf("a", "d")
        val changed = library.markSelected(selected, true)
        assertEquals(listOf("a", "c"), changed.visibleEpisodes(podcast, selected).map { it.id })
        assertEquals(listOf("c", "a"), changed.globalOrder(EpisodeOrder.NEWEST, false).visibleEpisodes(podcast, selected).map { it.id })
        assertEquals(listOf(saved), changed.visibleEpisodes(podcast))
        assertEquals(saved, changed.nextDownloaded("a"))
        assertEquals(3, changed.visibleEpisodes(podcast.copy(hidePlayed = false), selected).size)
        assertEquals(library.visibleEpisodes(podcast), changed.markSelected(selected, false).visibleEpisodes(podcast))
        val alone = changed.copy(episodes = listOf(changed.episode("a")!!))
        assertEquals("a", alone.visibleEpisodes(podcast, selected).single().id)
        assertTrue(alone.visibleEpisodes(podcast).isEmpty())
    }

    @Test fun partLabelsRequireAdjacentSiblingsWithMatchingOpeningsAndExplicitNumbers() {
        val a = Episode("a", "show", "a", "The old market — Part 1", "", "")
        val b = a.copy(id = "b", title = "The old market — Part 2")
        for (pair in listOf(listOf(a, b), listOf(b, a), listOf(a, b).map { it.copy(title = it.title.replace("Part", "Del")) })) {
            assertEquals(pair[1].title, pair.neighboringPart(0)?.neighbor)
            assertEquals(pair[0].title, pair.neighboringPart(1)?.neighbor)
        }
        assertNull(listOf(a, a).neighboringPart(0))
        assertNull(listOf(a, b.copy(podcastId = "different")).neighboringPart(0))
        assertNull(listOf(a, b.copy(title = "2. " + b.title)).neighboringPart(0))
        assertNull(listOf(a, b.copy(title = "Rain"), b).neighboringPart(0))
        assertNull(listOf(a, b).map { it.copy(title = it.title.replace("Part ", "")) }.neighboringPart(1))
    }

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
    @Test fun refreshWithoutArtworkRetainsSavedPodcastAndEpisodeCovers() {
        val show = podcast.copy(artwork = "https://example.com/show.png")
        val initial = mergeFeed(Library(podcasts = listOf(show)), show,
            ParsedFeed("Show", "", show.artwork, listOf(raw().copy(artwork = "https://example.com/episode.png"))), 1).library
        for (missing in listOf(null, "", "  ")) {
            val refreshed = mergeFeed(initial, initial.podcasts.single(),
                ParsedFeed("Updated", "", missing, listOf(raw().copy(artwork = missing), raw("new"))), 2).library
            assertEquals(show.artwork, refreshed.podcasts.single().artwork)
            assertEquals("https://example.com/episode.png", refreshed.episodes.first { it.identity == "one" }.artwork)
            assertNull(refreshed.episodes.first { it.identity == "new" }.artwork)
        }
        val replaced = mergeFeed(initial, initial.podcasts.single(),
            ParsedFeed("Updated", "", "https://example.com/new-show.png",
                listOf(raw().copy(artwork = "https://example.com/new-episode.png"))), 3).library
        assertEquals("https://example.com/new-show.png", replaced.podcasts.single().artwork)
        assertEquals("https://example.com/new-episode.png", replaced.episodes.single().artwork)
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
    @Test fun rangeSelectionUsesVisibleOrderIncludesAnchorAndSkipsHiddenEpisodes() {
        val base = mergeFeed(Library(podcasts = listOf(podcast)), podcast, ParsedFeed("Show", "", null,
            listOf(raw("a", 1), raw("hidden", 2), raw("b", 3), raw("c", 4))), 1).library
        val library = base.copy(episodes = base.episodes.map { if (it.identity == "hidden") it.copy(played = true) else it })
        fun id(key: String) = library.episodes.first { it.identity == key }.id
        val oldest = library.visibleEpisodes(podcast)
        assertEquals(setOf(id("a"), id("b")), episodeRange(oldest, id("b"), above = true))
        assertEquals(setOf(id("b"), id("c")), episodeRange(oldest, id("b"), above = false))
        val newest = library.copy(preferences = Preferences(order = EpisodeOrder.NEWEST)).visibleEpisodes(podcast)
        assertEquals(setOf(id("c"), id("b")), episodeRange(newest, id("b"), above = true))
        assertEquals(setOf(id("b"), id("a")), episodeRange(newest, id("b"), above = false))
        assertEquals(setOf(id("a")), episodeRange(oldest, id("a"), above = true))
        assertEquals(setOf(id("c")), episodeRange(oldest, id("c"), above = false))
        val single = oldest.take(1)
        assertEquals(setOf(id("a")), episodeRange(single, id("a"), above = true))
        assertEquals(setOf(id("a")), episodeRange(single, id("a"), above = false))
        assertTrue(episodeRange(oldest, "missing", above = true).isEmpty())
        assertTrue(episodeRange(emptyList(), id("b"), above = false).isEmpty())
    }
    @Test fun bulkPlayedChangesOnlySelectedEpisodesAndSupersedesTheirPendingUndo() {
        val base = mergeFeed(Library(podcasts = listOf(podcast)), podcast, ParsedFeed("Show", "", null,
            listOf(raw("a"), raw("b"))), 1).library
        val a = base.episodes[0].copy(position = 12000, localFile = "a.audio")
        val b = base.episodes[1].copy(podcastId = "another", position = 15000, played = true)
        val library = base.copy(episodes = listOf(a, b), pendingDeletes = listOf(a.id, b.id))
        val played = library.markSelected(setOf(a.id, "missing"), true)
        assertTrue(played.episode(a.id)!!.played)
        assertEquals(12000L, played.episode(a.id)!!.position)
        assertEquals("a.audio", played.episode(a.id)!!.localFile)
        assertEquals(b, played.episode(b.id))
        assertEquals(listOf(b.id), played.pendingDeletes)
        val unplayed = played.markSelected(setOf(a.id), false)
        assertFalse(unplayed.episode(a.id)!!.played)
        assertEquals(0L, unplayed.episode(a.id)!!.position)
        assertEquals(b, unplayed.episode(b.id))
    }
    @Test fun playNextUsesPodcastOrderAndSkipsPlayedOrUndownloaded() {
        val e = mergeFeed(Library(podcasts = listOf(podcast)), podcast, ParsedFeed("Show", "", null, listOf(raw("a", 1), raw("b", 2), raw("c", 3), raw("d", 4))), 1).library.episodes
        fun id(identity: String) = e.first { it.identity == identity }.id
        val episodes = e.map { x -> when (x.identity) { "a" -> x.copy(localFile = "a"); "b" -> x.copy(localFile = "b", played = true); "c" -> x.copy(localFile = "c"); else -> x } }
        val library = Library(podcasts = listOf(podcast), episodes = episodes)
        assertEquals(listOf("a", "b", "c"), library.downloaded().map { it.identity })
        assertEquals(id("c"), library.nextDownloaded(id("a"))?.id)      // b is played, d is not downloaded
        assertEquals(id("a"), library.nextDownloaded(id("c"))?.id)      // nothing below: back to the top
        assertNull(library.copy(episodes = episodes.filter { it.identity != "a" }).nextDownloaded(id("c")))
    }
    @Test fun playbackDrainsOwnDownloadsThenUsesGroupPriorityAndEachPodcastSort() {
        fun ep(id: String, pod: String, date: Long, downloaded: Boolean = true, played: Boolean = false) =
            Episode(id, pod, id, id, "", "https://example.com/audio", published = date, localFile = if (downloaded) id else null, played = played)
        val a = podcast.copy(id = "a")
        val b = podcast.copy(id = "b", overrides = Overrides(order = EpisodeOrder.NEWEST))
        val c = podcast.copy(id = "c")
        val isolated = podcast.copy(id = "isolated")
        val episodes = listOf(ep("a1", "a", 100), ep("a2", "a", 200), ep("b1", "b", 1), ep("b2", "b", 2),
            ep("b3", "b", 3, played = true), ep("b4", "b", 4, downloaded = false), ep("c1", "c", 0), ep("i1", "isolated", 0))
        val library = Library(podcasts = listOf(a, b, c, isolated), episodes = episodes, playbackGroups = listOf(listOf("b", "c", "a")))
        assertEquals("a2", library.nextDownloaded("a1")?.id) // Own podcast wins over higher ranked shows.
        val drained = library.copy(episodes = episodes.map { if (it.id == "a1") it.copy(played = true) else it })
        assertEquals("b2", drained.nextDownloaded("a2")?.id) // Highest ranked podcast, newest unplayed download.
        val bDrained = drained.copy(episodes = drained.episodes.map { if (it.podcastId == "b") it.copy(played = true) else it })
        assertEquals("c1", bDrained.nextDownloaded("a2")?.id)
        assertNull(library.nextDownloaded("i1"))
        assertNull(library.copy(playbackGroups = emptyList(), episodes = listOf(episodes.first(), episodes.last())).nextDownloaded("a1"))
        assertNull(library.nextDownloaded("missing"))
    }
    @Test fun playbackGroupingMovesSplitsNormalizesAndKeepsHomeOrderIndependent() {
        val pods = listOf("a", "b", "c", "d").map { podcast.copy(id = it) }
        val initial = Library(podcasts = pods)
        assertEquals(listOf(listOf("a"), listOf("b"), listOf("c"), listOf("d")), initial.playbackLayout())
        val grouped = initial.movePlayback("b", "a", PlaybackPlacement.JOIN).movePlayback("c", "a", PlaybackPlacement.BEFORE)
        assertEquals(listOf(listOf("c", "a", "b"), listOf("d")), grouped.playbackLayout())
        val ranked = grouped.movePlayback("b", "c", PlaybackPlacement.BEFORE)
        assertEquals(listOf("b", "c", "a"), ranked.playbackLayout().first())
        val split = ranked.movePlayback("c", "d", PlaybackPlacement.OUTSIDE)
        assertEquals(listOf(listOf("b", "a"), listOf("c"), listOf("d")), split.playbackLayout())
        assertEquals(pods, split.podcasts)
        assertEquals(split, split.movePlayback("a", "a", PlaybackPlacement.JOIN))
        assertEquals(split, split.movePlayback("missing", "a", PlaybackPlacement.JOIN))
        val normalized = initial.copy(playbackGroups = listOf(listOf("gone", "b", "b"), listOf("b", "a")))
        assertEquals(listOf(listOf("b"), listOf("a"), listOf("c"), listOf("d")), normalized.playbackLayout())
        assertEquals(listOf(listOf("a"), listOf("b"), listOf("d"), listOf("c")), initial.movePlayback("c", null, PlaybackPlacement.OUTSIDE).playbackLayout())
        assertEquals(listOf(listOf("b"), listOf("a"), listOf("c"), listOf("d")), initial.movePlayback("a", "b", PlaybackPlacement.OUTSIDE_AFTER).playbackLayout())
        assertEquals(listOf(listOf("b"), listOf("c", "a"), listOf("d")), ranked.movePlayback("b", "c", PlaybackPlacement.OUTSIDE).playbackLayout())
    }
    @Test fun podcastOverridesKeepGlobalPlayNext() {
        assertFalse(Overrides(speed = 2f).effective(Preferences(playNext = false)).playNext)
    }
    @Test fun compactFormats() {
        val day = 86400000L
        assertEquals("Today", shortAge(1000, 2000)); assertEquals("3d", shortAge(0, 3 * day)); assertEquals("2w", shortAge(0, 15 * day)); assertEquals("5mo", shortAge(0, 150 * day)); assertEquals("2y", shortAge(0, 800 * day))
        assertEquals("0 s", length(0)); assertEquals("<1 s", length(1)); assertEquals("17 s", length(17_000))
        assertEquals("59 s", length(59_999)); assertEquals("1 min", length(60_000))
        assertEquals("42 min", length(42 * 60_000)); assertEquals("1 h 05", length(65 * 60_000))
        assertEquals("1:02:03", clock(3_723_000)); assertEquals("0:09", clock(9_400))
        assertEquals("1×", speedLabel(1f)); assertEquals("1.25×", speedLabel(1.25f)); assertEquals("1.3×", speedLabel(1.3000001f))
    }
}
