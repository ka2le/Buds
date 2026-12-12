package dev.kalle.podcasts

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.Player

/** Small local diagnostic history. No episode titles, URLs, audio or periodic position logging. */
internal object HeadphoneTrace {
    private const val TAG = "BudsHeadphones"
    private const val PREFERENCES = "headphone_trace"
    private const val EVENTS = "events"
    private const val LIMIT = 80

    @Synchronized fun record(context: Context, event: String) {
        // Diagnostics must never interfere with a playback command, including on storage failure.
        runCatching {
            val line = "${System.currentTimeMillis()} uptime=${SystemClock.elapsedRealtime()} ${event.replace('\n', ' ').replace('\r', ' ').take(300)}"
            Log.i(TAG, line)
            val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            val history = preferences.getString(EVENTS, "").orEmpty().lineSequence().filter { it.isNotBlank() }.toList()
            preferences.edit().putString(EVENTS, (history + line).takeLast(LIMIT).joinToString("\n")).apply()
        }
    }

    fun state(context: Context, event: String, player: Player) {
        runCatching {
            record(context, "$event ready=${player.playWhenReady} playing=${player.isPlaying} state=${player.playbackState} suppression=${player.playbackSuppressionReason} output=${player.deviceInfo.playbackType} position=${player.currentPosition}")
        }
    }

    /** Reopening Buds makes retained events readable through adb logcat, including release builds. */
    @Synchronized fun replay(context: Context) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getString(EVENTS, "").orEmpty().lineSequence().filter { it.isNotBlank() }
                .forEach { Log.i(TAG, "saved $it") }
        }
    }
}
