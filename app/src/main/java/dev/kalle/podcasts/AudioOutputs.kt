@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.podcasts

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val OutputPermissions = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

internal enum class AudioOutputGroup { PHONE, CONNECTED, CAST }
internal data class AudioOutputChoice(val id: String, val name: String, val selected: Boolean, val group: AudioOutputGroup = AudioOutputGroup.CONNECTED, val bluetooth: Boolean = true)
internal data class AudioOutputLevel(val value: Int, val maximum: Int, val key: String)

/** One chooser, anchored to the beans. Android's Bluetooth page is the only settings handoff. */
@Composable fun AudioOutputMenu(expanded: Boolean, dismiss: () -> Unit) {
    if (Build.VERSION.SDK_INT < 31) return
    val context = LocalContext.current
    DropdownMenu(expanded, dismiss, modifier = Modifier.widthIn(max = 300.dp), shape = PodMedium, containerColor = Raised) {
        AudioOutputChoices(context, dismiss)
    }
}

@Composable internal fun ColumnScope.AudioOutputContent(
    choices: List<AudioOutputChoice>, pending: String?, level: AudioOutputLevel?,
    bluetooth: () -> Unit, select: (String) -> Unit, volume: (Int) -> Unit,
    castMessage: String = uiText("No Cast devices found", "Inga Cast-enheter hittades"), error: String? = null,
    permission: (@Composable ColumnScope.() -> Unit)? = null,
) {
    DropdownMenuItem(text = { Text("Bluetooth", color = Ink, fontSize = 16.sp) }, onClick = bluetooth,
        leadingIcon = { Icon(Icons.Outlined.Bluetooth, null, tint = Muted, modifier = Modifier.size(22.dp)) },
        modifier = Modifier.heightIn(min = 50.dp))
    OutputDivider()
    Column(Modifier.selectableGroup()) {
        val phone = choices.filter { it.group == AudioOutputGroup.PHONE }
        if (phone.isEmpty()) OutputMessage(uiText("Phone speaker unavailable", "Telefonens högtalare är inte tillgänglig"))
        AudioOutputRows(phone, pending, select, level, volume)
        OutputDivider()
        val connected = choices.filter { it.group == AudioOutputGroup.CONNECTED }
        if (permission != null) permission()
        else if (connected.isEmpty()) OutputMessage(uiText("No connected Bluetooth devices", "Inga Bluetooth-enheter är anslutna"))
        AudioOutputRows(connected, pending, select, level, volume)
        OutputDivider()
        val casts = choices.filter { it.group == AudioOutputGroup.CAST }
        if (casts.isEmpty()) OutputMessage(castMessage)
        AudioOutputRows(casts, pending, select, level, volume)
    }
    error?.let { message ->
        Text(message, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = Danger, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

@Composable private fun OutputDivider() = HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = Hairline)
@Composable private fun OutputMessage(text: String) = Text(text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = Muted, fontSize = 14.sp, lineHeight = 20.sp)

@Composable internal fun ColumnScope.AudioOutputRows(choices: List<AudioOutputChoice>, pending: String?, select: (String) -> Unit,
    level: AudioOutputLevel? = null, volume: (Int) -> Unit = {}) {
    choices.forEach { choice ->
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .selectable(selected = choice.selected, enabled = pending == null, role = Role.RadioButton, onClick = { select(choice.id) })
            .semantics {
                if (pending != null) stateDescription = if (pending == choice.id) uiText("Connecting", "Ansluter") else uiText("Waiting for output change", "Väntar på byte av ljudutgång")
                if (pending == choice.id) liveRegion = LiveRegionMode.Polite
            }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(when (choice.group) { AudioOutputGroup.PHONE -> Icons.Outlined.Smartphone; AudioOutputGroup.CONNECTED -> if (choice.bluetooth) Icons.Outlined.Bluetooth else Icons.Outlined.Speaker; AudioOutputGroup.CAST -> Icons.Outlined.Cast },
                null, tint = Muted, modifier = Modifier.padding(end = 12.dp).size(22.dp))
            Text(choice.name, Modifier.weight(1f).padding(end = 12.dp), color = Ink, fontSize = 16.sp,
                lineHeight = 22.sp, fontWeight = if (choice.selected) FontWeight.SemiBold else FontWeight.Normal)
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                when { pending == choice.id -> CircularProgressIndicator(Modifier.size(18.dp), color = TimeBlue, strokeWidth = 2.dp)
                    choice.selected -> Glyph(Mark.Check, Orange, Modifier.size(22.dp)) }
            }
        }
        if (choice.selected && level != null && level.maximum > 0) AudioOutputVolume(level.value, level.maximum, level.key, volume, choice.name)
    }
}

@RequiresApi(31)
@Composable private fun ColumnScope.AudioOutputChoices(context: Context, dismiss: () -> Unit) {
    fun allowed() = OutputPermissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    var permission by remember { mutableStateOf(allowed()) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { requested = true; permission = allowed() }
    val canAskAgain = !requested || context.activity()?.let { activity -> OutputPermissions.any { activity.shouldShowRequestPermissionRationale(it) } } == true
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) permission = allowed() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val outputs = remember(context, permission) { OutputDevices(context) }
    LaunchedEffect(outputs) { context.repository.lockedDevice.collect { outputs.refresh() } }
    DisposableEffect(outputs, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> when (event) {
            Lifecycle.Event.ON_START -> outputs.start()
            Lifecycle.Event.ON_STOP -> outputs.stop()
            Lifecycle.Event.ON_RESUME -> outputs.refresh()
            else -> Unit
        } }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) outputs.start()
        onDispose { lifecycle.removeObserver(observer); outputs.stop() }
    }
    val pending = outputs.pending
    LaunchedEffect(outputs, pending) { if (pending != null) { delay(15_000); outputs.timedOut(pending) } }
    AudioOutputContent(outputs.choices, pending, outputs.level,
        bluetooth = {
            if (openBluetoothSettings(context)) dismiss()
            else outputs.error = uiText("Bluetooth settings could not open. Try again.", "Det gick inte att öppna Bluetooth-inställningarna. Försök igen.")
        }, select = outputs::select, volume = outputs::changeVolume, castMessage = outputs.castMessage, error = outputs.error,
        permission = if (permission) null else {
            {
                OutputMessage(uiText("Allow nearby devices to choose connected headphones.", "Tillåt enheter i närheten för att välja anslutna hörlurar."))
                MenuItem(if (canAskAgain) uiText("Allow nearby devices", "Tillåt enheter i närheten") else uiText("Nearby device permission", "Behörighet för enheter i närheten")) {
                    if (canAskAgain) launcher.launch(OutputPermissions)
                    else {
                        dismiss()
                        context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                    }
                }
            }
        })
}

@Composable internal fun AudioOutputVolume(volume: Int, maximum: Int, routeKey: String, change: (Int) -> Unit, name: String = uiText("Audio output", "Ljudutgång")) {
    var preview by remember(routeKey) { mutableStateOf<Float?>(null) }
    val colors = SliderDefaults.colors(thumbColor = Ink, activeTrackColor = Orange, inactiveTrackColor = Hairline,
        activeTickColor = Orange, inactiveTickColor = Hairline)
    Slider(value = preview ?: volume.toFloat().coerceIn(0f, maximum.toFloat()), onValueChange = { preview = it }, valueRange = 0f..maximum.toFloat(),
        steps = (maximum - 1).coerceAtLeast(0),
        onValueChangeFinished = { preview?.let { change(it.roundToInt()) }; preview = null },
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 4.dp).heightIn(min = 48.dp)
            .semantics { contentDescription = (if (AppLanguage.swedish) "Volym för $name" else "$name volume") }, colors = colors,
        thumb = { Box(Modifier.size(width = 6.dp, height = 26.dp).background(Ink, RoundedCornerShape(3.dp))) },
        track = { SliderDefaults.Track(it, Modifier.height(5.dp), colors = colors, thumbTrackGapSize = 0.dp, drawStopIndicator = {}) })
}
