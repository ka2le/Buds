package dev.kalle.podcasts

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp

private val partLabel = Regex("""\b(?:part|pt\.?|del)\s+(\d+)\b""", RegexOption.IGNORE_CASE)

/** For an unnumbered ending both offsets point at the first differing word. */
internal data class EpisodePart(val neighbor: String, val neighborId: String, val labelStart: Int, val numberStart: Int)
internal data class TitleCutoff(val firstLineEnd: Int, val visibleEnd: Int)

/** Match titles across the whole mixed list, even when the two rows are far apart. */
internal fun List<Episode>.titlesSharedAcrossShows(): Set<String> = buildSet {
    val firstShow = mutableMapOf<String, String>()
    for (episode in this@titlesSharedAcrossShows) {
        val first = firstShow.getOrPut(episode.title) { episode.podcastId }
        if (first != episode.podcastId) add(episode.title)
    }
}

/** Find a same-show sibling. The actual collision depends on the measured row width. */
internal fun List<Episode>.neighboringPart(index: Int): EpisodePart? {
    val episode = this[index]
    val title = episode.title
    var closest: EpisodePart? = null
    for (i in intArrayOf(index - 1, index + 1)) {
        val other = getOrNull(i) ?: continue
        if (other.podcastId != episode.podcastId || other.title == title) continue
        val start = title.commonPrefixWith(other.title).lastIndexOf(' ') + 1
        if (start <= (closest?.numberStart ?: 0)) continue
        val label = partLabel.findAll(title).firstOrNull { it.groups[1]?.range?.first == start }
        val number = other.title.drop(start).takeWhile { it.isDigit() }
        if (label != null && number.isNotEmpty() && number != label.groupValues[1]) {
            closest = EpisodePart(other.title, other.id, label.range.first, start)
        } else {
            // A bare number or a change in punctuation alone isn't a useful ending.
            fun lastWord(text: String) = text.substringAfterLast(' ').trim { !it.isLetterOrDigit() }
            val a = lastWord(title)
            val b = lastWord(other.title)
            if (a.any { it.isLetter() } && b.any { it.isLetter() } && !a.equals(b, ignoreCase = true))
                closest = EpisodePart(other.title, other.id, start, start)
        }
    }
    return closest
}

/** Both ordinary previews must hide the distinction. Keep complete words on each line. */
internal fun EpisodePart.preview(title: String, cutoff: TitleCutoff?, other: TitleCutoff?, fitsLine: (String) -> Boolean): String {
    if (cutoff == null || cutoff != other) return title
    val end = cutoff.visibleEnd
    if (!title.regionMatches(0, neighbor, 0, end)) return title
    val ending = title.substring(labelStart)
    val suffix = if (fitsLine(ending)) ending else {
        val short = if (numberStart > labelStart) partLabel.matchAt(ending, 0)?.value else ending.substringAfterLast(' ')
        short?.takeIf(fitsLine) ?: return title
    }

    // Drop a partially visible word before trying successively shorter openings.
    val boundary = title.lastIndexOf(' ', minOf(end, labelStart))
    var opening = title.take(boundary.coerceAtLeast(0)).trimEnd()
    while (opening.isNotEmpty()) {
        if (fitsLine("$opening…")) return "$opening…\n$suffix"
        opening = opening.substringBeforeLast(' ', "").trimEnd()
    }
    return title
}

@Composable internal fun EpisodeTitle(
    episode: Episode, color: Color, expanded: Boolean, part: EpisodePart?, cutoffs: MutableMap<String, TitleCutoff>,
) {
    val title = episode.title
    val style = LocalTextStyle.current.copy(fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 21.sp)
    if (expanded || part == null) {
        Text(title, color = color, style = style, maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
        return
    }
    BoxWithConstraints {
        val measurer = rememberTextMeasurer()
        val width = constraints.maxWidth
        fun measure(text: String) = measurer.measure(text, style, maxLines = 2,
            overflow = TextOverflow.Ellipsis, constraints = Constraints(maxWidth = width))
        // A played check, elapsed time or different cover changes just one row's
        // available width. Compare the original breaks measured by each row.
        val cutoff = remember(title, width, style, measurer) {
            val layout = measure(title)
            if (layout.lineCount == 2 && layout.isLineEllipsized(1))
                TitleCutoff(layout.getLineEnd(0, visibleEnd = true), layout.getLineEnd(1, visibleEnd = true))
            else null
        }
        SideEffect {
            if (cutoff == null) cutoffs.remove(episode.id) else cutoffs[episode.id] = cutoff
        }
        val other = cutoffs[part.neighborId]
        val display = remember(title, part, width, style, measurer, cutoff, other) {
            part.preview(title, cutoff, other) { text ->
                val layout = measure(text)
                layout.lineCount == 1 && !layout.hasVisualOverflow
            }
        }
        val semantics = if (display == title) Modifier else Modifier.clearAndSetSemantics { contentDescription = title }
        Text(display, semantics, color = color, style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
