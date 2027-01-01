package dev.kalle.podcasts

import org.junit.Assert.*
import org.junit.Test

class EpisodeTitlePreviewTest {
    private val stem = "The listening station at the edge of the abandoned lighthouse — "
    private val arrivals = stem + "Part 1, arrivals"
    private val departures = stem + "Part 2, departures"

    private fun rows(vararg titles: String) = titles.mapIndexed { i, title ->
        Episode("$i", "signals", "$i", title, "", "")
    }

    // Supply measured cutoffs and fit decisions without pretending the JVM renders Android text.
    private fun List<Episode>.preview(index: Int, line: Int, end: Int = 33): String {
        val title = this[index].title
        val cutoff = TitleCutoff(line, end)
        return neighboringPart(index)?.preview(title, cutoff, cutoff) { it.length <= line } ?: title
    }

    @Test fun matchingPreviewsKeepTheVerbatimPartAndSubtitleInEitherOrder() {
        for (pair in listOf(rows(arrivals, departures), rows(departures, arrivals))) {
            for (i in pair.indices) {
                val preview = pair.preview(i, line = 23)
                assertEquals("The listening station…\n" + pair[i].title.removePrefix(stem), preview)
                assertEquals(2, preview.lines().size)
            }
        }
    }

    @Test fun crampedPreviewKeepsWholePartLabelsOrFallsBackToTheOriginalTitle() {
        val pair = rows(arrivals, departures)
        assertEquals("The…\nPart 1", pair.preview(0, line = 8, end = 14))
        assertEquals("The…\nPart 2", pair.preview(1, line = 8, end = 14))
        assertEquals(departures, pair.preview(1, line = 5, end = 10))
        assertEquals("The…\nDel 2", rows(stem + "Del 1", stem + "Del 2").preview(1, 8))
        assertEquals("The…\nPt. 12", rows(stem + "Pt. 11", stem + "Pt. 12").preview(1, 8))
    }

    @Test fun bothPreviewsMustActuallyTruncateAtTheSameVisiblePrefix() {
        val part = rows(arrivals, departures).neighboringPart(0)!!
        fun check(cutoff: TitleCutoff?, other: TitleCutoff?) {
            assertEquals(arrivals, part.preview(arrivals, cutoff, other) { error("No replacement should be measured") })
        }
        check(null, null)
        check(TitleCutoff(10, 20), null)
        check(TitleCutoff(10, 20), TitleCutoff(10, 22))
        val distinct = TitleCutoff(40, stem.length + "Part 1".length)
        check(distinct, distinct)
    }

    @Test fun differentFirstLineBreaksKeepTheOriginalEvenWhenTheSecondLineEndsMatch() {
        val pair = rows(arrivals, departures)
        val part = pair.neighboringPart(0)!!
        assertEquals(pair[1].id, part.neighborId)
        assertEquals(arrivals, part.preview(arrivals, TitleCutoff(19, 40), TitleCutoff(22, 40)) { true })
    }

    @Test fun plainEndingsNeedDistinctWordsAndAWholeOpening() {
        val pair = rows(stem + "Morning arrivals", stem + "Evening departures")
        assertEquals("The listening station…\nMorning arrivals", pair.preview(0, 23))
        assertEquals("The…\ndepartures", pair.preview(1, 11))
        assertEquals(pair[1].title, pair.preview(1, 9))
        assertEquals(pair[0].title, pair.preview(0, 22, end = 2))
        assertNull(rows(stem + "Morning light", stem + "Evening light").neighboringPart(0))
        assertNull(rows(stem + "Arrival", stem + "Arrival!").neighboringPart(0))
        assertNull(rows(stem + "1", stem + "2").neighboringPart(0))
    }

    @Test fun unrelatedRowsAndShowsCannotSupplyAnEnding() {
        assertNull(rows("WWII", arrivals, "North", departures).neighboringPart(1))
        assertNull(rows(arrivals, arrivals).neighboringPart(0))
        val pair = rows(arrivals, departures)
        assertNull(listOf(pair[0], pair[1].copy(podcastId = "other")).neighboringPart(0))
        assertEquals(departures, rows("The harbor", arrivals, departures).neighboringPart(1)?.neighbor)
    }
}
