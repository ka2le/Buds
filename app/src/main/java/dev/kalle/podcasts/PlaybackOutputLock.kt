package dev.kalle.podcasts

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.*

internal fun shouldLockOutput(enabled: Boolean, playRequested: Boolean, state: Int, id: String?) =
    enabled && playRequested && state != Player.STATE_IDLE && state != Player.STATE_ENDED &&
        id != null && id != ListeningGate.READY_ID && id != ListeningGate.WARNING_ID

internal enum class RouteAction { CAPTURE, KEEP, RETRY, PAUSE }

internal fun routeAction(original: Int?, outputs: List<Int>, expired: Boolean): RouteAction = when {
    outputs.size == 1 && original == null -> RouteAction.CAPTURE
    outputs.singleOrNull() == original && original != null -> RouteAction.KEEP
    expired -> RouteAction.PAUSE
    else -> RouteAction.RETRY
}

// Observe the exact AudioTrack created by Media3, including replacements after seeks.
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
internal class PodcastRenderers(context: Context, private val changed: (AudioTrack, Boolean) -> Unit) :
    DefaultRenderersFactory(context) {
    private val main = Handler(Looper.getMainLooper())

    override fun buildAudioSink(context: Context, floats: Boolean, params: Boolean): AudioSink {
        val provider = object : ForwardingAudioOutputProvider(AudioTrackAudioOutputProvider.Builder(context).build()) {
            override fun getAudioOutput(config: AudioOutputProvider.OutputConfig): AudioOutput {
                val output = super.getAudioOutput(config) as AudioTrackAudioOutput
                val track = output.audioTrack
                main.post { changed(track, true) }
                return object : ForwardingAudioOutput(output) {
                    override fun release() {
                        main.post { changed(track, false) }
                        super.release()
                    }
                }
            }
        }
        return DefaultAudioSink.Builder(context).setEnableFloatOutput(floats)
            .setEnableAudioOutputPlaybackParameters(params).setAudioOutputProvider(provider).build()
    }
}

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
internal class PlaybackOutputLock(context: Context, private val player: ExoPlayer, private val publish: (AudioDeviceInfo?) -> Unit) : Player.Listener {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    private var original: AudioDeviceInfo? = null
        set(value) {
            field = value
            publish(value)
        }
    private var enabled = false
    private var active = false
    private var checking = false
    private var savedVolume: Float? = null
    private var manualTarget: ((AudioDeviceInfo) -> Boolean)? = null
    private val routing = AudioRouting.OnRoutingChangedListener { if (it === track) verify() }
    private val deadline = Runnable { verify(expired = true) }
    private val startup = Runnable { verify() }
    private val afterEnd = Runnable { update() }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            if (active && manualTarget == null && added.any { it.isSink }) {
                original?.let(player::setPreferredAudioDevice)
                verify()
            }
        }

        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (active && manualTarget == null && removed.any { it.id == original?.id }) player.pause()
        }
    }

    init { player.addListener(this) }

    fun setEnabled(value: Boolean) {
        enabled = value
        update()
    }

    fun trackChanged(value: AudioTrack, created: Boolean) {
        if (!created && value !== track) return
        if (active) track?.removeOnRoutingChangedListener(routing)
        track = value.takeIf { created }
        if (active) {
            track?.addOnRoutingChangedListener(routing, main)
            verify()
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) {
            // The service may replace an ended episode in this same batch of events.
            main.removeCallbacks(afterEnd)
            if (player.playbackState == Player.STATE_ENDED && player.playWhenReady) main.post(afterEnd)
            else update()
        }
    }

    private fun update() {
        val id = player.currentMediaItem?.mediaId
        val listen = shouldLockOutput(enabled, player.playWhenReady, player.playbackState, id)
        if (listen != active) {
            active = listen
            if (active) {
                audio.registerAudioDeviceCallback(devices, main)
                track?.addOnRoutingChangedListener(routing, main)
            } else {
                audio.unregisterAudioDeviceCallback(devices)
                track?.removeOnRoutingChangedListener(routing)
                manualTarget = null
                original = null
                player.setPreferredAudioDevice(null)
                finishCheck()
                return
            }
        }
        verify()
    }

    // Only the in-app picker can authorize a different destination.
    fun select(target: (AudioDeviceInfo) -> Boolean) {
        if (!active) return
        manualTarget = target
        player.setPreferredAudioDevice(null)
        finishCheck()
        verify()
    }

    fun cancelSelection() {
        if (manualTarget == null) return
        manualTarget = null
        original?.let(player::setPreferredAudioDevice)
        cancelTimers()
        verify()
    }

    private fun verify(expired: Boolean = false) {
        if (!active) return
        if (!player.isPlaying) {
            cancelTimers()
            return
        }
        val outputs = track?.let {
            if (Build.VERSION.SDK_INT >= 36) it.routedDevices else listOfNotNull(it.routedDevice)
        }.orEmpty()
        val target = manualTarget
        val selected = outputs.singleOrNull()
        if (target != null && selected != null && selected.id != original?.id && target(selected)) {
            manualTarget = null
            original = null
        } else if (target != null && expired) {
            manualTarget = null
            original?.let(player::setPreferredAudioDevice)
        }
        val action = if (manualTarget != null) RouteAction.RETRY
            else routeAction(original?.id, outputs.map { it.id }, expired)
        when (action) {
            RouteAction.CAPTURE -> {
                original = outputs.single()
                player.setPreferredAudioDevice(original)
                finishCheck()
            }
            RouteAction.KEEP -> finishCheck()
            RouteAction.PAUSE -> player.pause()
            RouteAction.RETRY -> {
                if (savedVolume == null && (outputs.size > 1 || (original != null && selected?.id != original?.id))) {
                    savedVolume = player.volume
                    player.volume = 0f
                }
                if (!checking) {
                    checking = true
                    if (manualTarget == null) original?.let(player::setPreferredAudioDevice)
                    main.postDelayed(deadline, when {
                        manualTarget != null -> 3000L
                        original == null -> 1500L
                        else -> 350L
                    })
                    main.postDelayed(startup, 100)
                }
            }
        }
    }

    private fun cancelTimers() {
        main.removeCallbacks(deadline)
        main.removeCallbacks(startup)
        checking = false
    }

    /** Never unmute an output while the route guard is checking it. */
    fun setSleepGain(gain: Float) {
        if (savedVolume != null) savedVolume = gain else player.volume = gain
    }

    private fun finishCheck() {
        cancelTimers()
        savedVolume?.let { player.volume = it }
        savedVolume = null
    }

    fun release() {
        main.removeCallbacks(afterEnd)
        player.removeListener(this)
        setEnabled(false)
        track = null
    }
}
