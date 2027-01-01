@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.kalle.podcasts

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class PlaybackDrop(val target: String?, val placement: PlaybackPlacement)

/** The spaces separate independent queues; a shared boundary shows podcasts that continue together. */
@Composable fun PlaybackGroupsScreen(library: Library, repo: PodcastRepository, back: () -> Unit, close: () -> Unit, fromPodcast: String? = null) {
    val blocks = library.playbackLayout()
    val currentBlocks by rememberUpdatedState(blocks)
    // Each group has a gap and a block. Saved scroll takes precedence on return.
    val initialBlock = remember { blocks.indexOfFirst { fromPodcast in it }.coerceAtLeast(0) }
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex = initialBlock * 2)
    var reveal by rememberSaveable { mutableStateOf(fromPodcast) }
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val rows = remember { mutableStateMapOf<String, Rect>() }
    val gaps = remember { mutableStateMapOf<String, Rect>() }
    var viewport by remember { mutableStateOf(Rect.Zero) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var position by remember { mutableStateOf(Offset.Zero) }
    var drop by remember { mutableStateOf<PlaybackDrop?>(null) }
    var joining by rememberSaveable { mutableStateOf<String?>(null) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    fun destination(): PlaybackDrop? {
        rows.entries.firstOrNull { it.key != dragging && it.value.contains(position) }?.let { (id, rect) ->
            val fraction = (position.y - rect.top) / rect.height
            return PlaybackDrop(id, when { fraction < .22f -> PlaybackPlacement.BEFORE; fraction > .78f -> PlaybackPlacement.AFTER; else -> PlaybackPlacement.JOIN })
        }
        gaps.entries.firstOrNull { it.value.contains(position) }?.let { (id, _) ->
            if (id == "end") return PlaybackDrop(null, PlaybackPlacement.OUTSIDE)
            // The first member can itself be the dragged podcast. Target the remaining block,
            // otherwise the model correctly treats dropping on oneself as no change.
            val target = currentBlocks.firstOrNull { it.first() == id }?.firstOrNull { it != dragging }
            return target?.let { PlaybackDrop(it, PlaybackPlacement.OUTSIDE) }
        }
        return null
    }
    fun move(id: String, target: String?, placement: PlaybackPlacement) { repo.scope.launch { repo.movePlayback(id, target, placement) } }
    LaunchedEffect(dragging) {
        if (dragging != null) while (true) {
            val edge = with(density) { 64.dp.toPx() }
            val delta = when { position.y < viewport.top + edge -> -12f; position.y > viewport.bottom - edge -> 12f; else -> 0f }
            if (delta != 0f) scroll.scroll { scrollBy(with(density) { delta.dp.toPx() }) }
            drop = destination()
            delay(24)
        }
    }
    BackHandler(joining != null) { joining = null }
    Column(Modifier.fillMaxSize()) {
        TopBar {
            // Return to the containing settings; the settings toggle itself always dismisses.
            TextButton(back, shape = PodSmall, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(uiText("Settings", "Inställningar"), color = Orange) }
            Buds()
            Text(uiText("Playback groups", "Uppspelningsgrupper"), Modifier.weight(1f).padding(start = 4.dp), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Tool(Mark.Settings, uiText("Close settings", "Stäng inställningar"), onClick = close)
        }
        if (joining != null) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val name = library.podcast(joining.orEmpty())?.title.orEmpty()
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(name, color = Ink, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(uiText("Place directly after the podcast you tap", "Placeras direkt efter vald podd"), color = Muted, fontSize = 14.sp, lineHeight = 20.sp)
            }
            TextButton({ joining = null }, shape = PodSmall) { Text(uiText("Cancel", "Avbryt"), color = Orange) }
        } else if (library.podcasts.size > 1) {
            TextButton({ showHelp = !showHelp }, Modifier.padding(start = 6.dp), shape = PodSmall) { Text(if (showHelp) uiText("Hide grouping help", "Dölj hjälp om grupper") else uiText("How to group", "Så grupperar du poddar"), color = Muted, fontSize = 14.sp) }
            if (showHelp) Text(uiText("Hold and drag onto a podcast to group. Drop near its top or bottom to set priority, or into a gap to separate. Autoplay next uses unplayed downloads from the current podcast first, then follows group order.", "Håll ned och dra till en podd för att gruppera. Släpp vid över- eller underkanten för att ändra ordningen eller i ett mellanrum för att dela på gruppen. Automatisk uppspelning tar först ospelade hämtade avsnitt från den aktuella podden och följer sedan gruppens ordning."),
                Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
                color = Muted, fontSize = 14.sp, lineHeight = 20.sp)
        }
        Box(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { viewport = it.boundsInRoot() }) {
            LazyColumn(state = scroll, userScrollEnabled = dragging == null, modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                detectDragGesturesAfterLongPress(onDragStart = { local ->
                    position = local + viewport.topLeft
                    dragging = rows.entries.firstOrNull { it.value.contains(position) }?.key
                    if (dragging != null) { joining = null; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                }, onDrag = { change, amount ->
                    if (dragging != null) { change.consume(); position += amount; drop = destination() }
                }, onDragCancel = { dragging = null; drop = null }, onDragEnd = {
                    val id = dragging; val destination = drop
                    dragging = null; drop = null
                    if (id != null && destination != null) move(id, destination.target, destination.placement)
                })
            }, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 28.dp)) {
                if (blocks.isEmpty()) item { Text(uiText("Subscribed podcasts will appear here.", "Poddar du följer visas här."), Modifier.padding(16.dp), color = Muted) }
                blocks.forEach { block ->
                    item("gap:${block.first()}") {
                        val key = block.first()
                        DisposableEffect(key) { onDispose { gaps.remove(key) } }
                        Box(Modifier.fillMaxWidth().height(28.dp).onGloballyPositioned { gaps[key] = it.boundsInRoot() }, contentAlignment = Alignment.Center) {
                            val target = block.firstOrNull { it != dragging }
                            if (target != null && drop == PlaybackDrop(target, PlaybackPlacement.OUTSIDE)) HorizontalDivider(color = Orange, thickness = 2.dp)
                        }
                    }
                    item("block:${block.joinToString()}") {
                        Column(Modifier.fillMaxWidth().then(if (block.size > 1) Modifier.background(Raised, PodMedium).border(1.dp, Hairline, PodMedium) else Modifier)) {
                            block.forEachIndexed { index, id ->
                                val podcast = library.podcast(id) ?: return@forEachIndexed
                                DisposableEffect(id) { onDispose { rows.remove(id) } }
                                var menu by remember { mutableStateOf(false) }
                                val rowDrop = drop?.takeIf { it.target == id }
                                val actions = buildList {
                                    val previous = if (index > 0) block[index - 1] else if (block.size == 1) blocks.getOrNull(blocks.indexOf(block) - 1)?.first() else null
                                    val next = if (index < block.lastIndex) block[index + 1] else if (block.size == 1) blocks.getOrNull(blocks.indexOf(block) + 1)?.first() else null
                                    if (previous != null) add(CustomAccessibilityAction(uiText("Move earlier", "Flytta upp")) { move(id, previous, if (index > 0) PlaybackPlacement.BEFORE else PlaybackPlacement.OUTSIDE); true })
                                    if (next != null) add(CustomAccessibilityAction(uiText("Move later", "Flytta ned")) { move(id, next, if (index < block.lastIndex) PlaybackPlacement.AFTER else PlaybackPlacement.OUTSIDE_AFTER); true })
                                    if (block.size > 1) add(CustomAccessibilityAction(uiText("Remove from group", "Ta bort från gruppen")) { move(id, block.firstOrNull { it != id }, PlaybackPlacement.OUTSIDE); true })
                                    if (library.podcasts.size > 1) add(CustomAccessibilityAction(uiText("Group with another podcast", "Gruppera med en annan podd")) { joining = id; true })
                                }
                                // The group itself can be taller than the viewport.
                                val revealRow = if (id == reveal) {
                                    val requester = remember { BringIntoViewRequester() }
                                    LaunchedEffect(id) { requester.bringIntoView(); reveal = null }
                                    Modifier.bringIntoViewRequester(requester)
                                } else Modifier
                                Box(Modifier.fillMaxWidth().then(revealRow).onGloballyPositioned { rows[id] = it.boundsInRoot() }
                                    .alpha(if (dragging == id) .25f else 1f)
                                    .then(if (rowDrop?.placement == PlaybackPlacement.JOIN) Modifier.border(2.dp, Orange, PodSmall) else Modifier)) {
                                    Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).semantics(mergeDescendants = true) {
                                        contentDescription = podcast.title
                                        stateDescription = if (block.size > 1) (if (AppLanguage.swedish) "Plats ${index + 1} av ${block.size} i gruppen" else "Priority ${index + 1} of ${block.size} in group") else uiText("Ungrouped", "Utan grupp")
                                        selected = joining == id
                                        customActions = actions
                                    }.then(if (joining == id) Modifier.background(Orange.copy(alpha = .12f), PodSmall) else Modifier)
                                        .clickable(enabled = actions.isNotEmpty() || joining != null, role = Role.Button, onClickLabel = if (joining != null) uiText("Group podcasts", "Gruppera poddar") else uiText("Podcast order actions", "Åtgärder för poddordning")) {
                                        val source = joining
                                        if (source != null) { if (source != id) move(source, id, PlaybackPlacement.JOIN); joining = null } else menu = true
                                    }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Artwork(podcast.artwork, podcast.title, Modifier.size(48.dp), PodSmall)
                                        Text(podcast.title, Modifier.weight(1f).padding(start = 12.dp), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (actions.isNotEmpty()) DropdownMenu(menu, { menu = false }) { actions.forEach { action -> MenuItem(action.label) { menu = false; action.action() } } }
                                }
                                if (index < block.lastIndex) HorizontalDivider(Modifier.padding(start = 72.dp, end = 12.dp), color = Hairline)
                            }
                        }
                    }
                }
                if (blocks.isNotEmpty()) item("end") {
                    DisposableEffect(Unit) { onDispose { gaps.remove("end") } }
                    Box(Modifier.fillMaxWidth().height(64.dp).onGloballyPositioned { gaps["end"] = it.boundsInRoot() }, contentAlignment = Alignment.Center) {
                        if (dragging != null) Text(uiText("Drop here to keep separate", "Släpp här för att hålla isär"), color = if (drop?.target == null) Orange else Muted, fontSize = 14.sp)
                    }
                }
            }
            val podcast = library.podcast(dragging.orEmpty())
            val target = drop?.target?.let { rows[it] }
            var previewHeight by remember { mutableIntStateOf(0) }
            if (podcast != null) Row(Modifier.onSizeChanged { previewHeight = it.height }.offset {
                val above = (target?.top ?: position.y) - viewport.top - previewHeight - 8.dp.toPx()
                val below = (target?.bottom ?: position.y) - viewport.top + 8.dp.toPx()
                IntOffset(12.dp.roundToPx(), (if (above >= 0) above else below).toInt().coerceIn(0, (viewport.height.toInt() - previewHeight).coerceAtLeast(0)))
            }
                .fillMaxWidth().padding(end = 24.dp).clearAndSetSemantics {}.graphicsLayer { scaleX = 1.02f; scaleY = 1.02f }.shadow(14.dp, PodMedium).background(Raised, PodMedium).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(podcast.artwork, podcast.title, Modifier.size(44.dp), PodSmall)
                Text(podcast.title, Modifier.padding(start = 12.dp), fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            // JOIN inserts immediately after the target, just like tapping a destination.
            if (target != null && drop?.placement != PlaybackPlacement.OUTSIDE) Canvas(Modifier.matchParentSize()) {
                val y = (if (drop?.placement == PlaybackPlacement.BEFORE) target.top else target.bottom) - viewport.top
                val start = Offset(target.left - viewport.left, y)
                val end = Offset(target.right - viewport.left, y)
                drawLine(Orange, start, end, 3.dp.toPx())
                drawCircle(Orange, 4.dp.toPx(), start)
                drawCircle(Orange, 4.dp.toPx(), end)
            }
        }
    }
}
