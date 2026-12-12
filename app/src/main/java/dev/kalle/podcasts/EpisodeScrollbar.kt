package dev.kalle.podcasts

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.roundToInt

/** A separate edge gutter keeps fast scrolling away from episode menus and swipe marking. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun EpisodeScrollbar(state: LazyListState, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val thumbHeight = with(density) { 56.dp.toPx() }
    var height by remember { mutableIntStateOf(1) }
    var dragging by remember { mutableStateOf(false) }
    var draggedFraction by remember { mutableFloatStateOf(0f) }
    val requests = remember(state) { Channel<Float>(Channel.CONFLATED) }
    val tooltip = rememberTooltipState()
    val scope = rememberCoroutineScope()
    val info = state.layoutInfo
    val averageSize = info.visibleItemsInfo.map { it.size }.average().takeIf { it.isFinite() && it > 0 } ?: 1.0
    val viewport = (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1)
    val maxStart = (info.totalItemsCount - viewport / averageSize).coerceAtLeast(1.0)
    val progress = when {
        !state.canScrollBackward -> 0f
        !state.canScrollForward -> 1f
        else -> ((state.firstVisibleItemIndex + state.firstVisibleItemScrollOffset / averageSize) / maxStart).toFloat().coerceIn(0f, 1f)
    }
    val shownFraction = if (dragging) draggedFraction else progress
    val currentProgress by rememberUpdatedState(progress)
    val currentHeight by rememberUpdatedState(height)
    val currentShown by rememberUpdatedState(shownFraction)
    fun seek(fraction: Float) { requests.trySend(fraction.coerceIn(0f, 1f)) }
    LaunchedEffect(state) {
        for (fraction in requests) {
            val layout = state.layoutInfo
            val last = (layout.totalItemsCount - 1).coerceAtLeast(0)
            if (fraction <= 0f) state.scrollToItem(0)
            else if (fraction >= 1f) state.scrollToItem(last)
            else {
                val average = layout.visibleItemsInfo.map { it.size }.average().takeIf { it.isFinite() && it > 0 } ?: 1.0
                val visibleCount = (layout.viewportEndOffset - layout.viewportStartOffset) / average
                val target = fraction * (layout.totalItemsCount - visibleCount).coerceAtLeast(1.0)
                val index = floor(target).toInt().coerceIn(0, last)
                state.scrollToItem(index, ((target - index) * average).roundToInt())
            }
        }
    }
    DisposableEffect(requests) { onDispose { requests.close() } }
    @Suppress("DEPRECATION")
    TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip(containerColor = Raised, contentColor = Ink, shape = PodSmall) { Text(uiText("Scroll episodes", "Bläddra bland avsnitt")) } }, state = tooltip) {
        Box(modifier.width(32.dp).padding(vertical = 12.dp).onSizeChanged { height = it.height }
            .semantics {
                contentDescription = uiText("Scroll episodes", "Bläddra bland avsnitt")
                progressBarRangeInfo = ProgressBarRangeInfo(shownFraction, 0f..1f)
                setProgress { seek(it); true }
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                    Key.DirectionDown, Key.PageDown -> { seek(currentProgress + .1f); true }
                    Key.DirectionUp, Key.PageUp -> { seek(currentProgress - .1f); true }
                    Key.MoveHome -> { seek(0f); true }
                    Key.MoveEnd -> { seek(1f); true }
                    else -> false
                }
            }.focusable()
            .pointerInput(state) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val top = currentShown * (currentHeight - thumbHeight).coerceAtLeast(1f)
                    val grab = if (down.position.y in top..(top + thumbHeight)) down.position.y - top else thumbHeight / 2
                    var moved = false
                    var held = false
                    val help = scope.launch { delay(viewConfiguration.longPressTimeoutMillis); held = true; tooltip.show() }
                    try {
                        do {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                            if (moved) {
                                help.cancel()
                                dragging = true
                                draggedFraction = ((change.position.y - grab) / (currentHeight - thumbHeight).coerceAtLeast(1f)).coerceIn(0f, 1f)
                                seek(draggedFraction)
                            } else if (!change.pressed && !held) {
                                seek((change.position.y - thumbHeight / 2) / (currentHeight - thumbHeight).coerceAtLeast(1f))
                            }
                            change.consume()
                        } while (change.pressed)
                    } finally { help.cancel(); dragging = false }
                }
            }, contentAlignment = Alignment.TopCenter) {
            Box(Modifier.fillMaxHeight().width(2.dp).padding(vertical = 4.dp).background(Hairline, PodSmall))
            Box(Modifier.offset { IntOffset(0, (shownFraction * (height - thumbHeight).coerceAtLeast(0f)).roundToInt()) }
                .width(if (dragging) 16.dp else 12.dp).height(56.dp).background(Orange, PodSmall))
        }
    }
}
