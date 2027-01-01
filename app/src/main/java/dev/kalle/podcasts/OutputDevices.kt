package dev.kalle.podcasts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.MediaRoute2Info
import android.media.MediaRouter2
import android.media.RouteDiscoveryPreference
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.Cast
import com.google.android.gms.cast.framework.CastSession
import kotlin.math.roundToInt

/** Local routes and Cast share presentation, but keep their actual connection/playback contracts. */
@RequiresApi(31)
internal class OutputDevices(private val context: Context) {
    private val router = MediaRouter2.getInstance(context)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val casts = castContextOrNull(context)
    private val castRouter = casts?.let { MediaRouter.getInstance(context) }
    private var routes = emptyList<MediaRoute2Info>()
    private var castRoutes = emptyList<MediaRouter.RouteInfo>()
    private var volumeSession: CastSession? = null
    private var started = false
    var choices by mutableStateOf(emptyList<AudioOutputChoice>())
        private set
    var pending by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
    var level by mutableStateOf<AudioOutputLevel?>(null)
        private set
    val castMessage get() = if (casts == null) uiText("Cast is unavailable on this device", "Cast är inte tillgängligt på den här enheten") else uiText("No Cast devices found", "Inga Cast-enheter hittades")

    private val volumeReceiver = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = refresh() }
    private val castVolume = object : Cast.Listener() { override fun onVolumeChanged() = refresh() }
    @Suppress("OVERRIDE_DEPRECATION")
    private val routeCallback = object : MediaRouter2.RouteCallback() {
        override fun onRoutesAdded(routes: List<MediaRoute2Info>) = refresh()
        override fun onRoutesRemoved(routes: List<MediaRoute2Info>) = refresh()
        override fun onRoutesChanged(routes: List<MediaRoute2Info>) = refresh()
    }
    private val controllerCallback = object : MediaRouter2.ControllerCallback() {
        override fun onControllerUpdated(controller: MediaRouter2.RoutingController) = refresh()
    }
    private val transferCallback = object : MediaRouter2.TransferCallback() {
        override fun onTransfer(oldController: MediaRouter2.RoutingController, newController: MediaRouter2.RoutingController) { error = null; refresh() }
        override fun onTransferFailure(route: MediaRoute2Info) {
            if (pending == "local:${route.id}") fail((if (AppLanguage.swedish) "Det gick inte att byta till ${route.name}. Tryck på enheten för att försöka igen." else "Could not switch to ${route.name}. Tap the device to retry."))
            refresh()
        }
    }
    private val castCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteSelected(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteUnselected(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteVolumeChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
    }
    private val sessionCallback = object : CastSessionEvents() {
        override fun onSessionStarted(session: CastSession, sessionId: String) { error = null; observeCastVolume(); refresh() }
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) { error = null; observeCastVolume(); refresh() }
        override fun onSessionEnded(session: CastSession, error: Int) { observeCastVolume(); refresh() }
        override fun onSessionStartFailed(session: CastSession, error: Int) { fail(uiText("Could not connect to that Cast device. Tap it to retry.", "Det gick inte att ansluta till Cast-enheten. Tryck på den för att försöka igen.")); refresh() }
        override fun onSessionResumeFailed(session: CastSession, error: Int) { fail(uiText("The Cast connection was lost. Choose an output to reconnect.", "Anslutningen till Cast bröts. Välj en ljudutgång för att ansluta igen.")); refresh() }
        override fun onSessionSuspended(session: CastSession, reason: Int) = refresh()
    }

    fun start() {
        if (started) return
        started = true
        try {
            val executor = ContextCompat.getMainExecutor(context)
            router.registerRouteCallback(executor, routeCallback, RouteDiscoveryPreference.Builder(listOf(MediaRoute2Info.FEATURE_LIVE_AUDIO), true).build())
            router.registerControllerCallback(executor, controllerCallback)
            router.registerTransferCallback(executor, transferCallback)
            ContextCompat.registerReceiver(context, volumeReceiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), ContextCompat.RECEIVER_NOT_EXPORTED)
            casts?.let {
                it.mergedSelector?.let { selector -> castRouter?.addCallback(selector, castCallback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY) }
                it.sessionManager.addSessionManagerListener(sessionCallback, CastSession::class.java)
                observeCastVolume()
            }
            refresh()
        } catch (_: RuntimeException) { error = uiText("Audio outputs could not load. Close and reopen this menu to retry.", "Det gick inte att läsa in ljudutgångarna. Stäng och öppna menyn igen.") }
    }

    fun stop() {
        if (!started) return
        started = false
        router.unregisterRouteCallback(routeCallback)
        router.unregisterControllerCallback(controllerCallback)
        router.unregisterTransferCallback(transferCallback)
        runCatching { context.unregisterReceiver(volumeReceiver) }
        castRouter?.removeCallback(castCallback)
        casts?.sessionManager?.removeSessionManagerListener(sessionCallback, CastSession::class.java)
        volumeSession?.removeCastListener(castVolume); volumeSession = null
    }

    private fun observeCastVolume() {
        volumeSession?.removeCastListener(castVolume)
        volumeSession = casts?.sessionManager?.currentCastSession
        volumeSession?.addCastListener(castVolume)
    }

    private fun isPhone(route: MediaRoute2Info): Boolean = if (Build.VERSION.SDK_INT >= 34) {
        route.type == MediaRoute2Info.TYPE_BUILTIN_SPEAKER
    } else {
        // Route types were only made public in API 34. Match the framework's own local
        // default name on Android 12/13; preserve all other route names/selection contracts.
        @Suppress("DEPRECATION")
        val local = context.getSystemService(android.media.MediaRouter::class.java).defaultRoute.name
        route.name.toString() == local.toString()
    }

    private fun isBluetooth(route: MediaRoute2Info): Boolean = if (Build.VERSION.SDK_INT >= 34) {
        route.type in setOf(MediaRoute2Info.TYPE_BLUETOOTH_A2DP, MediaRoute2Info.TYPE_BLE_HEADSET, MediaRoute2Info.TYPE_HEARING_AID)
    } else !isPhone(route)

    private fun availableRouteFor(device: android.media.AudioDeviceInfo, candidates: List<MediaRoute2Info>) =
        candidates.singleOrNull {
            if (device.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) isPhone(it)
            else it.name.toString() == device.productName.toString()
        }

    fun refresh() {
        val session = casts?.sessionManager?.currentCastSession
        val casting = session?.isConnected == true
        val selected = router.systemController.selectedRoutes
        val available = (router.routes.filter { it.isSystemRoute } + selected).distinctBy { it.id }
        val locked = context.repository.lockedDevice.value
        val lockedRoute = locked?.let { device ->
            availableRouteFor(device, available)
        }
        val selectedIds = when {
            casting -> emptySet()
            lockedRoute != null -> setOf(lockedRoute.id)
            else -> selected.map { it.id }.toSet()
        }
        val previousOrder = routes.map { it.id }
        routes = available.sortedBy { previousOrder.indexOf(it.id).takeIf { index -> index >= 0 } ?: Int.MAX_VALUE }
        castRoutes = castRouter?.routes.orEmpty().filter { route ->
            route.isEnabled && !route.isDefault && !route.isBluetooth && casts?.mergedSelector?.let { route.matchesSelector(it) } == true
        }
        // Available system Bluetooth routes include connected, inactive devices whose routing
        // connectionState is DISCONNECTED. Filtering by that flag would hide valid choices.
        choices = routes.map { route -> AudioOutputChoice("local:${route.id}", if (isPhone(route)) uiText("This phone", "Den här telefonen") else route.name.toString(),
                route.id in selectedIds, if (isPhone(route)) AudioOutputGroup.PHONE else AudioOutputGroup.CONNECTED, bluetooth = isBluetooth(route)) } +
            castRoutes.map { AudioOutputChoice("cast:${it.id}", it.name, casting && it.isSelected, AudioOutputGroup.CAST) }
        if (pending != null && choices.any { it.id == pending && it.selected }) { pending = null; error = null }
        level = if (casting) session?.let { AudioOutputLevel((it.volume * 100).roundToInt().coerceIn(0, 100), 100, "cast:${it.sessionId}") }
        else if (audio.isVolumeFixed) null else AudioOutputLevel(audio.getStreamVolume(AudioManager.STREAM_MUSIC), audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), selected.map { it.id }.joinToString())
    }

    fun select(id: String) {
        if (pending != null || choices.any { it.id == id && it.selected }) return
        error = null
        pending = id
        try {
            if (id.startsWith("cast:")) {
                val route = castRoutes.firstOrNull { "cast:${it.id}" == id } ?: return fail(uiText("That Cast device is no longer available.", "Cast-enheten är inte längre tillgänglig."))
                route.select()
            } else {
                val route = routes.firstOrNull { "local:${it.id}" == id } ?: return fail(uiText("That device disconnected. Choose another output.", "Enheten kopplades från. Välj en annan ljudutgång."))
                if (casts?.sessionManager?.currentCastSession != null) {
                    returnFromCast(casts, { router.transferTo(route) }, { fail(uiText("Could not return playback to the phone. Try again.", "Det gick inte att flytta tillbaka uppspelningen till telefonen. Försök igen.")) })
                } else {
                    context.repository.outputLock?.select { device ->
                        when {
                            isPhone(route) -> device.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                            router.systemController.selectedRoutes.none { it.id == route.id } -> false
                            isBluetooth(route) && device.type in setOf(
                                android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                                android.media.AudioDeviceInfo.TYPE_BLE_HEADSET,
                                android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER,
                                android.media.AudioDeviceInfo.TYPE_HEARING_AID
                            ) -> true
                            else -> device.productName.toString() == route.name.toString()
                        }
                    }
                    router.transferTo(route)
                }
            }
        } catch (_: RuntimeException) { fail(uiText("Could not change audio output. Tap the device to retry.", "Det gick inte att byta ljudutgång. Tryck på enheten för att försöka igen.")) }
    }

    fun timedOut(id: String) { if (pending == id) fail(uiText("The device did not respond. Tap it to retry.", "Enheten svarade inte. Tryck på den för att försöka igen.")) }
    private fun fail(message: String) {
        if (pending?.startsWith("local:") == true) context.repository.outputLock?.cancelSelection()
        pending = null
        error = message
    }
    fun changeVolume(value: Int) {
        try {
            val session = casts?.sessionManager?.currentCastSession
            if (session?.isConnected == true) session.volume = value.coerceIn(0, 100) / 100.0
            else audio.setStreamVolume(AudioManager.STREAM_MUSIC, value.coerceIn(0, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0)
            refresh()
        } catch (_: Exception) { error = uiText("Could not change volume. Try again.", "Det gick inte att ändra volymen. Försök igen.") }
    }
}
