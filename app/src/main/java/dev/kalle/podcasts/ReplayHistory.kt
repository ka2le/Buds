package dev.kalle.podcasts

/**
 * In-memory ownership of the played check cleared for a new listen. Called under
 * the library write lock. A file transfer and a stream can race for the same
 * episode. Only the last failure can restore it, and either success ends the claim.
 */
internal class ReplayHistory {
    class Attempt(val id: String)
    private val transfers = mutableSetOf<String>()
    private var playback: Attempt? = null

    fun forget(id: String) {
        transfers.remove(id)
        if (playback?.id == id) playback = null
    }

    fun begin(library: Library, id: String, play: Attempt? = null): Library {
        val episode = library.episode(id) ?: return library
        val pending = episode.played || playback?.id == id || id in transfers
        if (play != null) playback = play.takeIf { pending }
        else if (pending) transfers.add(id)
        return if (episode.played) library.markSelected(setOf(id), false) else library
    }

    fun playbackEnded(library: Library, attempt: Attempt, failedAtStart: Boolean, unreadableFile: String? = null): Library {
        if (playback !== attempt) return library
        playback = null
        if (!failedAtStart) {
            forget(attempt.id)
            return library
        }
        return restore(library, attempt.id, unreadableFile)
    }

    // DownloadJobs serializes transfers per episode, including their final write.
    fun downloadFailed(library: Library, id: String): Library =
        if (transfers.remove(id)) restore(library, id) else library

    private fun restore(library: Library, id: String, unreadableFile: String? = null): Library {
        if (playback?.id == id || id in transfers) return library
        val episode = library.episode(id) ?: return library
        if (episode.played || episode.position > 0 || (episode.localFile != null && episode.localFile != unreadableFile)) return library
        return library.copy(
            restoredRetries = library.restoredRetries + id,
            episodes = library.episodes.map { if (it.id == id) it.copy(played = true) else it },
        )
    }
}
