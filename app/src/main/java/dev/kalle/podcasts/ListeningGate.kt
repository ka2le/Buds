package dev.kalle.podcasts

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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

/** Gate every explicit Play, including framework/headset Play; automatic episode continuation stays internal. */
class ListeningGate(private val context: Context, private val player: Player, private val scope: CoroutineScope,
    private val promote: (String) -> Boolean, private val warningFinished: () -> Unit,
    private val localWarningPlayer: Player = player) {
    private val repo get() = context.repository
    private var work: Job? = null
    private var ending: Job? = null
    private val visit = UUID.randomUUID().toString()
    private var visitEnded = true
    private var token: String? = null
    private var ready = false
    private var speaking = false
    private var voiceFailed = false
    private var saved: MediaItem? = null
    private var position = 0L
    private var speed = 1f
    private var tts: TextToSpeech? = null
    private var generation = 0
    private val handler = Handler(Looper.getMainLooper())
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
        if (player.playWhenReady || speaking || saved != null || work?.isActive == true || token != null) return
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
        player.setPlaybackSpeed(1f); player.prepare(); repo.ownsAudio = true; player.play()
    }

    fun play() {
        HeadphoneTrace.state(context, "gate.play pending=${work?.isActive == true} speaking=$speaking saved=${saved != null}", player)
        if (player.playWhenReady || work?.isActive == true || speaking || saved != null) return
        if (player.currentMediaItem == null) return
        val confirmation = token.takeIf { ready || (voiceFailed && repo.appVisible) }
        val id = player.currentMediaItem?.mediaId
        work = scope.launch {
            ending?.join()
            visitEnded = false
            val response = withContext(Dispatchers.IO) { request(confirmation) }
            HeadphoneTrace.state(context, "gate.result status=${response.getString("status")}", player)
            if (id != player.currentMediaItem?.mediaId) return@launch
            when (response.getString("status")) {
                "allowed" -> {
                    token = null; ready = false; voiceFailed = false; repo.listeningNotice.value = null
                    player.prepare(); repo.ownsAudio = true; player.play()
                }
                "warn", "blocked" -> {
                    token = response.getString("confirmation"); ready = false
                    val message = response.getString("message") ?: uiText("One Breath could not check listening. Open Buds to retry.", "One Breath kunde inte kontrollera lyssningen. Öppna Buds och försök igen.")
                    repo.listeningNotice.value = message
                    speak(message, response.getString("uiLanguage"))
                }
                else -> { repo.listeningNotice.value = uiText("One Breath returned an unsupported response. Update both apps and press Play.", "One Breath gav ett svar som inte stöds. Uppdatera båda apparna och tryck på Spela upp.") }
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
        speaking = true
        voiceFailed = false
        if (!promote(message)) { speaking = false; ready = false; token = null; return }
        tts?.shutdown()
        handler.postDelayed({ if (current == generation && speaking && !warningPlaying) speechFailed(message) }, 15_000)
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
        if (player.currentMediaItem?.mediaId == READY_ID) { restore(); warningFinished(); return true }
        if (!warningPlaying) return false
        restore(); ready = true; speaking = false; warningFinished()
        return true
    }
    fun warningFailed() {
        if (player.currentMediaItem?.mediaId == READY_ID) { restore(); warningFinished(); return }
        if (warningPlaying) { restore(); speechFailed(repo.listeningNotice.value.orEmpty()) }
    }
    private fun speechFailed(message: String) {
        ++generation; tts?.stop(); ready = false; speaking = false; voiceFailed = true
        repo.listeningNotice.value = (if (AppLanguage.swedish) "$message Ingen röst tillgänglig. Öppna Buds för att läsa varningen och tryck sedan på Spela upp." else "$message Voice unavailable. Open Buds to read this warning, then press Play.")
        warningFinished()
    }
    private fun restore() {
        if (warningOutput !== player) {
            warningOutput.pause(); warningOutput.clearMediaItems()
            warningOutput = player
            // A route change may have made this same local player active during the warning.
            if (player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_LOCAL) saved?.let { item ->
                player.setMediaItem(item, position)
                player.setPlaybackSpeed(repo.library.value.episode(item.mediaId)?.let { repo.library.value.effective(it.podcastId).speed } ?: speed)
            }
            saved = null
            repo.ownsAudio = false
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
        HeadphoneTrace.state(context, "gate.cancel", player)
        ++generation; work?.cancel(); tts?.stop(); ready = false; token = null; speaking = false
        if (temporaryAudio || saved != null) restore()
        repo.ownsAudio = false; repo.ownAudioEndedAt = android.os.SystemClock.elapsedRealtime()
        repo.listeningNotice.value = null
        if (!visitEnded) {
            visitEnded = true
            ending = scope.launch(Dispatchers.IO) { runCatching { context.contentResolver.call(Uri.parse("content://$AUTHORITY"), "listen.end.v1", null, Bundle().apply { putString("visit", visit); putString("uiLanguage", AppLanguage.locale.language) }) } }
        }
    }
    fun outputChanged() { if (speaking || saved != null) cancel() }
    fun release() { ++generation; work?.cancel(); tts?.shutdown(); localWarningPlayer.removeListener(localWarningListener); handler.removeCallbacksAndMessages(null); speechFile.delete(); readyFile.delete() }
    companion object {
        const val AUTHORITY = "dev.kalle.onebreath.listening"
        const val WARNING_ID = "__one_breath_warning__"
        const val READY_ID = "__headphone_ready__"
    }
}
