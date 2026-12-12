package dev.kalle.podcasts

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.DefaultMediaItemConverter
import androidx.media3.cast.MediaItemConverter
import androidx.media3.cast.RemoteCastPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlayerTransferState
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight

/** Local playback still works on devices without Google Play services. */
internal fun castContextOrNull(context: Context): CastContext? = runCatching {
    if (GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context) != ConnectionResult.SUCCESS) null
    else CastContext.getSharedInstance(context)
}.getOrNull()

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
internal fun podcastOutputPlayer(context: Context, localPlayer: Player, repo: PodcastRepository): Player {
    if (castContextOrNull(context) == null) return localPlayer
    val remote = RemoteCastPlayer.Builder(context)
        .setMediaItemConverter(PodcastCastMediaItemConverter(repo))
        .setSeekBackIncrementMs(15_000).setSeekForwardIncrementMs(30_000).build()
    return CastPlayer.Builder(context).setLocalPlayer(localPlayer).setRemotePlayer(remote)
        .setTransferCallback { source, target -> transferPodcastState(source, target, repo) }.build()
}

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
internal fun transferPodcastState(source: Player, target: Player, repo: PodcastRepository) {
    if (source.currentMediaItem?.mediaId in setOf(ListeningGate.WARNING_ID, ListeningGate.READY_ID)) {
        // A device can be chosen while local speech/readiness is active. Keep that private
        // clip off the receiver and wait for an explicit Play on the actual podcast.
        target.pause()
        val episode = repo.library.value.episode(repo.library.value.selectedEpisode)
        if (episode == null) target.clearMediaItems() else target.setMediaItem(repo.mediaItem(episode), episode.position)
    } else PlayerTransferState.fromPlayer(source).setToPlayer(target)
}

/** Receivers fetch the feed's audio URL; private downloaded files stay on the phone. */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
internal class PodcastCastMediaItemConverter(private val repo: PodcastRepository) : MediaItemConverter {
    private val delegate = DefaultMediaItemConverter()
    override fun toMediaQueueItem(mediaItem: MediaItem): MediaQueueItem {
        val episode = repo.library.value.episode(mediaItem.mediaId)
            ?: throw IllegalArgumentException(uiText("This audio is only available on the phone", "Ljudet finns bara på telefonen"))
        val remote = mediaItem.buildUpon().setUri(episode.audio)
            .setMimeType(castAudioMimeType(episode.audio)).build()
        return delegate.toMediaQueueItem(remote)
    }
    override fun toMediaItem(mediaQueueItem: MediaQueueItem): MediaItem {
        val restored = delegate.toMediaItem(mediaQueueItem)
        return repo.library.value.episode(restored.mediaId)?.let(repo::mediaItem) ?: restored
    }
}

internal fun castAudioMimeType(url: String): String = when (Uri.parse(url).lastPathSegment?.substringAfterLast('.')?.lowercase()) {
    "m4a", "mp4" -> "audio/mp4"
    "aac" -> "audio/aac"
    "ogg", "opus" -> "audio/ogg"
    "flac" -> "audio/flac"
    "wav" -> "audio/wav"
    "m3u8" -> "application/x-mpegURL"
    else -> "audio/mpeg"
}

internal open class CastSessionEvents : SessionManagerListener<CastSession> {
    override fun onSessionStarting(session: CastSession) {}
    override fun onSessionStarted(session: CastSession, sessionId: String) {}
    override fun onSessionStartFailed(session: CastSession, error: Int) {}
    override fun onSessionEnding(session: CastSession) {}
    override fun onSessionEnded(session: CastSession, error: Int) {}
    override fun onSessionResuming(session: CastSession, sessionId: String) {}
    override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {}
    override fun onSessionResumeFailed(session: CastSession, error: Int) {}
    override fun onSessionSuspended(session: CastSession, reason: Int) {}
}

/** Completes an explicit return even if the menu is dismissed while Cast is disconnecting. */
internal fun returnFromCast(casts: CastContext, transfer: () -> Unit, failure: () -> Unit) {
    val manager = casts.sessionManager
    val handler = Handler(Looper.getMainLooper())
    var finished = false
    lateinit var timeout: Runnable
    val listener = object : CastSessionEvents() {
        private fun finish() {
            if (finished) return
            finished = true
            manager.removeSessionManagerListener(this, CastSession::class.java)
            handler.removeCallbacks(timeout)
            // Let CastPlayer finish moving its state back to the local player first.
            handler.post { runCatching(transfer).onFailure { failure() } }
        }
        override fun onSessionEnded(session: CastSession, error: Int) = finish()
        override fun onSessionStartFailed(session: CastSession, error: Int) = finish()
        override fun onSessionResumeFailed(session: CastSession, error: Int) = finish()
    }
    timeout = Runnable { finished = true; manager.removeSessionManagerListener(listener, CastSession::class.java); failure() }
    manager.addSessionManagerListener(listener, CastSession::class.java)
    handler.postDelayed(timeout, 15_000)
    try { manager.endCurrentSession(true) }
    catch (_: RuntimeException) { manager.removeSessionManagerListener(listener, CastSession::class.java); handler.removeCallbacks(timeout); failure() }
}
