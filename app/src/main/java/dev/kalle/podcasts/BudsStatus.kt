@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.podcasts

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** Headphone connection and whether a real episode is playing, provided once by [PodcastsApp]. */
data class AudioStatus(val headphones: Boolean = false, val playing: Boolean = false)
val LocalAudioStatus = staticCompositionLocalOf { AudioStatus() }

/** The bean status as it sits in every top bar, right after the leading control. */
@Composable fun Buds(modifier: Modifier = Modifier) {
    val status = LocalAudioStatus.current
    val context = LocalContext.current
    var outputs by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        BudsStatus(status.headphones, status.playing) {
            if (Build.VERSION.SDK_INT >= 31) outputs = !outputs else openBluetoothSettings(context)
        }
        AudioOutputMenu(outputs) { outputs = false }
    }
}

/** True while wired, USB or Bluetooth headphones are an audio output. Follows route changes, no polling. */
@Composable fun rememberHeadphonesConnected(): Boolean {
    val context = LocalContext.current
    val audio = remember(context) { context.getSystemService(AudioManager::class.java) }
    fun current() = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { HeadphoneStandbyService.isHeadphone(it.type) }
    var connected by remember(audio) { mutableStateOf(current()) }
    DisposableEffect(audio) {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) { connected = current() }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) { connected = current() }
        }
        audio.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        connected = current()
        onDispose { audio.unregisterAudioDeviceCallback(callback) }
    }
    return connected
}

internal fun openBluetoothSettings(context: Context): Boolean = runCatching {
    context.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}.isSuccess

/**
 * The launcher icon's two beans as a headphone status in the top bar. Faded: no headphones.
 * Orange: headphones connected, beans only. While Buds plays into them, sound ripples out of both beans.
 */
@Composable fun BudsStatus(connected: Boolean, playing: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val flowing = connected && playing
    val color by animateColorAsState(if (connected) Orange else Muted.copy(alpha = .4f), tween(350), label = "buds")
    val flow by animateFloatAsState(if (flowing) 1f else 0f, tween(400), label = "flow")
    val label = uiText("Choose audio output", "Välj ljudutgång")
    val state = when { flowing -> uiText("Playing through headphones", "Spelar upp i hörlurar"); connected -> uiText("Connected", "Ansluten"); else -> uiText("Not connected", "Inte ansluten") }
    @Suppress("DEPRECATION")
    TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(), tooltip = { PlainTooltip(containerColor = Raised, contentColor = Ink, shape = PodSmall) { Text(uiText("Audio output", "Ljudutgång"), fontSize = 14.sp) } }, state = rememberTooltipState()) {
        Box(modifier.size(width = 52.dp, height = 48.dp).clip(PodSmall)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label; stateDescription = state }, contentAlignment = Alignment.Center) {
            // Only run the ripple clock while it is visible.
            val phase = if (flow > 0f) {
                val transition = rememberInfiniteTransition(label = "ripple")
                transition.animateFloat(0f, 1f, infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "phase").value
            } else 0f
            Canvas(Modifier.size(width = 38.dp, height = 30.dp)) { drawBuds(color, flow, phase) }
        }
    }
}

/**
 * Same geometry as [BeanMark] (512-unit launcher art), cropped to the beans so they fill the space.
 * Silent beans unless [flow] is up: then ripples travel slowly out of each bean.
 */
private fun DrawScope.drawBuds(color: Color, flow: Float, phase: Float) {
    // The beans span x 36..476, y 93..419 of the 512 art; centre that box.
    val u = min(size.width / 450f, size.height / 336f)
    fun p(x: Float, y: Float) = Offset(size.width / 2f + (x - 256f) * u, size.height / 2f + (y - 256f) * u)
    bean(p(116f, 214f), 196 * 1.24f * u, -80f, color)
    bean(p(396f, 298f), 196 * 1.24f * u, 80f, color)
    // Heavier than the launcher's 14 units so the arcs survive at top-bar size.
    val stroke = Stroke(24f * u, cap = StrokeCap.Round)
    fun arc(cx: Float, cy: Float, r: Float, start: Float, alpha: Float) {
        if (alpha <= .01f) return
        val c = p(cx, cy)
        drawArc(color.copy(alpha = color.alpha * alpha), start, 68f, false, Offset(c.x - r * u, c.y - r * u), Size(2 * r * u, 2 * r * u), style = stroke)
    }
    if (flow <= 0f) return
    // Two ripples per bean, each growing outward and fading at both ends; the second bean
    // answers half a beat later, like the two talking.
    for (i in 0..1) {
        fun ripple(offset: Float, cx: Float, cy: Float, start: Float) {
            val t = ((phase + i / 2f + offset) % 1f)
            arc(cx, cy, 20f + t * 56f, start, flow * sin(PI.toFloat() * t))
        }
        ripple(0f, 186f, 219.6f, -34f)
        ripple(1f / 4f, 326f, 315.6f, 146f)
    }
}
