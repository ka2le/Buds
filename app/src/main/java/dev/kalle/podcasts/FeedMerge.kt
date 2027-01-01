package dev.kalle.podcasts

import java.security.MessageDigest

data class ParsedEpisode(val identity: String, val title: String, val description: String, val audio: String, val artwork: String?, val published: Long, val duration: Long?, val episodeNumber: Int? = null, val seasonNumber: Int? = null)
data class ParsedFeed(val title: String, val description: String, val artwork: String?, val episodes: List<ParsedEpisode>)
data class MergeResult(val library: Library, val newEpisodeIds: List<String>)
fun stableId(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).take(16).joinToString("") { "%02x".format(it) }
fun mergeFeed(library: Library, podcast: Podcast, parsed: ParsedFeed, now: Long): MergeResult {
    val previous = library.episodes.filter { it.podcastId == podcast.id }.associateBy { it.identity }
    val incoming = parsed.episodes.distinctBy { it.identity }.map { raw ->
        val old = previous[raw.identity]
        Episode(old?.id ?: stableId(podcast.id + raw.identity), podcast.id, raw.identity, raw.title, raw.description, raw.audio, raw.artwork?.takeIf { it.isNotBlank() } ?: old?.artwork, raw.published, raw.duration ?: old?.duration, old?.position ?: 0, old?.played ?: false, old?.localFile, old?.downloadError, raw.episodeNumber ?: old?.episodeNumber, raw.seasonNumber ?: old?.seasonNumber)
    }
    val incomingIds = incoming.map { it.id }.toSet()
    val all = library.episodes.filter { it.id !in incomingIds } + incoming
    val updated = podcast.copy(title = parsed.title, description = parsed.description, artwork = parsed.artwork?.takeIf { it.isNotBlank() } ?: podcast.artwork, refreshedAt = now, error = null)
    return MergeResult(library.copy(podcasts = library.podcasts.map { if (it.id == podcast.id) updated else it }, episodes = all), incoming.filter { it.identity !in previous }.map { it.id })
}
