@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.podcasts

import androidx.compose.animation.core.animate
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.roundToInt

// ---- Mini player ---------------------------------------------------------------------------------

/** Always at the bottom once something is selected. The cover rides up over the bar's edge. */
@Composable fun MiniPlayer(episode: Episode, podcast: Podcast?, player: PlayerSnapshot, expand: () -> Unit, toggle: () -> Unit) {
    val current = player.id == episode.id
    val position = if (current) player.position else episode.position
    val total = (if (current) player.duration else null) ?: episode.duration
    Column(Modifier.fillMaxWidth().background(Chrome).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(Hairline)) {
            if (total != null && total > 0) Box(Modifier.fillMaxWidth((position.toFloat() / total).coerceIn(0f, 1f)).fillMaxHeight().background(TimeBlue))
        }
        Row(Modifier.fillMaxWidth().height(78.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = "Expand player", onClick = expand).padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(podcast?.artwork ?: episode.artwork, podcast?.title ?: episode.title, Modifier.align(Alignment.Top).offset(y = (-12).dp).size(66.dp).shadow(12.dp, PodMedium), PodMedium)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(episode.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(podcast?.title.orEmpty(), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 13.sp, lineHeight = 17.sp)
                        Text(clock(position), Modifier.padding(start = 8.dp), color = TimeBlue, fontSize = 13.sp, lineHeight = 17.sp, style = Figures)
                    }
                }
            }
            PlayPause(current && player.playing, 62.dp, Modifier.padding(end = 10.dp), busy = current && player.buffering, onClick = toggle)
        }
    }
}

// ---- Full player ---------------------------------------------------------------------------------

/**
 * One episode, full screen. Collapse and settings in the bar (speed beside settings);
 * art, title, podcast link and notes in the middle; transport and the seek line at the bottom.
 * Pull down to collapse.
 */
@Composable fun FullPlayer(
    episode: Episode, podcast: Podcast?, speed: Float, defaultSpeed: Float, customSpeed: Boolean, player: PlayerSnapshot, download: DownloadProgress?,
    actions: EpisodeActions, collapse: () -> Unit, changeSpeed: (Float) -> Unit, resetSpeed: () -> Unit, openSettings: () -> Unit, retry: () -> Unit, seekTo: (Long) -> Unit,
    sleepTimer: SleepTimerState, changeSleepTimer: (SleepTimerState) -> Unit, timerAvailable: Boolean,
) {
    val current = player.id == episode.id
    val total = (if (current) player.duration else null) ?: episode.duration
    val position = if (current) player.position else episode.position
    var seeking by remember { mutableStateOf(false) }
    var preview by remember(episode.id) { mutableFloatStateOf(position.toFloat()) }
    var expanded by rememberSaveable(episode.id) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    fun seek(delta: Long) { seekTo((position + delta).coerceIn(0L, total ?: Long.MAX_VALUE)) }

    var pull by remember { mutableFloatStateOf(0f) }
    val threshold = with(LocalDensity.current) { 140.dp.toPx() }
    val latestCollapse by rememberUpdatedState(collapse)
    suspend fun release(velocity: Float) {
        if (pull > threshold || (pull > 0f && velocity > 1800f)) latestCollapse() else animate(pull, 0f) { value, _ -> pull = value }
    }
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pull > 0f && available.y < 0f) { val used = max(available.y, -pull); pull += used; return Offset(0f, used) }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) { pull += available.y; return Offset(0f, available.y) }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull == 0f) return Velocity.Zero
                release(available.y); return available
            }
        }
    }

    Column(Modifier.fillMaxSize().graphicsLayer { translationY = pull }.background(Background).pointerInput(Unit) { detectTapGestures {} }) {
        Row(Modifier.fillMaxWidth().background(Chrome).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp)
            .draggable(rememberDraggableState { delta -> pull = (pull + delta).coerceAtLeast(0f) }, Orientation.Vertical, onDragStopped = { velocity -> release(velocity) }),
            verticalAlignment = Alignment.CenterVertically) {
            Tool(Mark.Collapse, "Collapse player", onClick = collapse)
            Spacer(Modifier.weight(1f))
            SpeedChip(speed, defaultSpeed, customSpeed, podcast?.title, changeSpeed, resetSpeed)
            Box {
                Tool(Mark.Settings, "Episode settings") { menu = !menu }
                DropdownMenu(menu, { menu = false }, modifier = Modifier.widthIn(max = 300.dp)) {
                    podcast?.let { MenuItem("Go to ${it.title}") { menu = false; actions.openPodcast(it.id, episode.id) } }
                    MenuItem("Podcast settings") { menu = false; openSettings() }
                    when {
                        episode.localFile != null -> MenuItem("Delete download", danger = true) { menu = false; actions.deleteDownload(episode) }
                        download != null -> MenuItem("Cancel download") { menu = false; actions.cancelDownload(episode) }
                        else -> MenuItem("Download") { menu = false; actions.download(episode) }
                    }
                    MenuItem(if (episode.played) "Mark unplayed" else "Mark played") { menu = false; actions.setPlayed(episode, !episode.played) }
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val cover = minOf(maxWidth - 56.dp, maxHeight * .64f / fontScale).coerceAtLeast(120.dp)
            Column(Modifier.fillMaxSize().nestedScroll(connection).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Artwork(episode.artwork ?: podcast?.artwork, episode.title, Modifier.size(cover).shadow(18.dp, PodLarge), PodLarge)
                Text(episode.title, Modifier.fillMaxWidth().padding(top = 22.dp), fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
                podcast?.let { p ->
                    Text("${p.title}  ›", Modifier.fillMaxWidth().padding(top = 2.dp).clip(PodSmall).clickable(onClickLabel = "Open ${p.title}") { actions.openPodcast(p.id, episode.id) }.padding(vertical = 8.dp),
                        color = Orange, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (episode.description.isNotBlank()) Text(episode.description, Modifier.fillMaxWidth().clickable(onClickLabel = if (expanded) "Show less" else "Show all notes") { expanded = !expanded }.padding(top = 4.dp),
                    color = Muted, fontSize = 14.sp, lineHeight = 21.sp, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            SleepTimerControl(sleepTimer, episode.id, timerAvailable, changeSleepTimer)
            if (current && player.error != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(Mark.Warning, Danger, Modifier.size(18.dp))
                Text(player.error, Modifier.weight(1f).padding(start = 8.dp), color = Danger, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                TextButton(retry) { Text("Retry", color = Orange) }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val play = (maxWidth * .32f).coerceIn(84.dp, 124.dp)
                val inner = ((maxWidth - play - 96.dp) / 2).coerceIn(48.dp, play * .58f)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    SkipButton(60, false, size = 48.dp, color = Muted) { seek(-60_000) }
                    SkipButton(15, false, size = inner) { seek(-15_000) }
                    PlayPause(current && player.playing, play, busy = current && player.buffering) { actions.toggle(episode) }
                    SkipButton(30, true, size = inner) { seek(30_000) }
                    SkipButton(60, true, size = 48.dp, color = Muted) { seek(60_000) }
                }
            }
            if (total != null && total > 0) {
                val shown = if (seeking) preview.toLong() else position
                SeekBar(if (seeking) preview.coerceIn(0f, total.toFloat()) else position.toFloat().coerceIn(0f, total.toFloat()), 0f..total.toFloat(), { seeking = true; preview = it }, { seekTo(preview.toLong()); seeking = false })
                Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(clock(shown), color = TimeBlue, fontSize = 14.sp, style = Figures)
                    Text("−${clock(total - shown)}", Modifier.semantics { contentDescription = "${clock(total - shown)} remaining" }, color = TimeBlue, fontSize = 14.sp, style = Figures)
                }
            } else Text(clock(position), Modifier.fillMaxWidth().padding(top = 12.dp), color = TimeBlue, fontSize = 14.sp, style = Figures, textAlign = TextAlign.Center)
        }
    }
}

/** Routine timer choices stay beside transport and apply immediately, like speed. */
@Composable private fun SleepTimerControl(state: SleepTimerState, episodeId: String, available: Boolean, change: (SleepTimerState) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ expanded = !expanded }, Modifier.weight(1f).semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }) {
                val value = state.remainingMs?.let { clock(((it + 999) / 1000) * 1000) }
                    ?: if (state.episodeId != null) "End of episode" else "Off"
                Text("Sleep timer · $value", color = if (state.active) TimeBlue else Muted, style = Figures)
            }
            if (state.remainingMs != null && available) TextButton({ change(state.copy(remainingMs = state.remainingMs + 300_000)) }) { Text("+5 min", color = Orange) }
            if (state.active && available) TextButton({ change(SleepTimerState()) }) { Text("Off", color = Orange) }
        }
        if (expanded) {
            if (!available) Text("Connect the player to set a timer.", color = Muted, fontSize = 14.sp)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                listOf(5, 15, 30, 60).forEach { minutes ->
                    TextButton({ change(SleepTimerState(remainingMs = minutes * 60_000L)); expanded = false }, enabled = available) { Text("$minutes min") }
                }
                TextButton({ change(SleepTimerState(episodeId = episodeId)); expanded = false }, enabled = available) { Text("End of episode") }
            }
        }
    }
}

/** Seek line: thick enough to read, a slim upright thumb like a needle. Previews while dragging; seeks on release. */
@Composable private fun SeekBar(value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit, finished: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val colors = SliderDefaults.colors(thumbColor = TimeBlue, activeTrackColor = TimeBlue, inactiveTrackColor = Raised, activeTickColor = TimeBlue, inactiveTickColor = Raised)
    Slider(value = value, onValueChange = change, onValueChangeFinished = finished, valueRange = range, interactionSource = interaction, colors = colors,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 8.dp).semantics { contentDescription = "Episode position" },
        thumb = { Box(Modifier.size(width = 6.dp, height = 26.dp).background(TimeBlue, RoundedCornerShape(3.dp))) },
        track = { SliderDefaults.Track(it, Modifier.height(5.dp), colors = colors, thumbTrackGapSize = 0.dp, drawStopIndicator = {}) })
}

// ---- Speed ---------------------------------------------------------------------------------------

/** The current speed in the player's bar; opens the same control the podcast's settings use. */
@Composable private fun SpeedChip(speed: Float, defaultSpeed: Float, custom: Boolean, podcastTitle: String?, change: (Float) -> Unit, reset: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.heightIn(min = 48.dp).clip(PodSmall).clickable(onClickLabel = "Change playback speed", role = Role.Button) { open = true }.semantics { contentDescription = "Playback speed ${speedLabel(speed)}" }.padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
            Text(speedLabel(speed), Modifier.border(1.dp, if (custom) TimeBlue.copy(alpha = .55f) else Hairline, PodSmall).padding(horizontal = 10.dp, vertical = 5.dp), color = TimeBlue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, style = Figures)
        }
        DropdownMenu(open, { open = false }, shape = PodMedium, containerColor = Raised) {
            Column(Modifier.width(296.dp).padding(horizontal = 16.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(podcastTitle?.let { "Speed for $it" } ?: "Playback speed", Modifier.weight(1f).padding(vertical = 8.dp), color = Muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (custom) TextButton(reset, shape = PodSmall, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Use default (${speedLabel(defaultSpeed)})", color = Orange, fontSize = 13.sp) }
                }
                SpeedControl(speed, change)
            }
        }
    }
}

/** −/+ in 0.05 steps around the value, and a ticked slider for big moves. */
@Composable fun SpeedControl(speed: Float, change: (Float) -> Unit, modifier: Modifier = Modifier) {
    var preview by remember { mutableFloatStateOf(speed) }
    // The value last sent: stored values that arrive before it are stale and must not pull the control back.
    var sent by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(speed) { val pending = sent; if (pending == null || kotlin.math.abs(pending - speed) < .001f) { preview = speed; sent = null } }
    fun snap(value: Float) = ((value * 20f).roundToInt() / 20f).coerceIn(.5f, 3f)
    fun commit(value: Float) { preview = value; sent = value; change(value) }
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            StepButton("−", "Slower", preview > .5f) { commit(snap(preview - .05f)) }
            Text(speedLabel(preview), Modifier.weight(1f), color = TimeBlue, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, style = Figures)
            StepButton("+", "Faster", preview < 3f) { commit(snap(preview + .05f)) }
        }
        Slider(value = preview, onValueChange = { preview = snap(it) }, onValueChangeFinished = { commit(preview) }, valueRange = .5f..3f, steps = 49, interactionSource = interaction,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = "Playback speed" },
            thumb = { Box(Modifier.size(width = 6.dp, height = 26.dp).background(TimeBlue, RoundedCornerShape(3.dp))) },
            track = { state -> SpeedTrack((state.value - .5f) / 2.5f) })
    }
}

/** A ruler: a tick every quarter, taller at 1×, 2× and 3×. */
@Composable private fun SpeedTrack(fraction: Float) {
    Canvas(Modifier.fillMaxWidth().height(24.dp)) {
        val y = size.height / 2f
        val x = size.width * fraction.coerceIn(0f, 1f)
        drawLine(Hairline, Offset(0f, y), Offset(size.width, y), 3.dp.toPx(), StrokeCap.Round)
        drawLine(TimeBlue, Offset(0f, y), Offset(x, y), 3.dp.toPx(), StrokeCap.Round)
        for (i in 0..10) {
            val tx = size.width * i / 10f
            val major = i == 2 || i == 6 || i == 10
            val h = (if (major) 9.dp else 5.dp).toPx()
            drawLine(if (tx <= x) TimeBlue else if (major) Muted else Hairline, Offset(tx, y - h), Offset(tx, y + h), (if (major) 2.dp else 1.5.dp).toPx(), StrokeCap.Round)
        }
    }
}

@Composable private fun StepButton(symbol: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(PodSmall).clickable(enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Text(symbol, color = if (enabled) Ink else Hairline, fontSize = 26.sp, fontWeight = FontWeight.Medium)
    }
}
