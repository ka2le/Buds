package dev.kalle.podcasts

enum class EpisodeOrder { OLDEST, NEWEST }
/** [playNext] enables continuation within a podcast and its optional playback group. */
data class Preferences(val speed: Float = 1f, val autoDownload: Boolean = false, val deleteFinished: Boolean = true, val order: EpisodeOrder = EpisodeOrder.OLDEST, val playNext: Boolean = true)
data class Overrides(val speed: Float? = null, val autoDownload: Boolean? = null, val deleteFinished: Boolean? = null, val order: EpisodeOrder? = null) {
    fun effective(defaults: Preferences) = defaults.copy(speed = speed ?: defaults.speed, autoDownload = autoDownload ?: defaults.autoDownload, deleteFinished = deleteFinished ?: defaults.deleteFinished, order = order ?: defaults.order)
}
data class Podcast(val id: String, val url: String, val title: String, val description: String = "", val artwork: String? = null, val overrides: Overrides = Overrides(), val hidePlayed: Boolean = true, val refreshedAt: Long = 0, val error: String? = null, val refreshAttemptedAt: Long = 0)
/** Failed requests get the same cooldown as successful ones, including after relaunch. */
fun Podcast.isRefreshDue(now: Long) = now - maxOf(refreshedAt, refreshAttemptedAt) >= 30 * 60 * 1000L
data class Episode(val id: String, val podcastId: String, val identity: String, val title: String, val description: String, val audio: String, val artwork: String? = null, val published: Long = 0, val duration: Long? = null, val position: Long = 0, val played: Boolean = false, val localFile: String? = null, val downloadError: String? = null, val episodeNumber: Int? = null, val seasonNumber: Int? = null)
/** [pendingDeletes]: marked played with an Undo still open; delete-finished applies once it closes (or on next launch). */
data class Library(
    val preferences: Preferences = Preferences(),
    val podcasts: List<Podcast> = emptyList(),
    val episodes: List<Episode> = emptyList(),
    val selectedEpisode: String? = null,
    val pendingDeletes: List<String> = emptyList(),
    val playbackGroups: List<List<String>> = emptyList(),
    val downloadsExpanded: Boolean = true,
    val sleepStoppedAtEnd: String? = null,
    // Keep only a failed listen-again visible under Hide played, until the next status edit.
    val restoredRetries: Set<String> = emptySet(),
) {
    fun podcast(id: String) = podcasts.find { it.id == id }
    fun episode(id: String?) = episodes.find { it.id == id }
    fun effective(podcastId: String) = podcast(podcastId)?.overrides?.effective(preferences) ?: preferences
    fun visibleEpisodes(podcast: Podcast, selectedIds: Set<String> = emptySet(), playbackErrorId: String? = null) = episodes.filter {
        it.podcastId == podcast.id && (!podcast.hidePlayed || !it.played || it.localFile != null || it.id in selectedIds ||
            it.id in restoredRetries && (it.downloadError != null || it.id == playbackErrorId))
    }.let { list -> if (effective(podcast.id).order == EpisodeOrder.OLDEST) list.sortedWith(compareBy<Episode> { it.published }.thenBy { it.id }) else list.sortedWith(compareByDescending<Episode> { it.published }.thenBy { it.id }) }
    /** The home Downloaded list stays chronological, independently of playback priorities. */
    fun downloaded() = episodes.filter { it.localFile != null }.sortedWith(compareBy<Episode> { it.published }.thenBy { it.id })
    /** Drain this podcast first, then choose the highest-priority available podcast in its group. */
    fun nextDownloaded(finished: String, includeGroup: Boolean = true): Episode? {
        val source = episode(finished)?.podcastId ?: return null
        val group = if (includeGroup) playbackLayout().firstOrNull { source in it }.orEmpty() else emptyList()
        return (listOf(source) + group.filterNot { it == source }).firstNotNullOfOrNull { id ->
            podcast(id)?.let { p -> visibleEpisodes(p).firstOrNull { it.localFile != null && !it.played && it.id != finished } }
        }
    }
    /** Deleting in the full player finishes the selection, staying within its podcast. */
    internal fun afterPlayerDelete(id: String): Library {
        if (selectedEpisode != id || episode(id)?.localFile == null) return this
        val next = nextDownloaded(id, includeGroup = false)
        return copy(
            selectedEpisode = next?.id,
            restoredRetries = restoredRetries - id,
            sleepStoppedAtEnd = null,
            pendingDeletes = pendingDeletes - id,
            episodes = episodes.map {
                if (it.id == id) it.copy(played = true, localFile = null, downloadError = null) else it
            },
        )
    }
    /** Singleton blocks are ungrouped. New subscriptions appear without joining another queue. */
    fun playbackLayout(): List<List<String>> {
        val remaining = podcasts.map { it.id }.toMutableSet()
        val saved = playbackGroups.map { group -> group.filter { remaining.remove(it) } }.filter { it.isNotEmpty() }
        return saved + podcasts.filter { it.id in remaining }.map { listOf(it.id) }
    }
    fun movePlayback(id: String, target: String?, placement: PlaybackPlacement): Library {
        if (podcast(id) == null || id == target || (target != null && podcast(target) == null)) return this
        val blocks = playbackLayout().map { it.filterNot { member -> member == id }.toMutableList() }.filter { it.isNotEmpty() }.toMutableList()
        val blockIndex = blocks.indexOfFirst { target in it }
        if (blockIndex < 0) blocks.add(mutableListOf(id))
        else if (placement == PlaybackPlacement.OUTSIDE || placement == PlaybackPlacement.OUTSIDE_AFTER) blocks.add(blockIndex + if (placement == PlaybackPlacement.OUTSIDE_AFTER) 1 else 0, mutableListOf(id))
        else {
            val block = blocks[blockIndex]
            val index = block.indexOf(target)
            block.add(if (placement == PlaybackPlacement.BEFORE) index else index + 1, id)
        }
        return copy(playbackGroups = blocks)
    }
    fun globalOrder(order: EpisodeOrder, clearCustom: Boolean) = copy(preferences = preferences.copy(order = order), podcasts = if (clearCustom) podcasts.map { it.copy(overrides = it.overrides.copy(order = null)) } else podcasts)
    fun markSelected(ids: Set<String>, played: Boolean) = copy(
        restoredRetries = restoredRetries - ids,
        episodes = episodes.map { if (it.id in ids) it.copy(played = played, position = if (played) it.position else 0) else it },
        pendingDeletes = pendingDeletes.filterNot { it in ids },
        sleepStoppedAtEnd = sleepStoppedAtEnd?.takeUnless { it in ids },
    )
}

enum class PlaybackPlacement { JOIN, BEFORE, AFTER, OUTSIDE, OUTSIDE_AFTER }

/** Range selection follows the rendered order, includes the anchor and never adds filtered episodes. */
fun episodeRange(episodes: List<Episode>, anchor: String, above: Boolean): Set<String> {
    val index = episodes.indexOfFirst { it.id == anchor }
    if (index < 0) return emptySet()
    return (if (above) episodes.take(index + 1) else episodes.drop(index)).map { it.id }.toSet()
}

fun shouldDeleteFinished(episode: Episode, effective: Preferences) = episode.played && episode.localFile != null && effective.deleteFinished

/** "Today", "3 days", "2 weeks", "5 months", "2 years". */
fun age(published: Long, now: Long = System.currentTimeMillis()): String {
    val days = (now - published).coerceAtLeast(0) / 86400000
    if (AppLanguage.swedish) {
        fun amount(count: Long, singular: String, plural: String) =
            "$count ${if (count == 1L) singular else plural}"
        return when {
            days == 0L -> "I dag"
            days < 7 -> amount(days, "dag", "dagar")
            days < 30 -> amount(days / 7, "vecka", "veckor")
            days < 365 -> amount(days / 30, "månad", "månader")
            else -> "${days / 365} år"
        }
    }
    fun units(count: Long, unit: String) = "$count $unit${if (count == 1L) "" else "s"}"
    return when { days == 0L -> uiText("Today", "I dag"); days < 7 -> units(days, "day"); days < 30 -> units(days / 7, "week"); days < 365 -> units(days / 30, "month"); else -> units(days / 365, "year") }
}
/** Compact age for the right edge of a row: "Today", "3d", "2w", "5mo", "2y". */
fun shortAge(published: Long, now: Long = System.currentTimeMillis()): String {
    val days = (now - published).coerceAtLeast(0) / 86400000
    return when { days == 0L -> uiText("Today", "I dag"); days < 7 -> "${days}d"; days < 30 -> (if (AppLanguage.swedish) "${days / 7}v" else "${days / 7}w"); days < 365 -> (if (AppLanguage.swedish) "${days / 30} mån" else "${days / 30}mo"); else -> (if (AppLanguage.swedish) "${days / 365} år" else "${days / 365}y") }
}
/** Keep short episodes and positive remainders distinct from the actual end. */
fun length(milliseconds: Long): String {
    if (milliseconds <= 0) return "0 s"
    if (milliseconds < 1_000) return "<1 s"
    if (milliseconds < 60_000) return "${milliseconds / 1000} s"
    val minutes = (milliseconds - 1) / 60_000 + 1
    return if (minutes >= 60) "${minutes / 60} h ${"%02d".format(minutes % 60)}" else "$minutes min"
}
/** A clock reading: m:ss, or h:mm:ss past an hour. */
fun clock(milliseconds: Long): String {
    val sec = milliseconds.coerceAtLeast(0) / 1000
    return if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec % 3600 / 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)
}
/** 1.25×, 1×, 0.8× */
fun speedLabel(speed: Float) = "%.2f".format(AppLanguage.locale, speed).trimEnd('0').trimEnd('.', ',') + "×"
