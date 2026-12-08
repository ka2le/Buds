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
import androidx.core.app.NotificationCompat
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
import java.io.File

fun PodcastRepository.mediaItem(episode: Episode): MediaItem {
    val podcast = library.value.podcast(episode.podcastId)
    val uri = episode.localFile?.let { android.net.Uri.fromFile(File(audioDirectory, it)) } ?: android.net.Uri.parse(episode.audio)
    return MediaItem.Builder().setMediaId(episode.id).setUri(uri).setMediaMetadata(MediaMetadata.Builder().setTitle(episode.title).setArtist(podcast?.title).setAlbumTitle(podcast?.title).setArtworkUri((episode.artwork ?: podcast?.artwork)?.let(android.net.Uri::parse)).build()).build()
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
    private var timerStoppedEpisode: String? = null
    private fun updateSleepTimer(): Boolean {
        val expired = sleepTimer.update(android.os.SystemClock.elapsedRealtime(), player.isPlaying && !listeningGate.temporaryAudio)
        repo.sleepTimer.value = sleepTimer.state
        if (expired) { timerStoppedEpisode = player.currentMediaItem?.mediaId; listeningGate.cancel(); player.pause(); saveProgress() }
        return expired
    }
    override fun onCreate() {
        super.onCreate()
        // Headset, notification and lock-screen skips match the app's −15 / +30 buttons.
        val localPlayer = ExoPlayer.Builder(this).setSeekBackIncrementMs(15_000).setSeekForwardIncrementMs(30_000).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
            repeatMode = Player.REPEAT_MODE_OFF
        }
        player = podcastOutputPlayer(this, localPlayer, repo)
        listeningGate = ListeningGate(this, player, serviceScope, ::promoteListening, { stopForeground(STOP_FOREGROUND_REMOVE) }, localPlayer)
        val activity = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Notification and lock screen show −15 / +30 beside Play; headset next/previous skip the same amounts.
        val buttons = listOf(
            CommandButton.Builder(CommandButton.ICON_SKIP_BACK_15).setPlayerCommand(Player.COMMAND_SEEK_BACK).setDisplayName("Back 15 seconds").setSlots(CommandButton.SLOT_BACK).build(),
            CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30).setPlayerCommand(Player.COMMAND_SEEK_FORWARD).setDisplayName("Forward 30 seconds").setSlots(CommandButton.SLOT_FORWARD).build(),
        )
        session = MediaSession.Builder(this, SkippingPlayer(player, listeningGate))
            .setSessionActivity(activity).setMediaButtonPreferences(buttons)
            .setCallback(object : MediaSession.Callback {
                override fun onPlaybackResumption(
                    mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
                ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                    val library = repo.library.value
                    val episode = library.episode(library.selectedEpisode)
                        ?: return Futures.immediateFailedFuture(IllegalStateException("No episode selected"))
                    player.setPlaybackSpeed(library.effective(episode.podcastId).speed)
                    return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(listOf(repo.mediaItem(episode)), 0, episode.position))
                }
            }).build()
        repo.beforeRemoveSource = { id -> withContext(Dispatchers.Main) { if (listeningGate.sourceId == id) { listeningGate.cancel(); player.pause(); player.clearMediaItems() } } }
        repo.onPreferencesChanged = { applySpeed() }
        repo.changeSleepTimer = { value ->
            updateSleepTimer()
            sleepTimer.set(value, android.os.SystemClock.elapsedRealtime(), player.isPlaying)
            repo.sleepTimer.value = sleepTimer.state
        }
        repo.library.value.episode(repo.library.value.selectedEpisode)?.let { episode ->
            player.setMediaItem(repo.mediaItem(episode), episode.position)
            applySpeed()
            // Deliberately restored paused. Prepare only upon an explicit play action.
        }
        player.addListener(object : Player.Listener {
            private var seekToEnd: String? = null
            override fun onDeviceInfoChanged(deviceInfo: androidx.media3.common.DeviceInfo) { listeningGate.outputChanged() }
            override fun onPlayerError(error: PlaybackException) {
                repo.ownsAudio = false; repo.ownAudioEndedAt = android.os.SystemClock.elapsedRealtime()
                listeningGate.warningFailed()
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (listeningGate.temporaryAudio) return
                completed = null; timerStoppedEpisode = null
                sleepTimer.transition(mediaItem?.mediaId)
                updateSleepTimer(); applySpeed()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                repo.ownsAudio = isPlaying
                if (!isPlaying) repo.ownAudioEndedAt = android.os.SystemClock.elapsedRealtime()
                updateSleepTimer(); if (!isPlaying) saveProgress()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)) listeningGate.cancel()
                // Explicit resume after expiry can finish normally later; it never rearms the timer.
                if (playWhenReady) timerStoppedEpisode = null
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (newPosition.positionMs < player.duration) { completed = null; timerStoppedEpisode = null }
                saveProgress()
                // Seeking can land at the duration without producing STATE_ENDED.
                // Handle it after this batch of events, once the player's state is settled.
                if (reason == Player.DISCONTINUITY_REASON_SEEK &&
                    oldPosition.mediaItem?.mediaId == newPosition.mediaItem?.mediaId &&
                    newPosition.positionMs > oldPosition.positionMs &&
                    player.duration > 0 && newPosition.positionMs >= player.duration) {
                    seekToEnd = newPosition.mediaItem?.mediaId
                }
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
                    repo.sleepTimer.value = sleepTimer.state
                    if (durationExpired || endLimit || id == timerStoppedEpisode) {
                        completed = id
                        timerStoppedEpisode = id
                        listeningGate.cancel(); player.pause(); saveProgress()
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
                            val start = if (next.duration != null && next.position >= next.duration) 0 else next.position
                            player.setMediaItem(repo.mediaItem(next), start)
                            player.prepare(); player.play()
                            repo.scope.launch { repo.select(next.id) }
                        } else { listeningGate.cancel(); player.pause() }
                        serviceScope.launch { withContext(Dispatchers.IO) { repo.markPlayed(id, true) } }
                    }
                }
            }
        })
        serviceScope.launch { while (isActive) { delay(5000); if (player.isPlaying) saveProgress() } }
        serviceScope.launch { while (isActive) { delay(250); updateSleepTimer() } }
    }
    private fun promoteListening(message: String): Boolean {
        val channel = "listening-check"
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(channel, "Playback notices", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val play = PendingIntent.getService(this, 604, Intent(this, PlaybackService::class.java).setAction(EXPLICIT_PLAY), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, channel).setSmallIcon(R.drawable.ic_podcasts).setContentTitle("Buds")
            .setContentText(message).setStyle(NotificationCompat.BigTextStyle().bigText(message)).setContentIntent(open)
            .setSilent(true).addAction(0, "Play", play).build()
        return try {
            if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(604, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(604, notification)
            true
        } catch (_: IllegalStateException) {
            repo.listeningNotice.value = "Android refused background playback. Open Buds and press Play."
            false
        } catch (_: SecurityException) {
            repo.listeningNotice.value = "Android refused playback permission. Review Buds in Android app settings."
            false
        }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == HEADPHONE_RESUME || intent?.action == EXPLICIT_PLAY) {
            if (!promoteListening("Checking saved playback")) { stopSelf(); return START_NOT_STICKY }
            if (player.currentMediaItem == null) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
            if (intent.action == HEADPHONE_RESUME) listeningGate.armHeadphones() else listeningGate.play()
            return START_NOT_STICKY
        }
        return super.onStartCommand(intent, flags, startId)
    }
    private fun applySpeed() { player.currentMediaItem?.mediaId?.let { id -> repo.library.value.episode(id)?.let { player.setPlaybackSpeed(repo.library.value.effective(it.podcastId).speed) } } }
    private fun saveProgress() {
        val id = player.currentMediaItem?.mediaId ?: return
        if (id == ListeningGate.WARNING_ID || id == ListeningGate.READY_ID) return
        val position = player.currentPosition
        val duration = player.duration.takeIf { it > 0 && it != C.TIME_UNSET }
        repo.scope.launch { repo.savePosition(id, position, duration) }
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session
    override fun onTaskRemoved(rootIntent: Intent?) { if (!player.playWhenReady && !repo.hasDownloads) stopSelf() }
    override fun onDestroy() {
        saveProgress(); listeningGate.release(); repo.beforeRemoveSource = null; repo.onPreferencesChanged = null
        sleepTimer.set(SleepTimerState(), android.os.SystemClock.elapsedRealtime(), false)
        repo.changeSleepTimer = null; repo.sleepTimer.value = SleepTimerState()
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
private class SkippingPlayer(player: Player, private val gate: ListeningGate) : ForwardingPlayer(player) {
    override fun play() = gate.play()
    override fun setPlayWhenReady(playWhenReady: Boolean) { if (playWhenReady) gate.play() else pause() }
    override fun pause() { gate.cancel(); super.pause() }
    override fun stop() { gate.cancel(); super.stop() }
    private val skips = intArrayOf(COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
    override fun seekToNext() = seekForward()
    override fun seekToNextMediaItem() = seekForward()
    override fun seekToPrevious() = seekBack()
    override fun seekToPreviousMediaItem() = seekBack()
    override fun isCommandAvailable(command: Int) = command in skips || super.isCommandAvailable(command)
    override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon().addAll(*skips).build()
}

class AudioDownloadService : Service() {
    private val channel = "podcast-downloads"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(channel, "Episode downloads", NotificationManager.IMPORTANCE_LOW))
        startForeground(602, notification("Downloading audio…"))
        scope.launch {
            repository.downloads.collect { progress ->
                if (progress.isNotEmpty()) getSystemService(NotificationManager::class.java).notify(602, notification(if (progress.size == 1) "Downloading episode" else "Downloading ${progress.size} episodes"))
            }
        }
    }
    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, channel).setSmallIcon(R.drawable.ic_podcasts).setContentTitle(getString(R.string.app_name)).setContentText(text).setOngoing(true).setContentIntent(open).setProgress(0, 0, true).build()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("episode")
        if (id != null) repository.download(id) { scope.launch { if (!repository.hasDownloads) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() } } }
        else if (!repository.hasDownloads) stopSelf()
        return START_NOT_STICKY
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
