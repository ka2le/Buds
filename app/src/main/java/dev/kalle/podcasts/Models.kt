package dev.kalle.podcasts

import java.security.MessageDigest

enum class EpisodeOrder { OLDEST, NEWEST }
data class Preferences(val speed: Float = 1f, val autoDownload: Boolean = false, val deleteFinished: Boolean = true, val order: EpisodeOrder = EpisodeOrder.OLDEST)
data class Overrides(val speed: Float? = null, val autoDownload: Boolean? = null, val deleteFinished: Boolean? = null, val order: EpisodeOrder? = null) {
    fun effective(defaults: Preferences) = Preferences(speed ?: defaults.speed, autoDownload ?: defaults.autoDownload, deleteFinished ?: defaults.deleteFinished, order ?: defaults.order)
}
data class Podcast(val id: String, val url: String, val title: String, val description: String = "", val artwork: String? = null, val overrides: Overrides = Overrides(), val hidePlayed: Boolean = true, val refreshedAt: Long = 0, val error: String? = null)
data class Episode(val id: String, val podcastId: String, val identity: String, val title: String, val description: String, val audio: String, val artwork: String? = null, val published: Long = 0, val duration: Long? = null, val position: Long = 0, val played: Boolean = false, val localFile: String? = null, val downloadError: String? = null)
data class Library(val preferences: Preferences = Preferences(), val podcasts: List<Podcast> = emptyList(), val episodes: List<Episode> = emptyList(), val selectedEpisode: String? = null) {
    fun podcast(id: String) = podcasts.find { it.id == id }
    fun episode(id: String?) = episodes.find { it.id == id }
    fun effective(podcastId: String) = podcast(podcastId)?.overrides?.effective(preferences) ?: preferences
    fun visibleEpisodes(podcast: Podcast) = episodes.filter { it.podcastId == podcast.id && (!podcast.hidePlayed || !it.played || it.localFile != null) }.let { list -> if (effective(podcast.id).order == EpisodeOrder.OLDEST) list.sortedWith(compareBy<Episode> { it.published }.thenBy { it.id }) else list.sortedWith(compareByDescending<Episode> { it.published }.thenBy { it.id }) }
    fun globalOrder(order: EpisodeOrder, clearCustom: Boolean) = copy(preferences = preferences.copy(order = order), podcasts = if (clearCustom) podcasts.map { it.copy(overrides = it.overrides.copy(order = null)) } else podcasts)
}
data class ParsedEpisode(val identity: String, val title: String, val description: String, val audio: String, val artwork: String?, val published: Long, val duration: Long?)
data class ParsedFeed(val title: String, val description: String, val artwork: String?, val episodes: List<ParsedEpisode>)
data class MergeResult(val library: Library, val newEpisodeIds: List<String>)
fun stableId(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).take(16).joinToString("") { "%02x".format(it) }
fun mergeFeed(library: Library, podcast: Podcast, parsed: ParsedFeed, now: Long): MergeResult {
    val previous = library.episodes.filter { it.podcastId == podcast.id }.associateBy { it.identity }
    val incoming = parsed.episodes.distinctBy { it.identity }.map { raw ->
        val old = previous[raw.identity]
        Episode(old?.id ?: stableId(podcast.id + raw.identity), podcast.id, raw.identity, raw.title, raw.description, raw.audio, raw.artwork, raw.published, raw.duration ?: old?.duration, old?.position ?: 0, old?.played ?: false, old?.localFile, old?.downloadError)
    }
    val incomingIds = incoming.map { it.id }.toSet()
    val all = library.episodes.filter { it.id !in incomingIds } + incoming
    val updated = podcast.copy(title = parsed.title, description = parsed.description, artwork = parsed.artwork, refreshedAt = now, error = null)
    return MergeResult(library.copy(podcasts = library.podcasts.map { if (it.id == podcast.id) updated else it }, episodes = all), incoming.filter { it.identity !in previous }.map { it.id })
}
fun shouldDeleteFinished(episode: Episode, effective: Preferences) = episode.played && episode.localFile != null && effective.deleteFinished
