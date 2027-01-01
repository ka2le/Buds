package dev.kalle.podcasts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.Intent
import android.os.IBinder
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import java.io.File

fun PodcastRepository.mediaItem(episode: Episode): MediaItem {
    val podcast = library.value.podcast(episode.podcastId)
    val uri = episode.localFile?.let { android.net.Uri.fromFile(File(audioDirectory, it)) } ?: android.net.Uri.parse(episode.audio)
    return MediaItem.Builder().setMediaId(episode.id).setUri(uri).setMediaMetadata(MediaMetadata.Builder().setTitle(episode.title).setArtist(podcast?.title).setAlbumTitle(podcast?.title).setArtworkUri((episode.artwork ?: podcast?.artwork)?.let(android.net.Uri::parse)).build()).build()
}

/** Match the source actually being read. A download may finish during a stream. */
internal fun unreadableDownload(episode: Episode?, sourceName: String?, remote: Boolean, code: Int): String? {
    if (remote || episode == null || sourceName == null || sourceName != episode.localFile) return null
    return when (code) {
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> episode.id
        else -> null
    }
}

/** Only the periodic tasks follow playback. Standby and transport listeners stay bound. */
internal class PlaybackTicks(
    private val scope: CoroutineScope,
    private val saveProgress: () -> Unit,
    private val updateTimer: () -> Unit,
) {
    private var progress: Job? = null
    private var countdown: Job? = null

    fun update(listening: Boolean, timer: SleepTimerState) {
        progress = progress.schedule(listening, 5_000, saveProgress)
        countdown = countdown.schedule(listening && timer.remainingMs != null, 250, updateTimer)
    }

    private fun Job?.schedule(enabled: Boolean, interval: Long, tick: () -> Unit): Job? {
        if (!enabled) {
            this?.cancel()
            return null
        }
        if (this?.isActive == true) return this
        return scope.launch {
            while (isActive) {
                delay(interval)
                tick()
            }
        }
    }
}

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class PlaybackService : MediaSessionService() {
    private lateinit var player: Player
    private lateinit var listeningGate: ListeningGate
    private var session: MediaSession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val repo get() = repository
    private var completed: String? = null
    private val sleepTimer = SleepTimer()
    private val playingEpisode get() = player.isPlaying && player.currentMediaItem != null && !listeningGate.temporaryAudio
    private val ticks = PlaybackTicks(serviceScope, { if (playingEpisode) saveProgress() }, { updateSleepTimer() })
    private var timerStoppedEpisode: String? = null
    private var progressWrite: Job? = null

    private val blund = BlundLink(this, ::blundCommand)

    override fun onBind(intent: Intent?): IBinder? =
        if (intent?.action == BLUND_LINK) blund.binder else super.onBind(intent)

    override fun onUnbind(intent: Intent?): Boolean {
        if (intent?.action == BLUND_LINK) { blund.close(); return false }
        return super.onUnbind(intent)
    }

    private fun blundCommand(command: String, data: android.os.Bundle) {
        val id = listeningGate.sourceId
        when (command) {
            "play" -> if (!player.isPlaying || listeningGate.temporaryAudio) listeningGate.play()
            "pause" -> session?.player?.pause()
            "skip" -> if (id != null) listeningGate.skipEpisode(id, data.getLong("value"))
            "seek" -> if (id != null) listeningGate.seekEpisode(id, data.getLong("value"))
            "gain" -> {
                repo.outputLock?.setSleepGain(data.getFloat("gain", 1f).coerceIn(0f, 1f))
                return
            }
            "close" -> { repo.outputLock?.setSleepGain(1f); return }
        }
        publishToBlund()
    }

    private fun publishToBlund() {
        if (!blund.connected) return
        val episode = repo.library.value.episode(listeningGate.sourceId)
        val current = episode != null && !listeningGate.temporaryAudio
        blund.publish(android.os.Bundle().apply {
            putString("title", episode?.title)
            putBoolean("requested", current && player.playWhenReady && player.playbackState != Player.STATE_ENDED)
            putBoolean("playing", playingEpisode)
            putString("problem", when {
                episode == null -> uiText("Choose an episode in Buds", "Välj ett avsnitt i Buds")
                player.playerError != null -> uiText("Buds couldn’t play this episode", "Buds kunde inte spela upp avsnittet")
                else -> repo.listeningNotice.value
            })
            if (current) {
                putLong("position", player.currentPosition)
                putLong("duration", player.duration.takeIf { it > 0 } ?: episode?.duration ?: 0L)
                putFloat("speed", player.playbackParameters.speed)
            }
        })
    }

    private fun finishSleepStop(action: SleepFinish) {
        if (player.playWhenReady || listeningGate.temporaryAudio || player.currentMediaItem?.mediaId != action.episodeId) return
        // Don't act on a stale button after a seek, a change of selection, or a
        // settings/queue change that would alter what the button promised.
        if (timerStoppedEpisode != action.episodeId || repo.library.value.sleepFinish() != action) return
        timerStoppedEpisode = null
        // The timer ended the earlier listening visit. An explicit continuation
        // goes through the same gate as Play, switching sources before cleanup.
        action.nextId?.let { listeningGate.play(it) }
        repo.scope.launch { repo.markPlayed(action.episodeId, true) }
    }
    private fun publishSleepTimer(listening: Boolean) {
        repo.sleepTimer.value = sleepTimer.state
        ticks.update(listening, sleepTimer.state)
    }
    private fun updateSleepTimer(): Boolean {
        val listening = playingEpisode
        val expired = sleepTimer.update(android.os.SystemClock.elapsedRealtime(), listening)
        publishSleepTimer(listening)
        if (expired) {
            timerStoppedEpisode = player.currentMediaItem?.mediaId
            listeningGate.cancel()
            player.pause()
            if (player.playbackState != Player.STATE_ENDED) saveProgress()
        }
        return expired
    }
    override fun onCreate() {
        super.onCreate()
        HeadphoneTrace.replay(this)
        HeadphoneTrace.record(this, "service.create")
        // Headset, notification and lock-screen skips match the app's −15 / +30 buttons.
        val renderers = PodcastRenderers(this) { track, created -> repo.outputLock?.trackChanged(track, created) }
        val localPlayer = ExoPlayer.Builder(this, renderers).setSeekBackIncrementMs(15_000).setSeekForwardIncrementMs(30_000).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
            repeatMode = Player.REPEAT_MODE_OFF
        }
        repo.outputLock = PlaybackOutputLock(this, localPlayer) { repo.lockedDevice.value = it }.apply { setEnabled(repo.lockAudioOutput.value) }
        player = podcastOutputPlayer(this, localPlayer, repo)
        listeningGate = ListeningGate(this, player, serviceScope, ::promoteListening, ::finishListeningCheck, localPlayer)
        repo.playback = listeningGate
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.size() != 1 || !events.contains(Player.EVENT_VOLUME_CHANGED)) publishToBlund()
            }
        })
        serviceScope.launch { repo.listeningNotice.collect { publishToBlund() } }
        val activity = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Notification and lock screen show −15 / +30 beside Play; headset next/previous skip the same amounts.
        val buttons = listOf(
            CommandButton.Builder(CommandButton.ICON_SKIP_BACK_15).setPlayerCommand(Player.COMMAND_SEEK_BACK).setDisplayName(uiText("Back 15 seconds", "Bakåt 15 sekunder")).setSlots(CommandButton.SLOT_BACK).build(),
            CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30).setPlayerCommand(Player.COMMAND_SEEK_FORWARD).setDisplayName(uiText("Forward 30 seconds", "Framåt 30 sekunder")).setSlots(CommandButton.SLOT_FORWARD).build(),
        )
        session = MediaSession.Builder(this, SkippingPlayer(player, listeningGate) { HeadphoneTrace.state(this, it, player) })
            .setSessionActivity(activity).setMediaButtonPreferences(buttons)
            .setCallback(object : MediaSession.Callback {
                override fun onMediaButtonEvent(
                    mediaSession: MediaSession, controllerInfo: MediaSession.ControllerInfo, intent: Intent,
                ): Boolean {
                    val key = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    val ignored = key != null && listeningGate.consumeMediaButton(key)
                    HeadphoneTrace.state(this@PlaybackService,
                        "session.key code=${key?.keyCode} action=${key?.action} repeat=${key?.repeatCount} ignored=$ignored from=${controllerInfo.packageName}", player)
                    return ignored
                }

                override fun onPlaybackResumption(
                    mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
                ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                    val library = repo.library.value
                    val episode = library.episode(library.selectedEpisode)
                        ?: return Futures.immediateFailedFuture(IllegalStateException(uiText("No episode selected", "Inget avsnitt valt")))
                    player.setPlaybackSpeed(library.effective(episode.podcastId).speed)
                    return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(listOf(repo.mediaItem(episode)), 0, episode.position))
                }
            }).build()
        repo.beforeRemoveSource = { id -> withContext(Dispatchers.Main) { if (listeningGate.sourceId == id) { listeningGate.cancel(); player.pause(); player.clearMediaItems() } } }
        repo.onPreferencesChanged = { applySpeed() }
        repo.finishSleepStop = ::finishSleepStop
        repo.changeSleepTimer = { value ->
            updateSleepTimer()
            val listening = playingEpisode
            sleepTimer.set(value, android.os.SystemClock.elapsedRealtime(), listening)
            publishSleepTimer(listening)
        }
        repo.library.value.episode(repo.library.value.selectedEpisode)?.let { episode ->
            player.setMediaItem(repo.mediaItem(episode), episode.position)
            if (repo.library.value.sleepStoppedAtEnd == episode.id) {
                timerStoppedEpisode = episode.id
                completed = episode.id
            }
            applySpeed()
            // Deliberately restored paused. Prepare only upon an explicit play action.
        }
        player.addListener(object : Player.Listener {
            private var seekToEnd: String? = null
            override fun onDeviceInfoChanged(deviceInfo: androidx.media3.common.DeviceInfo) {
                listeningGate.outputChanged()
                updateSleepTimer()
            }
            private fun unreadableSource(error: PlaybackException): String? {
                val item = player.currentMediaItem ?: return null
                val file = item.localConfiguration?.uri?.takeIf { it.scheme == "file" }?.lastPathSegment ?: return null
                return file.takeIf {
                    unreadableDownload(repo.library.value.episode(item.mediaId), file,
                        player.deviceInfo.playbackType == androidx.media3.common.DeviceInfo.PLAYBACK_TYPE_REMOTE, error.errorCode) != null
                }
            }
            override fun onPlayerErrorChanged(error: PlaybackException?) {
                repo.unreadableDownload.value = error?.let(::unreadableSource)?.let { player.currentMediaItem?.mediaId }
            }
            override fun onPlayerError(error: PlaybackException) {
                HeadphoneTrace.state(this@PlaybackService, "player.error code=${error.errorCode}", player)
                // ExoPlayer retains playWhenReady on failure. Retry must pass the gate again.
                if (!listeningGate.temporaryAudio) {
                    listeningGate.finishAttempt(player.currentMediaItem?.mediaId, failedAtStart = player.currentPosition == 0L,
                        unreadableFile = unreadableSource(error))
                    player.pause()
                }
                repo.ownsAudio = false; repo.ownAudioEndedAt = android.os.SystemClock.elapsedRealtime()
                listeningGate.warningFailed()
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                HeadphoneTrace.state(this@PlaybackService, "player.transition reason=$reason", player)
                if (listeningGate.temporaryAudio) {
                    updateSleepTimer()
                    return
                }
                completed = null; timerStoppedEpisode = null
                sleepTimer.transition(mediaItem?.mediaId)
                updateSleepTimer(); applySpeed()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                HeadphoneTrace.state(this@PlaybackService, "player.playing value=$isPlaying", player)
                repo.ownsAudio = isPlaying
                if (!isPlaying) repo.ownAudioEndedAt = android.os.SystemClock.elapsedRealtime()
                updateSleepTimer()
                // onEvents resolves sleep and writes the final position and choice together.
                if (!isPlaying && player.playbackState != Player.STATE_ENDED) saveProgress()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                HeadphoneTrace.state(this@PlaybackService, "player.ready value=$playWhenReady reason=$reason", player)
                if (!playWhenReady && (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)) listeningGate.cancel()
                // Explicit resume after expiry can finish normally later; it never rearms the timer.
                if (playWhenReady) timerStoppedEpisode = null
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (oldPosition.positionMs > 0) listeningGate.finishAttempt(oldPosition.mediaItem?.mediaId)
                if (newPosition.positionMs < player.duration || newPosition.positionMs < oldPosition.positionMs) {
                    completed = null
                    timerStoppedEpisode = null
                }
                // Seeking can land at the duration without producing STATE_ENDED.
                // Handle it after this batch of events, once the player's state is settled.
                if (reason == Player.DISCONTINUITY_REASON_SEEK &&
                    oldPosition.mediaItem?.mediaId == newPosition.mediaItem?.mediaId &&
                    newPosition.positionMs > oldPosition.positionMs &&
                    player.duration > 0 && newPosition.positionMs >= player.duration) {
                    seekToEnd = newPosition.mediaItem?.mediaId
                } else if (player.playbackState != Player.STATE_ENDED) saveProgress()
            }
            override fun onEvents(player: Player, events: Player.Events) {
                val soughtToEnd = seekToEnd == player.currentMediaItem?.mediaId && seekToEnd != null &&
                    player.duration > 0 && player.currentPosition >= player.duration
                seekToEnd = null
                if (player.playbackState == Player.STATE_ENDED || soughtToEnd) {
                    if (listeningGate.temporaryAudio) {
                        if (player.playbackState == Player.STATE_ENDED) listeningGate.warningEnded()
                        return
                    }
                    val id = player.currentMediaItem?.mediaId ?: return
                    // Resolve a coincident duration/end limit BEFORE completion, cleanup or queueing.
                    // An earlier isPlaying callback may already have consumed duration expiry.
                    val durationExpired = updateSleepTimer()
                    val endLimit = sleepTimer.ended(id)
                    if (endLimit) publishSleepTimer(playingEpisode)
                    if (durationExpired || endLimit || id == timerStoppedEpisode) {
                        if (id == completed && !durationExpired && !endLimit) return
                        completed = id
                        timerStoppedEpisode = id
                        listeningGate.cancel(); player.pause(); saveProgress(sleepStop = true)
                        return
                    }
                    if (id != completed) {
                        completed = id
                        // Only real listening continues: a paused seek to the end just stops, as before.
                        val listening = player.playWhenReady
                        saveProgress()
                        val library = repo.library.value
                        // Resolve the podcast's sorted downloads before considering its ranked group.
                        val next = if (listening && library.preferences.playNext) library.nextDownloaded(id) else null
                        if (next != null) {
                            // Switch before marking played: the old file is then no longer the source when
                            // delete-finished removes it, and playback never leaves the foreground service.
                            listeningGate.loadNext(next, play = true)
                            repo.scope.launch { repo.select(next.id) }
                        } else { listeningGate.cancel(); player.pause() }
                        serviceScope.launch { withContext(Dispatchers.IO) { repo.markPlayed(id, true) } }
                    }
                }
            }
        })
        updateSleepTimer()
    }
    // Once Media3 owns the foreground notification, leave its paused session and timeout intact.
    private fun finishListeningCheck() {
        if (!isPlaybackOngoing) stopForeground(STOP_FOREGROUND_REMOVE)
    }
    private fun promoteListening(message: String): Boolean {
        if (isPlaybackOngoing) return true
        val channel = "listening-check"
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(channel, uiText("Playback notices", "Uppspelningsaviseringar"), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val play = PendingIntent.getService(this, 604, Intent(this, PlaybackService::class.java).setAction(EXPLICIT_PLAY), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, channel).setSmallIcon(R.drawable.ic_podcasts).setContentTitle("Buds")
            .setContentText(message).setStyle(NotificationCompat.BigTextStyle().bigText(message)).setContentIntent(open)
            .setSilent(true).addAction(0, uiText("Play", "Spela upp"), play).build()
        return try {
            if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(604, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(604, notification)
            true
        } catch (_: IllegalStateException) {
            repo.listeningNotice.value = uiText("Android refused background playback. Open Buds and press Play.", "Android tillät inte uppspelning i bakgrunden. Öppna Buds och tryck på Spela upp.")
            false
        } catch (_: SecurityException) {
            repo.listeningNotice.value = uiText("Android refused playback permission. Review Buds in Android app settings.", "Android nekade uppspelning. Kontrollera Buds i Androids appinställningar.")
            false
        }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        HeadphoneTrace.state(this, "service.start action=${intent?.action}", player)
        if (intent?.action == HEADPHONE_RESUME || intent?.action == EXPLICIT_PLAY) {
            if (intent.action == EXPLICIT_PLAY && listeningGate.warning.blocksPress) return START_NOT_STICKY
            if (!promoteListening(uiText("Checking saved playback", "Kontrollerar sparad uppspelning"))) { stopSelf(); return START_NOT_STICKY }
            if (player.currentMediaItem == null) { finishListeningCheck(); stopSelf(); return START_NOT_STICKY }
            if (intent.action == HEADPHONE_RESUME) {
                listeningGate.armHeadphones()
                if (!player.playWhenReady && !listeningGate.warning.speaking) finishListeningCheck()
            } else listeningGate.play()
            return START_NOT_STICKY
        }
        return super.onStartCommand(intent, flags, startId)
    }
    private fun applySpeed() { player.currentMediaItem?.mediaId?.let { id -> repo.library.value.episode(id)?.let { player.setPlaybackSpeed(repo.library.value.effective(it.podcastId).speed) } } }
    private fun saveProgress(sleepStop: Boolean = false) {
        val id = player.currentMediaItem?.mediaId ?: return
        if (id == ListeningGate.WARNING_ID || id == ListeningGate.READY_ID) return
        val position = player.currentPosition
        if (position > 0) listeningGate.finishAttempt(id)
        val duration = player.duration.takeIf { it > 0 && it != C.TIME_UNSET }
        // Preserve callback order even if a tick, stop and replay arrive in one batch.
        val previous = progressWrite
        progressWrite = repo.scope.launch {
            previous?.join()
            repo.savePosition(id, position, duration, sleepStop)
        }
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        HeadphoneTrace.replay(this)
        HeadphoneTrace.state(this, "session.connect from=${controllerInfo.packageName}", player)
        return session
    }
    override fun onTaskRemoved(rootIntent: Intent?) { if (!player.playWhenReady && !repo.hasDownloads) stopSelf() }
    override fun onDestroy() {
        HeadphoneTrace.state(this, "service.destroy", player)
        blund.close()
        saveProgress(); listeningGate.release(); repo.playback = null; repo.beforeRemoveSource = null; repo.onPreferencesChanged = null
        sleepTimer.set(SleepTimerState(), android.os.SystemClock.elapsedRealtime(), false)
        repo.changeSleepTimer = null; repo.sleepTimer.value = SleepTimerState()
        repo.finishSleepStop = null
        repo.unreadableDownload.value = null
        repo.outputLock?.release()
        repo.outputLock = null
        session?.release(); player.release(); serviceScope.cancel(); super.onDestroy()
        repo.ownsAudio = false; repo.ownAudioEndedAt = android.os.SystemClock.elapsedRealtime()
    }
    companion object {
        const val HEADPHONE_RESUME = "dev.kalle.podcasts.HEADPHONE_RESUME"
        const val EXPLICIT_PLAY = "dev.kalle.podcasts.EXPLICIT_PLAY"
    }
}

/** One episode at a time, so "next" and "previous" (headset, car, watch) mean skip forward and back. */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
private class SkippingPlayer(player: Player, private val gate: ListeningGate, private val trace: (String) -> Unit) : ForwardingPlayer(player) {
    override fun prepare() { gate.refreshDownload(); super.prepare() }
    override fun play() { trace("command.play"); gate.play() }
    override fun setPlayWhenReady(playWhenReady: Boolean) { trace("command.ready value=$playWhenReady"); if (playWhenReady) gate.play() else pause() }
    override fun pause() {
        trace("command.pause")
        // Bluetooth controllers can also send Pause directly, without a media key event.
        if (gate.warning.blocksPress) return
        gate.cancel()
        super.pause()
    }
    override fun stop() { trace("command.stop"); gate.cancel(); super.stop() }
    private val skips = intArrayOf(COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
    override fun seekToNext() = seekForward()
    override fun seekToNextMediaItem() = seekForward()
    override fun seekToPrevious() = seekBack()
    override fun seekToPreviousMediaItem() = seekBack()
    override fun isCommandAvailable(command: Int) = command in skips || super.isCommandAvailable(command)
    override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon().addAll(*skips).build()
}

internal fun Flow<Map<String, DownloadProgress>>.downloadNotifications(): Flow<String> =
    map { progress ->
        when (val count = progress.size) {
            0 -> null
            1 -> uiText("Downloading episode", "Hämtar avsnitt")
            else -> if (AppLanguage.swedish) "Hämtar $count avsnitt" else "Downloading $count episodes"
        }
    }.distinctUntilChanged().filterNotNull()

class AudioDownloadService : Service() {
    private val channel = "podcast-downloads"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var latestStartId: Int? = null
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(channel, uiText("Episode downloads", "Hämtning av avsnitt"), NotificationManager.IMPORTANCE_LOW))
        startForeground(602, notification(uiText("Downloading audio…", "Hämtar ljud…")))
        scope.launch {
            // The final transfer can belong to RefreshJob instead of this service.
            repository.downloadsRunning.collect { active -> if (!active) finishIfIdle() }
        }
        scope.launch {
            repository.downloads.downloadNotifications().collect { text ->
                getSystemService(NotificationManager::class.java).notify(602, notification(text))
            }
        }
    }
    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, channel).setSmallIcon(R.drawable.ic_podcasts).setContentTitle(getString(R.string.app_name)).setContentText(text).setOngoing(true).setContentIntent(open).setProgress(0, 0, true).build()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        intent?.getStringExtra("episode")?.let { repository.download(it) }
        finishIfIdle()
        return START_NOT_STICKY
    }
    private fun finishIfIdle() {
        val startId = latestStartId ?: return
        if (!repository.hasDownloads && stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE)
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    override fun onTimeout(startId: Int, fgsType: Int) { repository.downloads.value.keys.forEach(repository::cancelDownload); stopSelf() }
}

class RefreshJob : JobService() {
    private var work: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        work = repository.scope.launch { try { repository.refreshAll(inBackgroundJob = true) } finally { jobFinished(params, false) } }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { work?.cancel(); return true }
}
