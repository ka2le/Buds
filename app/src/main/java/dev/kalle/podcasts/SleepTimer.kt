package dev.kalle.podcasts

/** Session-only listening limit. Monotonic wall time is independent of playback speed. */
data class SleepTimerState(val remainingMs: Long? = null, val episodeId: String? = null) {
    val active get() = remainingMs != null || episodeId != null
    val shortLabel: String? get() = when {
        remainingMs != null && remainingMs >= 60_000 -> "${(remainingMs + 59_999) / 60_000}m"
        remainingMs != null -> "${(remainingMs + 999) / 1_000}s"
        episodeId != null -> uiText("End", "Slut")
        else -> null
    }
}

/** An explicit choice for the currently stopped episode. Never infer a sleep stop
 * from a saved position, an ordinary pause or a seek to the end. */
internal data class SleepFinish(val episodeId: String, val nextId: String?, val removesDownload: Boolean)

internal fun Library.validatedSleepStop(): Library {
    val id = sleepStoppedAtEnd ?: return this
    return if (id == selectedEpisode && episode(id)?.played == false) this else copy(sleepStoppedAtEnd = null)
}

internal fun Library.sleepFinish(stoppedAtEnd: String? = sleepStoppedAtEnd): SleepFinish? {
    if (stoppedAtEnd == null || stoppedAtEnd != selectedEpisode) return null
    val episode = episode(stoppedAtEnd)?.takeUnless { it.played } ?: return null
    val next = if (preferences.playNext) nextDownloaded(episode.id) else null
    return SleepFinish(episode.id, next?.id, episode.localFile != null && effective(episode.podcastId).deleteFinished)
}

class SleepTimer {
    var state = SleepTimerState()
        private set
    private var lastTime: Long? = null
    private var listening = false

    fun set(value: SleepTimerState, now: Long, playing: Boolean) {
        state = value
        lastTime = now
        listening = playing
    }

    /** Returns true exactly once on duration expiry; paused/buffering time never counts. */
    fun update(now: Long, playing: Boolean): Boolean {
        val elapsed = if (listening) (now - (lastTime ?: now)).coerceAtLeast(0) else 0
        lastTime = now
        listening = playing
        val remaining = state.remainingMs ?: return false
        if (remaining <= elapsed) { state = SleepTimerState(); return true }
        state = state.copy(remainingMs = remaining - elapsed)
        return false
    }

    /** End limits belong to the episode chosen by the listener, never a later selection. */
    fun ended(id: String): Boolean {
        if (state.episodeId != id) return false
        state = SleepTimerState()
        return true
    }

    fun transition(id: String?) {
        if (state.episodeId != null && state.episodeId != id) state = SleepTimerState()
    }
}
