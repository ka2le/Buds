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
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.*
import java.io.File

fun PodcastRepository.mediaItem(episode: Episode): MediaItem {
    val podcast = library.value.podcast(episode.podcastId)
    val uri = episode.localFile?.let { android.net.Uri.fromFile(File(audioDirectory, it)) } ?: android.net.Uri.parse(episode.audio)
    return MediaItem.Builder().setMediaId(episode.id).setUri(uri).setMediaMetadata(MediaMetadata.Builder().setTitle(episode.title).setArtist(podcast?.title).setAlbumTitle(podcast?.title).setArtworkUri((episode.artwork ?: podcast?.artwork)?.let(android.net.Uri::parse)).build()).build()
}

class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val repo get() = repository
    private var completed: String? = null
    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
            repeatMode = Player.REPEAT_MODE_OFF
        }
        val activity = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(activity).build()
        repo.beforeRemoveSource = { id -> withContext(Dispatchers.Main) { if (player.currentMediaItem?.mediaId == id) { player.pause(); player.clearMediaItems() } } }
        repo.onPreferencesChanged = { applySpeed() }
        repo.library.value.episode(repo.library.value.selectedEpisode)?.let { episode ->
            player.setMediaItem(repo.mediaItem(episode), episode.position)
            applySpeed()
            // Deliberately restored paused. Prepare only upon an explicit play action.
        }
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { completed = null; applySpeed() }
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (!isPlaying) saveProgress() }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) { saveProgress() }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    val id = player.currentMediaItem?.mediaId ?: return
                    if (id != completed) {
                        completed = id; player.pause(); saveProgress()
                        serviceScope.launch { withContext(Dispatchers.IO) { repo.markPlayed(id, true) } }
                    }
                }
            }
        })
        serviceScope.launch { while (isActive) { delay(5000); if (player.isPlaying) saveProgress() } }
    }
    private fun applySpeed() { player.currentMediaItem?.mediaId?.let { id -> repo.library.value.episode(id)?.let { player.setPlaybackSpeed(repo.library.value.effective(it.podcastId).speed) } } }
    private fun saveProgress() {
        val id = player.currentMediaItem?.mediaId ?: return
        val position = player.currentPosition
        val duration = player.duration.takeIf { it > 0 && it != C.TIME_UNSET }
        repo.scope.launch { repo.savePosition(id, position, duration) }
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session
    override fun onTaskRemoved(rootIntent: Intent?) { if (!player.playWhenReady && !repo.hasDownloads) stopSelf() }
    override fun onDestroy() {
        saveProgress(); repo.beforeRemoveSource = null; repo.onPreferencesChanged = null
        session?.release(); player.release(); serviceScope.cancel(); super.onDestroy()
    }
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
        return NotificationCompat.Builder(this, channel).setSmallIcon(R.drawable.ic_podcasts).setContentTitle("Podcasts").setContentText(text).setOngoing(true).setContentIntent(open).setProgress(0, 0, true).build()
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
