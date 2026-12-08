package dev.kalle.podcasts

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

/** Opt-in standby silently readies headphone Play, without polling or keeping the CPU awake. */
class HeadphoneStandbyService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val audio get() = getSystemService(AudioManager::class.java)
    private var known = emptySet<Int>()
    private var registered = false
    private var otherMediaWasActive = false
    private var controller: MediaController? = null
    private var connection: ListenableFuture<MediaController>? = null
    private var closing = false
    private var attempts = 0
    private var generation = 0
    private fun connectPlayer() {
        if (closing || connection != null) return
        val token = ++generation
        attempts++
        val pending = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java)))
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    if (!closing && token == generation) {
                        this@HeadphoneStandbyService.controller = null
                        connection?.let(MediaController::releaseFuture); connection = null
                        handler.postDelayed({ connectPlayer() }, 1500)
                    }
                }
            }).buildAsync()
        connection = pending
        pending.addListener({
            if (!closing && token == generation) {
                runCatching { pending.get() }.onSuccess { controller = it; attempts = 0 }.onFailure {
                    connection = null
                    if (attempts < 4) handler.postDelayed({ connectPlayer() }, 1500)
                    else repository.headphoneResumeError.value = "Could not keep headphone controls ready. Retry in Buds settings."
                }
            }
        }, ContextCompat.getMainExecutor(this))
    }
    private val recognizeOtherMedia = Runnable {
        if (audio.isMusicActive && !repository.ownsAudio) otherMediaWasActive = true
    }
    private val resume = Runnable {
        if (repository.headphoneResumeEnabled.value && headphones().isNotEmpty() &&
            !audio.isMusicActive && audio.mode == AudioManager.MODE_NORMAL) {
            try {
                startForegroundService(Intent(this, PlaybackService::class.java).setAction(PlaybackService.HEADPHONE_RESUME))
            } catch (_: IllegalStateException) {
                repository.headphoneResumeError.value = "Android refused headphone playback. Open Buds and press Play."
            } catch (_: SecurityException) {
                repository.headphoneResumeError.value = "Android refused headphone playback. Review Buds in Android app settings."
            }
        }
    }
    private fun headphones() = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { isHeadphone(it.type) }.map { it.id }.toSet()
    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            val current = headphones()
            if ((current - known).isNotEmpty()) { handler.removeCallbacks(resume); handler.postDelayed(resume, 1000) }
            known = current
        }
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            known = headphones()
            if (known.isEmpty()) handler.removeCallbacks(resume)
        }
    }
    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
            val ownRecent = repository.ownsAudio || SystemClock.elapsedRealtime() - repository.ownAudioEndedAt < 1000
            val active = audio.isMusicActive
            if (active) {
                handler.removeCallbacks(resume)
                otherMediaWasActive = !ownRecent
                if (ownRecent && !repository.ownsAudio) handler.postDelayed(recognizeOtherMedia, 1100)
            } else if (otherMediaWasActive) {
                otherMediaWasActive = false
                // Let the old player finish releasing its session and route before registering ours.
                handler.removeCallbacks(resume); handler.postDelayed(resume, 1000)
            }
            if (!active) handler.removeCallbacks(recognizeOtherMedia)
        }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { repository.setHeadphoneResume(false); stopSelf(); return START_NOT_STICKY }
        if (!repository.headphoneResumeEnabled.value) { stopSelf(); return START_NOT_STICKY }
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Headphone standby", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, Intent(this, HeadphoneStandbyService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_podcasts)
            .setContentTitle("Ready for headphone Play").setContentText("Buds stays paused until you press Play")
            .setContentIntent(open).setOngoing(true).setSilent(true).addAction(0, "Turn off", stop).build()
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(603, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(603, notification)
        } catch (_: IllegalStateException) { repository.headphoneResumeError.value = "Android refused headphone standby. Retry in Buds settings."; stopSelf(); return START_NOT_STICKY }
        catch (_: SecurityException) { repository.headphoneResumeError.value = "Android refused headphone standby. Review Buds in Android app settings."; stopSelf(); return START_NOT_STICKY }
        repository.headphoneResumeError.value = null
        attempts = 0; connectPlayer()
        if (!registered) {
            // Existing outputs at startup are a baseline, never a new connection.
            known = headphones(); otherMediaWasActive = audio.isMusicActive && !repository.ownsAudio
            audio.registerAudioDeviceCallback(callback, handler)
            audio.registerAudioPlaybackCallback(playbackCallback, handler); registered = true
            // Recover the last-media target after enabling standby or restarting its process.
            if (known.isNotEmpty()) handler.postDelayed(resume, 1000)
        }
        return START_STICKY
    }
    override fun onBind(intent: Intent?) = null
    override fun onDestroy() {
        closing = true; ++generation
        controller = null; connection?.let(MediaController::releaseFuture); connection = null
        handler.removeCallbacksAndMessages(null)
        if (registered) { audio.unregisterAudioDeviceCallback(callback); audio.unregisterAudioPlaybackCallback(playbackCallback) }
        super.onDestroy()
    }
    companion object {
        const val CHANNEL = "headphone-standby"
        const val STOP = "dev.kalle.podcasts.STOP_HEADPHONE_STANDBY"
        fun isHeadphone(type: Int) = type == AudioDeviceInfo.TYPE_WIRED_HEADSET || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            (Build.VERSION.SDK_INT >= 31 && type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        fun reconcile(context: Context) {
            if (!context.repository.headphoneResumeEnabled.value) { context.stopService(Intent(context, HeadphoneStandbyService::class.java)); return }
            try { context.startForegroundService(Intent(context, HeadphoneStandbyService::class.java)) }
            catch (_: IllegalStateException) { context.repository.headphoneResumeError.value = "Android refused headphone standby. Retry in Buds settings." }
            catch (_: SecurityException) { context.repository.headphoneResumeError.value = "Android refused headphone standby. Review Buds in Android app settings." }
        }
    }
}

class HeadphoneRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED)
            HeadphoneStandbyService.reconcile(context)
    }
}
