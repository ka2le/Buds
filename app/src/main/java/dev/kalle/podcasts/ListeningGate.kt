package dev.kalle.podcasts

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.KeyEvent
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.DeviceInfo
import androidx.media3.common.PlaybackException
import kotlinx.coroutines.*
import java.io.File
import java.io.DataOutputStream
import java.util.Locale
import java.util.UUID

/** Operates on the service's live output. Setting a Media3 item retains playWhenReady. */
internal interface EpisodeOutput {
    val id: String?
    val position: Long
    val playWhenReady: Boolean
    val ended: Boolean
    val idle: Boolean
    val remote: Boolean
    val localFile: String?
    fun pause()
    fun replace(episode: Episode, position: Long)
    fun seek(position: Long)
}

private class SessionOutput(val player: Player, val repo: PodcastRepository) : EpisodeOutput {
    override val id get() = player.currentMediaItem?.mediaId
    override val position get() = player.currentPosition
    override val playWhenReady get() = player.playWhenReady
    override val ended get() = player.playbackState == Player.STATE_ENDED
    override val idle get() = player.playbackState == Player.STATE_IDLE
    override val remote get() = player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE
    override val localFile get() = player.currentMediaItem?.localConfiguration?.uri
        ?.takeIf { it.scheme == "file" }?.lastPathSegment
    override fun pause() = player.pause()
    override fun replace(episode: Episode, position: Long) {
        player.setMediaItem(repo.mediaItem(episode), position)
        player.setPlaybackSpeed(repo.library.value.effective(episode.podcastId).speed)
    }
    override fun seek(position: Long) = player.seekTo(position)
}

private fun EpisodeOutput.shouldSwitchToFile(episode: Episode) =
    !remote && episode.localFile != null && episode.localFile != localFile

internal fun EpisodeOutput.refreshDownload(episode: Episode) {
    if (id != episode.id || !shouldSwitchToFile(episode)) return
    if (idle && playWhenReady) pause()
    replace(episode, position)
}

/** Return true only when this Play should start a new authorization request. */
internal fun EpisodeOutput.selectForPlay(episode: Episode, busy: Boolean, sleepStoppedAtEnd: String? = null): Boolean {
    if (busy) return false
    val switching = id != episode.id
    if (!switching && playWhenReady && !idle && !ended) return false
    if (playWhenReady) pause()
    // A restored item is IDLE, not ENDED. A seek made before the library
    // catches up still takes precedence over the saved endpoint.
    val restart = episode.played || (!switching && ended) ||
        (sleepStoppedAtEnd == episode.id && (switching || position >= minOf(episode.position, episode.duration ?: Long.MAX_VALUE)))
    val start = when {
        restart -> 0L
        switching -> episode.position.takeUnless { episode.duration != null && it >= episode.duration } ?: 0L
        else -> position
    }
    // A seek on the unprepared Media3 item can retain its original start
    // position. Supply a fresh start position just as seekEpisode does for idle.
    if (switching || shouldSwitchToFile(episode) || (idle && restart)) replace(episode, start)
    else if (restart) seek(start)
    return true
}

internal fun EpisodeOutput.seekEpisode(episode: Episode, target: Long, busy: Boolean) {
    if (busy || (id != null && id != episode.id)) return
    if (id == null || idle || shouldSwitchToFile(episode)) {
        if ((id == null || idle) && playWhenReady) pause()
        replace(episode, target)
    } else seek(target)
}

/** Media3 exposes a requested seek immediately on its own looper. Compose's controller
 * snapshot can still be one or more taps behind, particularly when paused. */
internal fun EpisodeOutput.skipEpisode(episode: Episode, delta: Long, duration: Long?, busy: Boolean): Long? {
    if (busy || (id != null && id != episode.id)) return null
    val base = if (id == null) episode.position else position
    val target = (base + delta).coerceIn(0L, duration ?: Long.MAX_VALUE)
    seekEpisode(episode, target, busy)
    return target
}

/** Early taps are discarded. Only One Breath can authorize a fresh request. */
internal class ListeningWarning(private val now: () -> Long) {
    private var token: String? = null
    private var requiresScreen = false
    private var retryAt = 0L
    private var ignoredDownTime: Long? = null
    var speaking = false
        private set

    val blocksPress get() = speaking || now() < retryAt

    fun begin(confirmation: String?) {
        token = confirmation
        speaking = true
        requiresScreen = false
    }

    fun finished() {
        speaking = false
        retryAt = now() + 3_000
    }

    fun voiceFailed() {
        speaking = false
        requiresScreen = true
    }

    fun confirmation(visible: Boolean) = token.takeIf { !blocksPress && (!requiresScreen || visible) }

    // Consume taps before Media3 can interpret them as Pause or queue a delayed single/double tap.
    fun consumeKey(code: Int, repeat: Int, downTime: Long): Boolean = when (code) {
        KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
            if (blocksPress) {
                ignoredDownTime = downTime
                true
            } else repeat > 0 && ignoredDownTime == downTime
        }
        KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND -> blocksPress
        else -> false
    }

    fun clear() {
        token = null
        speaking = false
        requiresScreen = false
        retryAt = 0L
        ignoredDownTime = null
    }
}

/** Gate every explicit Play, including framework/headset Play; automatic episode continuation stays internal. */
class ListeningGate(private val context: Context, private val player: Player, private val scope: CoroutineScope,
    private val promote: (String) -> Boolean, private val warningFinished: () -> Unit,
    private val localWarningPlayer: Player = player) {
    private val repo get() = context.repository
    private val output = SessionOutput(player, repo)
    private var work: Job? = null
    private var attempt: ReplayHistory.Attempt? = null
    private var settling: Job? = null
    private var ending: Job? = null
    private val visit = UUID.randomUUID().toString()
    private var visitEnded = true
    internal val warning = ListeningWarning(SystemClock::elapsedRealtime)
    private var saved: MediaItem? = null
    private var position = 0L
    private var speed = 1f
    private var tts: TextToSpeech? = null
    private var generation = 0
    private val handler = Handler(Looper.getMainLooper())
    private val temporaryTimeout = Runnable {
        HeadphoneTrace.state(context, "gate.temporaryTimeout", player)
        warningFailed()
    }
    private val speechFile = File(context.cacheDir, "one-breath-warning.wav")
    private val readyFile = File(context.cacheDir, "headphone-ready.wav")
    private var warningOutput: Player = player
    val warningPlaying get() = warningOutput.currentMediaItem?.mediaId == WARNING_ID
    val temporaryAudio get() = warningPlaying || player.currentMediaItem?.mediaId == READY_ID
    val sourceId get() = saved?.mediaId ?: player.currentMediaItem?.mediaId
    private val localWarningListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (warningOutput === localWarningPlayer && warningOutput !== player && playbackState == Player.STATE_ENDED) warningEnded()
        }
        override fun onPlayerError(error: PlaybackException) {
            if (warningOutput === localWarningPlayer && warningOutput !== player) warningFailed()
        }
    }
    init { if (localWarningPlayer !== player) localWarningPlayer.addListener(localWarningListener) }

    /** A finite silent route check registers this session with Android's audio-activity monitor. */
    fun armHeadphones() {
        HeadphoneTrace.state(context, "gate.arm", player)
        if (player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) return
        // A pending (even expired) confirmation must never prevent reclaiming headphone controls.
        if (player.playWhenReady || busy) return
        val audio = context.getSystemService(android.media.AudioManager::class.java)
        if (audio.isMusicActive || audio.mode != android.media.AudioManager.MODE_NORMAL) return
        val item = player.currentMediaItem ?: return
        saved = item; position = player.currentPosition; speed = player.playbackParameters.speed
        // 250 ms survives audio-output buffering; this never loops or changes podcast progress.
        DataOutputStream(readyFile.outputStream()).use { out ->
            fun le(value: Int, bytes: Int) { repeat(bytes) { out.writeByte(value ushr (8 * it)) } }
            out.writeBytes("RIFF"); le(4036, 4); out.writeBytes("WAVEfmt "); le(16, 4)
            le(1, 2); le(1, 2); le(8000, 4); le(16000, 4); le(2, 2); le(16, 2)
            out.writeBytes("data"); le(4000, 4); out.write(ByteArray(4000))
        }
        if (!promote(uiText("Ready for headphone Play", "Redo för uppspelning via hörlurar"))) { saved = null; return }
        player.setMediaItem(MediaItem.Builder().setMediaId(READY_ID).setUri(Uri.fromFile(readyFile))
            .setMediaMetadata(item.mediaMetadata).build())
        handler.postDelayed(temporaryTimeout, 5_000)
        player.setPlaybackSpeed(1f); player.prepare(); repo.ownsAudio = true; player.play()
    }

    private val busy get() = warning.speaking || saved != null || temporaryAudio || work?.isActive == true

    fun openNote(id: String, target: Long) {
        val episode = repo.library.value.episode(id) ?: return
        cancel()
        output.pause()
        output.replace(episode, target)
    }

    /** A continuation belongs to the current listening visit. A paused selection waits for Play. */
    internal fun loadNext(next: Episode, play: Boolean) {
        val start = if (next.duration != null && next.position >= next.duration) 0L else next.position
        output.replace(next, start)
        if (play) { player.prepare(); player.play() }
    }

    internal fun advanceAfterDelete(id: String, next: Episode?, playNext: Boolean): Boolean {
        // The live session can already have advanced while the old menu was still visible.
        if (sourceId != null && sourceId != id) return false
        val continuing = next != null && playNext && player.isPlaying && !temporaryAudio
        if (!continuing) {
            cancel()
            output.pause()
        }
        if (next == null) player.clearMediaItems() else loadNext(next, continuing)
        return true
    }

    fun seekEpisode(id: String, target: Long) {
        val episode = repo.library.value.episode(id) ?: return
        output.seekEpisode(episode, target, busy)
    }

    fun skipEpisode(id: String, delta: Long): Long? {
        val episode = repo.library.value.episode(id) ?: return null
        return output.skipEpisode(episode, delta, player.duration.takeIf { it > 0 } ?: episode.duration, busy)
    }

    // Framework headset controls may prepare a restored idle item before delivering Play.
    fun refreshDownload() {
        if (!busy) repo.library.value.episode(output.id)?.let(output::refreshDownload)
    }

    // A real tap during the silent clip belongs to the paused episode. Restore it before
    // Media3 decides whether a toggle means Play or Pause. Never interrupt a spoken warning.
    fun consumeMediaButton(key: KeyEvent): Boolean {
        if (warning.consumeKey(key.keyCode, key.repeatCount, key.downTime)) return true
        if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) {
            when (key.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_HEADSETHOOK -> finishReadiness()
            }
        }
        return false
    }

    private fun finishReadiness(): Boolean {
        if (player.currentMediaItem?.mediaId != READY_ID) return false
        restore()
        warningFinished()
        return true
    }

    // Capture the exact request on the player thread, before a retry can replace it.
    fun finishAttempt(id: String?, failedAtStart: Boolean = false, unreadableFile: String? = null) {
        val current = attempt?.takeIf { it.id == id } ?: return
        attempt = null
        settling = repo.scope.launch { repo.endPlaybackAttempt(current, failedAtStart, unreadableFile) }
    }

    fun play(requestedId: String? = null) {
        HeadphoneTrace.state(context, "gate.play pending=${work?.isActive == true} guarded=${warning.blocksPress} saved=${saved != null}", player)
        if (warning.blocksPress) return
        finishReadiness()
        val library = repo.library.value
        val episode = library.episode(requestedId ?: output.id) ?: return
        if (!output.selectForPlay(episode, busy, library.sleepStoppedAtEnd)) return
        val confirmation = warning.confirmation(repo.appVisible)
        val id = episode.id
        finishAttempt(attempt?.id)
        val requestAttempt = ReplayHistory.Attempt(id)
        attempt = requestAttempt
        work = scope.launch {
            settling?.join()
            repo.beginPlayback(requestAttempt)
            ending?.join()
            visitEnded = false
            val response = withContext(Dispatchers.IO) { request(confirmation) }
            HeadphoneTrace.state(context, "gate.result status=${response.getString("status")}", player)
            if (id != player.currentMediaItem?.mediaId) return@launch
            when (response.getString("status")) {
                "allowed" -> {
                    // A download can also complete while the provider is deciding.
                    val latest = repo.library.value.episode(id) ?: return@launch
                    output.refreshDownload(latest)
                    warning.clear()
                    repo.listeningNotice.value = null
                    player.prepare(); repo.ownsAudio = true; player.play()
                }
                "warn", "blocked" -> {
                    finishAttempt(id)
                    warning.begin(response.getString("confirmation"))
                    val message = response.getString("message") ?: uiText("One Breath could not check listening. Open Buds to retry.", "One Breath kunde inte kontrollera lyssningen. Öppna Buds och försök igen.")
                    repo.listeningNotice.value = message
                    speak(message, response.getString("uiLanguage"))
                }
                else -> {
                    finishAttempt(id)
                    repo.listeningNotice.value = uiText("One Breath returned an unsupported response. Update both apps and press Play.", "One Breath gav ett svar som inte stöds. Uppdatera båda apparna och tryck på Spela upp.")
                }
            }
        }
    }
    private fun request(confirmation: String?): Bundle {
        val provider = context.packageManager.resolveContentProvider(AUTHORITY, 0)
        if (provider == null) return Bundle().apply { putString("status", "allowed") }
        if (provider.packageName != "dev.kalle.onebreath") return Bundle().apply { putString("status", "blocked"); putString("message", uiText("The One Breath connection could not be verified. Open One Breath to retry.", "Det gick inte att verifiera anslutningen till One Breath. Öppna One Breath och försök igen.")) }
        return try {
            context.contentResolver.call(Uri.parse("content://$AUTHORITY"), "listen.v1", null,
                Bundle().apply { putString("confirmation", confirmation); putString("visit", visit); putString("uiLanguage", AppLanguage.locale.language) })
                ?: error(uiText("Empty listening response", "Tomt svar på lyssningsförfrågan"))
        } catch (_: Exception) {
            Bundle().apply { putString("status", "blocked"); putString("message", uiText("One Breath is unavailable. Open One Breath, then press Play to retry.", "One Breath är inte tillgänglig. Öppna One Breath och tryck sedan på Spela upp för att försöka igen.")) }
        }
    }
    private fun speak(message: String, language: String?) {
        // Original providers use an English warning and omit the language field.
        val locale = when {
            language != null -> Locale.forLanguageTag(language)
            message.startsWith("One Breath: ") -> Locale.ENGLISH
            else -> AppLanguage.locale
        }
        val current = ++generation
        if (!promote(message)) { warning.clear(); return }
        tts?.shutdown()
        handler.postDelayed({ if (current == generation && warning.speaking && !warningPlaying) speechFailed(message) }, 15_000)
        val engine = TextToSpeech(context) { status -> handler.post {
            if (current != generation) return@post
            val voice = tts
            if (status != TextToSpeech.SUCCESS || voice == null || voice.setLanguage(locale) < 0) {
                // The visible warning is still actionable if no offline voice is installed.
                speechFailed(message)
                return@post
            }
            voice.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { handler.post {
                    if (current != generation) return@post
                    saved = player.currentMediaItem; position = player.currentPosition; speed = player.playbackParameters.speed
                    // Private synthesized audio stays on the phone while a Cast receiver remains paused.
                    warningOutput = if (player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) localWarningPlayer else player
                    player.pause()
                    warningOutput.setMediaItem(MediaItem.Builder().setMediaId(WARNING_ID).setUri(Uri.fromFile(speechFile))
                        .setMediaMetadata(MediaMetadata.Builder().setTitle("One Breath").setArtist(message).build()).build())
                    // A suppressed or stalled output may never send STATE_ENDED.
                    handler.postDelayed(temporaryTimeout, 30_000)
                    warningOutput.setPlaybackSpeed(1f); warningOutput.prepare(); repo.ownsAudio = true; warningOutput.play()
                } }
                @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { handler.post {
                    if (current == generation) speechFailed(message)
                } }
            })
            if (voice.synthesizeToFile(message, Bundle(), speechFile, "one-breath-$current") == TextToSpeech.ERROR) speechFailed(message)
        } }
        tts = engine
    }
    fun warningEnded(): Boolean {
        if (finishReadiness()) return true
        if (!warningPlaying) return false
        ++generation
        restore()
        warning.finished()
        HeadphoneTrace.state(context, "gate.warningFinished", player)
        warningFinished()
        return true
    }
    fun warningFailed() {
        if (finishReadiness()) return
        if (warningPlaying) { restore(); speechFailed(repo.listeningNotice.value.orEmpty()) }
    }
    private fun speechFailed(message: String) {
        ++generation; tts?.stop(); warning.voiceFailed()
        repo.listeningNotice.value = (if (AppLanguage.swedish) "$message Ingen röst tillgänglig. Öppna Buds för att läsa varningen och tryck sedan på Spela upp." else "$message Voice unavailable. Open Buds to read this warning, then press Play.")
        warningFinished()
    }
    private fun restore() {
        handler.removeCallbacks(temporaryTimeout)
        // A clip that never reached isPlaying won't deliver a matching stopped callback.
        repo.ownsAudio = false
        repo.ownAudioEndedAt = SystemClock.elapsedRealtime()
        if (warningOutput !== player) {
            warningOutput.pause(); warningOutput.clearMediaItems()
            warningOutput = player
            // A route change may have made this same local player active during the warning.
            if (player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_LOCAL) saved?.let { item ->
                player.setMediaItem(item, position)
                player.setPlaybackSpeed(repo.library.value.episode(item.mediaId)?.let { repo.library.value.effective(it.podcastId).speed } ?: speed)
            }
            saved = null
            return
        }
        player.pause()
        saved?.let { item ->
            player.setMediaItem(item, position)
            val currentSpeed = repo.library.value.episode(item.mediaId)?.let { repo.library.value.effective(it.podcastId).speed } ?: speed
            player.setPlaybackSpeed(currentSpeed)
        }
        saved = null
    }
    fun cancel() {
        finishAttempt(attempt?.id)
        HeadphoneTrace.state(context, "gate.cancel", player)
        ++generation; work?.cancel(); tts?.stop(); warning.clear()
        if (temporaryAudio || saved != null) restore()
        repo.ownsAudio = false; repo.ownAudioEndedAt = android.os.SystemClock.elapsedRealtime()
        repo.listeningNotice.value = null
        if (!visitEnded) {
            visitEnded = true
            ending = scope.launch(Dispatchers.IO) { runCatching { context.contentResolver.call(Uri.parse("content://$AUTHORITY"), "listen.end.v1", null, Bundle().apply { putString("visit", visit); putString("uiLanguage", AppLanguage.locale.language) }) } }
        }
    }
    fun outputChanged() { if (warning.speaking || saved != null) cancel() }
    fun release() { finishAttempt(attempt?.id); ++generation; work?.cancel(); tts?.shutdown(); localWarningPlayer.removeListener(localWarningListener); handler.removeCallbacksAndMessages(null); speechFile.delete(); readyFile.delete() }
    companion object {
        const val AUTHORITY = "dev.kalle.onebreath.listening"
        const val WARNING_ID = "__one_breath_warning__"
        const val READY_ID = "__headphone_ready__"
    }
}
