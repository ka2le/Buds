package dev.kalle.podcasts

import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import androidx.media3.session.MediaButtonReceiver

/** Restore playback from wired as well as Bluetooth headphone buttons. */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
class HeadphoneButtonReceiver : MediaButtonReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        val event = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        HeadphoneTrace.record(context, "receiver key=${event?.keyCode} action=${event?.action} repeat=${event?.repeatCount}")
        // Media3 1.8.1 handles headset-hook taps through an active framework session, but its
        // service-start path only handles PLAY_PAUSE. Preserve timing, repeats and key action.
        val normalized = if (event?.keyCode == KeyEvent.KEYCODE_HEADSETHOOK) {
            Intent(intent).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(
                event.downTime, event.eventTime, event.action, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                event.repeatCount, event.metaState, event.deviceId, event.scanCode, event.flags, event.source,
            ))
        } else intent
        super.onReceive(context, normalized)
    }
}
