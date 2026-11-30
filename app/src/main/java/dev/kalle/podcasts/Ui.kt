@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.kalle.podcasts

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToLong

private val Background = Color(0xFF191B1E)
private val Chrome = Color(0xFF101113)
private val Ink = Color(0xFFF1F1F2)
private val Muted = Color(0xFFADB0B6)
private val TimeBlue = Color(0xFFB4D7F2)
private val Orange = Color(0xFFF0A15A)
@Composable fun PodcastTheme(content: @Composable () -> Unit) { MaterialTheme(colorScheme = darkColorScheme(primary = Orange, secondary = TimeBlue, background = Background, surface = Background, surfaceContainer = Chrome, onSurface = Ink, onBackground = Ink, onPrimary = Chrome), content = content) }

@Composable private fun Action(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = Ink, onClick: () -> Unit) {
    TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(), tooltip = { PlainTooltip { Text(label) } }, state = rememberTooltipState()) {
        IconButton(onClick, modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) { Icon(icon, label, tint = tint) }
    }
}

@Composable fun Artwork(url: String?, title: String, modifier: Modifier = Modifier) {
    val directory = java.io.File(LocalContext.current.filesDir, "artwork")
    val bitmap by produceState<android.graphics.Bitmap?>(null, url) {
        value = null
        if (!url.isNullOrBlank()) value = withContext(Dispatchers.IO) { ArtworkCache.load(url, directory) }
    }
    Box(modifier.clip(RoundedCornerShape(5.dp)).background(Color(0xFF30343A)), contentAlignment = Alignment.Center) {
        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Text(title.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }.uppercase(), color = TimeBlue, fontSize = 26.sp, fontWeight = FontWeight.Medium)
    }
}
private object ArtworkCache {
    private val cache = object : android.util.LruCache<String, android.graphics.Bitmap>(24 * 1024 * 1024) { override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.byteCount }
    @Synchronized fun load(url: String, directory: java.io.File): android.graphics.Bitmap? {
        cache.get(url)?.let { return it }
        val file = java.io.File(directory, stableId(url))
        if (file.isFile) {
            runCatching { decode(file.readBytes()) }.getOrNull()?.let { bitmap ->
                file.setLastModified(System.currentTimeMillis())
                cache.put(url, bitmap)
                return bitmap
            }
            file.delete()
        }
        return runCatching {
            val connection = FeedNetwork.connection(url)
            try {
                require(connection.responseCode in 200..299)
                val bytes = connection.inputStream.use { input -> val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192); while (true) { val count = input.read(buf); if (count < 0) break; require(out.size() + count <= 5 * 1024 * 1024); out.write(buf, 0, count) }; out.toByteArray() }
                decode(bytes)?.also { bitmap ->
                    cache.put(url, bitmap)
                    // Cache only decodable covers; atomic replacement keeps offline reads usable.
                    runCatching {
                        directory.mkdirs()
                        val partial = java.io.File(directory, "${file.name}.part")
                        partial.writeBytes(bytes)
                        if (!partial.renameTo(file)) partial.delete()
                        var size = directory.listFiles()?.sumOf { it.length() } ?: 0L
                        directory.listFiles()?.sortedBy { it.lastModified() }?.forEach { old ->
                            if (size > 32 * 1024 * 1024 && old != file) { val length = old.length(); if (old.delete()) size -= length }
                        }
                    }
                }
            } finally { connection.disconnect() }
        }.getOrNull()
    }
    private fun decode(bytes: ByteArray): android.graphics.Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply { inSampleSize = (maxOf(bounds.outWidth, bounds.outHeight) / 600).coerceAtLeast(1) }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}

data class PlayerSnapshot(val id: String? = null, val playing: Boolean = false, val position: Long = 0, val duration: Long? = null, val error: String? = null, val buffering: Boolean = false)
@Composable private fun observePlayer(controller: MediaController?): PlayerSnapshot {
    var state by remember { mutableStateOf(PlayerSnapshot()) }
    DisposableEffect(controller) {
        fun update() { state = if (controller == null) PlayerSnapshot() else PlayerSnapshot(controller.currentMediaItem?.mediaId, controller.isPlaying, controller.currentPosition.coerceAtLeast(0), controller.duration.takeIf { it > 0 && it != C.TIME_UNSET }, controller.playerError?.message, controller.playbackState == Player.STATE_BUFFERING) }
        val listener = object : Player.Listener { override fun onEvents(player: Player, events: Player.Events) { update() } }
        controller?.addListener(listener); update()
        onDispose { controller?.removeListener(listener) }
    }
    LaunchedEffect(controller) { while (isActive) { delay(500); controller?.let { state = state.copy(position = it.currentPosition.coerceAtLeast(0), playing = it.isPlaying, duration = it.duration.takeIf { d -> d > 0 && d != C.TIME_UNSET }) } } }
    return state
}

@Composable fun PodcastsApp(repo: PodcastRepository, controller: MediaController?, connectionError: String? = null, reconnect: () -> Unit = {}) {
    val library by repo.library.collectAsState()
    val downloads by repo.downloads.collectAsState()
    val storageError by repo.storageError.collectAsState()
    val refreshing by repo.refreshing.collectAsState()
    val scope = rememberCoroutineScope()
    var route by rememberSaveable { mutableStateOf("home") }
    var fullPlayer by rememberSaveable { mutableStateOf(false) }
    val holder = rememberSaveableStateHolder()
    val player = observePlayer(controller)
    var pendingPlay by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(lifecycle) { lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { repo.scope.launch { repo.refreshAll(true) }; while (isActive) { delay(5 * 60 * 1000); repo.refreshAll(true) } } }
    fun play(episode: Episode) {
        if (controller == null) {
            pendingPlay = episode.id
            scope.launch(Dispatchers.IO) { repo.select(episode.id) }
            return
        }
        scope.launch {
            withContext(Dispatchers.IO) { repo.select(episode.id) }
            if (controller.currentMediaItem?.mediaId != episode.id || controller.mediaItemCount == 0) controller.setMediaItem(repo.mediaItem(repo.library.value.episode(episode.id) ?: episode), if (episode.duration != null && episode.position >= episode.duration) 0 else episode.position)
            if (controller.playbackState == Player.STATE_ENDED) controller.seekTo(0)
            controller.setPlaybackSpeed(repo.library.value.effective(episode.podcastId).speed)
            controller.prepare(); controller.play()
        }
    }
    LaunchedEffect(controller, pendingPlay) {
        if (controller != null) pendingPlay?.let { id ->
            pendingPlay = null
            repo.library.value.episode(id)?.let { play(it) }
        }
    }
    fun toggle(episode: Episode) { if (player.id == episode.id && player.playing) controller?.pause() else play(episode) }
    BackHandler(fullPlayer || route != "home") { if (fullPlayer) fullPlayer = false else route = if (route.startsWith("settings:")) "feed:${route.substringAfter(':')}" else "home" }
    Scaffold(modifier = Modifier.imePadding(), containerColor = Background, snackbarHost = { SnackbarHost(snackbar) }, bottomBar = {
        if (!fullPlayer) library.episode(library.selectedEpisode)?.let { episode -> MiniPlayer(episode, library.podcast(episode.podcastId), player, { fullPlayer = true }, { toggle(episode) }) }
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (connectionError != null) Row(Modifier.align(Alignment.BottomCenter).zIndex(10f).fillMaxWidth().background(Chrome).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) { Text(connectionError, Modifier.weight(1f), color = MaterialTheme.colorScheme.error); TextButton(reconnect) { Text("Retry player") } }
            storageError?.let { error -> AlertDialog(onDismissRequest = { repo.storageError.value = null }, title = { Text("Saved library needs attention") }, text = { Text(error) }, confirmButton = { TextButton({ repo.scope.launch { repo.retryStorageRead() } }) { Text("Retry") } }, dismissButton = { TextButton({ repo.storageError.value = null }) { Text("Continue") } }) }
            Box(Modifier.fillMaxSize().then(if (fullPlayer) Modifier.clearAndSetSemantics {} else Modifier)) {
              holder.SaveableStateProvider(route) {
                when {
                    route == "home" -> HomeScreen(library, downloads, refreshing, player, repo, { route = "feed:$it" }, { route = "general" }, ::toggle, { message -> scope.launch { snackbar.showSnackbar(message) } })
                    route.startsWith("feed:") -> library.podcast(route.substringAfter(':'))?.let { podcast -> FeedScreen(library, podcast, downloads, refreshing, player, repo, { route = "home" }, { route = "settings:${podcast.id}" }, ::toggle) } ?: LaunchedEffect(Unit) { route = "home" }
                    else -> SettingsScreen(library, if (route == "general") null else route.substringAfter(':'), repo, { route = if (route == "general") "home" else "feed:${route.substringAfter(':')}" }, { podcast ->
                        val index = library.podcasts.indexOf(podcast); val episodes = library.episodes.filter { it.podcastId == podcast.id }; route = "home"
                        scope.launch { withContext(Dispatchers.IO) { repo.unsubscribe(podcast.id) }; if (episodes.none { it.localFile != null }) { if (snackbar.showSnackbar("Unsubscribed from ${podcast.title}", "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) withContext(Dispatchers.IO) { repo.restoreSubscription(podcast, episodes, index) } } }
                    })
                }
              }
            }
            if (fullPlayer) library.episode(library.selectedEpisode)?.let { episode ->
                FullPlayer(
                    episode = episode,
                    podcast = library.podcast(episode.podcastId),
                    speed = library.effective(episode.podcastId).speed,
                    player = player,
                    collapse = { fullPlayer = false },
                    toggle = { toggle(episode) },
                    changeSpeed = { speed -> scope.launch(Dispatchers.IO) { repo.setOverrides(episode.podcastId) { it.copy(speed = speed) } } },
                    retry = { play(episode) },
                    customSpeed = library.podcast(episode.podcastId)?.overrides?.speed != null,
                    resetSpeed = { scope.launch(Dispatchers.IO) { repo.setOverrides(episode.podcastId) { it.copy(speed = null) } } },
                    seekTo = { position ->
                        controller?.let { active ->
                            // Idle restored media has no seekable timeline. Reposition it
                            // without preparing or starting audio; ready audio seeks normally.
                            if (active.currentMediaItem?.mediaId != episode.id || active.playbackState == Player.STATE_IDLE) {
                                active.setMediaItem(repo.mediaItem(repo.library.value.episode(episode.id) ?: episode), position)
                            } else active.seekTo(position)
                        }
                    }
                )
            }
        }
    }
}

@Composable private fun HomeScreen(library: Library, downloads: Map<String, DownloadProgress>, refreshing: Set<String>, player: PlayerSnapshot, repo: PodcastRepository, openFeed: (String) -> Unit, openSettings: () -> Unit, play: (Episode) -> Unit, message: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val state = rememberLazyListState()
    var adding by rememberSaveable { mutableStateOf(false) }
    var url by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val requester = remember { androidx.compose.ui.focus.FocusRequester() }
    val bounds = remember { mutableMapOf<String, Rect>() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragPosition by remember { mutableStateOf(Offset.Zero) }
    var target by remember { mutableIntStateOf(-1) }
    val haptic = LocalHapticFeedback.current
    fun add() {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                val normalized = withContext(Dispatchers.IO) { FeedNetwork.validatedUrl(url) }
                val existing = library.podcasts.find { it.url == normalized }
                val id = withContext(Dispatchers.IO) { repo.subscribe(url) }
                url = ""
                if (existing != null) { focus.clearFocus(); openFeed(id) }
                else {
                    state.animateScrollToItem((repo.library.value.podcasts.lastIndex / 3).coerceAtLeast(0))
                    message("Added ${repo.library.value.podcast(id)?.title.orEmpty()}")
                }
            } catch (e: Exception) { error = e.message ?: "Could not add this feed." }
            finally { busy = false }
        }
    }
    BackHandler(adding) { adding = false; focus.clearFocus() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().background(Chrome).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Action(Icons.Outlined.Add, "Add podcast") { adding = true }
            Action(Icons.Outlined.Settings, "General settings", onClick = openSettings)
            Spacer(Modifier.weight(1f))
            if (adding) TextButton({ adding = false; focus.clearFocus() }) { Text("Done") }
        }
        if (adding) {
            LaunchedEffect(Unit) { requester.requestFocus() }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(url, { url = it; error = null }, label = { Text("RSS URL") }, singleLine = true, modifier = Modifier.weight(1f).focusRequester(requester), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { add() }), isError = error != null, readOnly = busy)
                TextButton({ add() }, enabled = !busy && url.isNotBlank()) { if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Add") }
            }
            error?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { origin = it.boundsInRoot().topLeft }) {
            PullToRefreshBox(isRefreshing = refreshing.isNotEmpty(), onRefresh = { if (dragging == null) repo.scope.launch { repo.refreshAll() } }, modifier = Modifier.fillMaxSize()) {
                LazyColumn(state = state, userScrollEnabled = dragging == null, contentPadding = PaddingValues(top = 12.dp, bottom = 20.dp), modifier = Modifier.fillMaxSize().pointerInput(library.podcasts.map { it.id }) {
                    detectDragGesturesAfterLongPress(onDragStart = { local ->
                        val root = local + origin
                        dragging = bounds.entries.firstOrNull { it.value.contains(root) }?.key
                        if (dragging != null) { dragPosition = root; target = library.podcasts.indexOfFirst { it.id == dragging }; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                    }, onDragEnd = { val id = dragging; val end = target; dragging = null; target = -1; if (id != null && end >= 0) repo.scope.launch { repo.reorder(id, end) } }, onDragCancel = { dragging = null; target = -1 }, onDrag = { change, amount ->
                        if (dragging != null) {
                            change.consume(); dragPosition += amount
                            bounds.entries.firstOrNull { it.value.contains(dragPosition) }?.key?.let { key -> target = library.podcasts.indexOfFirst { it.id == key } }
                            val localY = dragPosition.y - origin.y
                            if (localY < 85.dp.toPx()) scope.launch { state.scroll { scrollBy(-18.dp.toPx()) } }
                            else if (localY > size.height - 85.dp.toPx()) scope.launch { state.scroll { scrollBy(18.dp.toPx()) } }
                        }
                    })
                }) {
                    if (library.podcasts.isEmpty()) item("empty") { Text("Add a podcast using its RSS URL.", Modifier.padding(horizontal = 20.dp, vertical = 32.dp), color = Muted) }
                    items(library.podcasts.chunked(3), key = { row -> row.joinToString { it.id } }) { row ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { podcast ->
                                val index = library.podcasts.indexOf(podcast)
                                DisposableEffect(podcast.id) { onDispose { bounds.remove(podcast.id) } }
                                Column(Modifier.weight(1f).padding(bottom = 16.dp).onGloballyPositioned { bounds[podcast.id] = it.boundsInRoot() }.alpha(if (dragging == podcast.id) .25f else 1f).semantics {
                                    customActions = listOfNotNull(if (index > 0) CustomAccessibilityAction("Move ${podcast.title} earlier") { repo.scope.launch { repo.reorder(podcast.id, index - 1) }; true } else null, if (index < library.podcasts.lastIndex) CustomAccessibilityAction("Move ${podcast.title} later") { repo.scope.launch { repo.reorder(podcast.id, index + 1) }; true } else null)
                                }.clickable { openFeed(podcast.id) }) {
                                    CoverTile(podcast, library.episodes.count { it.podcastId == podcast.id && !it.played }, Modifier.fillMaxWidth().aspectRatio(1f).then(if (target == index && dragging != null) Modifier.border(2.dp, Orange, RoundedCornerShape(6.dp)) else Modifier))
                                    Text(podcast.title, Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, lineHeight = 18.sp)
                                    if (podcast.error != null) TextButton({ repo.scope.launch { repo.refresh(podcast.id) } }, contentPadding = PaddingValues(0.dp)) { Text("Refresh failed · Retry", color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    val downloaded = library.episodes.filter { it.localFile != null }.sortedWith(compareBy<Episode> { it.published }.thenBy { it.id })
                    if (downloaded.isNotEmpty()) {
                        item("downloaded") { Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Text("Downloaded", color = Muted, fontSize = 14.sp); HorizontalDivider(Modifier.padding(start = 12.dp).weight(1f), color = Color(0xFF383B40)) } }
                        items(downloaded, key = { "download:${it.id}" }) { episode -> EpisodeRow(episode, library.podcast(episode.podcastId), true, downloads[episode.id], player, repo, play) }
                    }
                }
            }
            val dragged = library.podcasts.find { it.id == dragging }
            if (dragged != null) {
                val width = bounds[dragged.id]?.width ?: 100f
                Box(Modifier.offset { androidx.compose.ui.unit.IntOffset((dragPosition.x - origin.x - width / 2).toInt(), (dragPosition.y - origin.y - width / 2).toInt()) }.width(with(androidx.compose.ui.platform.LocalDensity.current) { width.toDp() }).graphicsLayer { scaleX = 1.07f; scaleY = 1.07f; shadowElevation = 20f }.zIndex(4f)) { Artwork(dragged.artwork, dragged.title, Modifier.fillMaxWidth().aspectRatio(1f)) }
            }
        }
    }
}
@Composable private fun CoverTile(podcast: Podcast, unplayed: Int, modifier: Modifier) {
    Box(modifier) {
        Artwork(podcast.artwork, podcast.title, Modifier.fillMaxSize())
        if (unplayed > 0) Box(Modifier.align(Alignment.TopEnd).background(Chrome, RoundedCornerShape(bottomStart = 7.dp)).padding(horizontal = 6.dp, vertical = 3.dp).semantics { contentDescription = "$unplayed unplayed episodes" }) { Text(if (unplayed > 99) "99+" else "$unplayed", color = TimeBlue, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
    }
}

@Composable private fun FeedScreen(library: Library, podcast: Podcast, downloads: Map<String, DownloadProgress>, refreshing: Set<String>, player: PlayerSnapshot, repo: PodcastRepository, back: () -> Unit, settings: () -> Unit, play: (Episode) -> Unit) {
    val listState = rememberLazyListState()
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().background(Chrome).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Action(Icons.Outlined.ArrowBack, "Back", onClick = back)
            Text(podcast.title, Modifier.weight(1f).clickable(onClickLabel = "Expand podcast details") { expanded = !expanded }, maxLines = if (expanded) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            Action(if (podcast.hidePlayed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (podcast.hidePlayed) "Show played episodes" else "Hide played episodes") { repo.scope.launch { repo.toggleFilter(podcast.id) } }
            Action(Icons.Outlined.Settings, "Podcast settings", onClick = settings)
        }
        PullToRefreshBox(isRefreshing = podcast.id in refreshing, onRefresh = { repo.scope.launch { repo.refresh(podcast.id) } }, modifier = Modifier.weight(1f)) {
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 20.dp), modifier = Modifier.fillMaxSize()) {
                if (podcast.description.isNotBlank()) item("intro") {
                    Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 16.dp, vertical = 16.dp)) {
                        Text(podcast.description, color = Muted, maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, lineHeight = 20.sp)
                    }
                }
                podcast.error?.let { error -> item("error") { Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) { Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, fontSize = 14.sp); TextButton({ repo.scope.launch { repo.refresh(podcast.id) } }) { Text("Retry") } } } }
                val episodes = library.visibleEpisodes(podcast)
                if (episodes.isEmpty()) item("empty") { Text(if (podcast.hidePlayed && library.episodes.any { it.podcastId == podcast.id }) "No unplayed episodes. Use the eye to show played episodes." else "No audio episodes in this feed yet.", Modifier.padding(20.dp), color = Muted) }
                items(episodes, key = { it.id }) { episode -> EpisodeRow(episode, podcast, false, downloads[episode.id], player, repo, play) }
            }
        }
    }
}

@Composable private fun EpisodeRow(episode: Episode, podcast: Podcast?, mixed: Boolean, download: DownloadProgress?, player: PlayerSnapshot, repo: PodcastRepository, play: (Episode) -> Unit) {
    var expanded by rememberSaveable(episode.id) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val current = player.id == episode.id
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Artwork(episode.artwork ?: podcast?.artwork, episode.title, Modifier.size(48.dp))
            Column(Modifier.weight(1f).clickable(onClickLabel = if (expanded) "Hide episode details" else "Show episode details") { expanded = !expanded }.semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }.padding(top = 1.dp)) {
                Text(episode.title, fontWeight = FontWeight.Medium, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis, fontSize = 16.sp, lineHeight = 21.sp)
                if (mixed) Text(podcast?.title.orEmpty(), Modifier.padding(top = 2.dp), color = Muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!expanded && episode.description.isNotBlank()) Text(episode.description, Modifier.padding(top = 4.dp), color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, lineHeight = 18.sp)
                if (episode.played) Text("Played", Modifier.padding(top = 3.dp), color = Muted, fontSize = 12.sp, lineHeight = 16.sp)
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(96.dp)) {
                if (episode.published > 0) Text(age(episode.published), color = Muted, fontSize = 11.sp, lineHeight = 14.sp)
                val position = if (current) player.position else episode.position
                val total = (if (current) player.duration else null) ?: episode.duration
                total?.let { Text(if (position > 0 && !episode.played) "${duration(position)} / ${duration(it)}" else duration(it), color = TimeBlue, fontSize = 12.sp, lineHeight = 16.sp) }
                Row {
                  when {
                    current || episode.localFile != null -> Action(if (current && player.playing) Icons.Outlined.PauseCircleOutline else Icons.Outlined.PlayCircleOutline, "${if (current && player.playing) "Pause" else "Play"} ${episode.title}", tint = Orange) { play(episode) }
                    download != null -> Action(Icons.Outlined.Close, "Cancel download ${episode.title}") { repo.cancelDownload(episode.id) }
                    else -> Action(Icons.Outlined.Download, "Download ${episode.title}", tint = TimeBlue) { repo.requestDownload(episode.id) }
                  }
                  Box {
                    Action(Icons.Outlined.MoreHoriz, "Episode options ${episode.title}") { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        if (episode.localFile == null) DropdownMenuItem(text = { Text("Stream") }, onClick = { menu = false; play(episode) })
                        DropdownMenuItem(text = { Text(if (episode.played) "Mark unplayed" else "Mark played") }, onClick = { menu = false; repo.scope.launch { repo.markPlayed(episode.id, !episode.played) } })
                        if (episode.localFile != null) DropdownMenuItem(text = { Text("Delete download") }, onClick = { menu = false; repo.scope.launch { repo.deleteDownload(episode.id) } })
                    }
                  }
                }
            }
        }
        if (expanded) Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Hide episode details") { expanded = false }.padding(top = 8.dp)) {
            if (episode.description.isNotBlank()) Text(episode.description, color = Muted, fontSize = 14.sp, lineHeight = 21.sp)
            if (episode.published > 0) Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(episode.published)), Modifier.padding(top = 8.dp), color = TimeBlue, fontSize = 12.sp, lineHeight = 16.sp)
        }
        download?.let { progress ->
            if (progress.total > 0) LinearProgressIndicator(progress = { (progress.bytes.toFloat() / progress.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), color = TimeBlue)
            else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = TimeBlue)
            Text(if (progress.total > 0) "${progress.bytes * 100 / progress.total}% · ${progress.bytes / 1024} / ${progress.total / 1024} KB" else "${progress.bytes / 1024} KB", color = TimeBlue, fontSize = 12.sp)
        }
        episode.downloadError?.let { error -> Row(verticalAlignment = Alignment.CenterVertically) { Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, fontSize = 12.sp); TextButton({ repo.requestDownload(episode.id) }) { Text("Retry") } } }
        if (current && player.error != null) Row(verticalAlignment = Alignment.CenterVertically) { Text(player.error, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, fontSize = 12.sp); TextButton({ play(episode) }) { Text("Retry playback") } }
    }
}
private fun duration(milliseconds: Long): String { val sec = milliseconds / 1000; return if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec % 3600 / 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60) }
private fun age(published: Long): String {
    val days = (System.currentTimeMillis() - published).coerceAtLeast(0) / 86400000
    fun units(count: Long, unit: String) = "$count $unit${if (count == 1L) "" else "s"}"
    return when { days == 0L -> "Today"; days < 7 -> units(days, "day"); days < 30 -> units(days / 7, "week"); days < 365 -> units(days / 30, "month"); else -> units(days / 365, "year") }
}

@Composable private fun SettingsScreen(library: Library, podcastId: String?, repo: PodcastRepository, back: () -> Unit, unsubscribe: (Podcast) -> Unit) {
    val podcast = library.podcast(podcastId.orEmpty())
    val effective = if (podcast == null) library.preferences else library.effective(podcast.id)
    var pendingOrder by remember { mutableStateOf<EpisodeOrder?>(null) }
    var confirmUnsubscribe by remember { mutableStateOf(false) }
    val downloads = library.episodes.count { it.podcastId == podcastId && it.localFile != null }
    val scroll = rememberLazyListState()
    fun speed(value: Float) { repo.scope.launch { if (podcast == null) repo.setPreferences { it.copy(speed = value) } else repo.setOverrides(podcast.id) { it.copy(speed = value) } } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().background(Chrome).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) { Action(Icons.Outlined.ArrowBack, "Back", onClick = back); Text(if (podcast == null) "General settings" else podcast.title, Modifier.weight(1f), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        LazyColumn(state = scroll, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item("speed") {
                SettingLabel("Playback speed", podcast?.overrides?.speed != null, { repo.scope.launch { podcast?.let { repo.setOverrides(it.id) { o -> o.copy(speed = null) } } } })
                SpeedControl(effective.speed, ::speed)
            }
            item("auto") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto-download new episodes", Modifier.weight(1f).padding(end = 12.dp), fontWeight = FontWeight.Medium)
                    Switch(effective.autoDownload, { value -> repo.scope.launch { if (podcast == null) repo.setPreferences { it.copy(autoDownload = value) } else repo.setOverrides(podcast.id) { it.copy(autoDownload = value) } } }, modifier = Modifier.semantics { contentDescription = "Auto-download new episodes" })
                }
                if (podcast?.overrides?.autoDownload != null) DefaultAction("Use default for auto-download") { repo.scope.launch { repo.setOverrides(podcast.id) { it.copy(autoDownload = null) } } }
            }
            item("delete") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Delete finished episodes", Modifier.weight(1f).padding(end = 12.dp), fontWeight = FontWeight.Medium)
                    Switch(effective.deleteFinished, { value -> repo.scope.launch { if (podcast == null) repo.setPreferences { it.copy(deleteFinished = value) } else repo.setOverrides(podcast.id) { it.copy(deleteFinished = value) } } }, modifier = Modifier.semantics { contentDescription = "Delete finished episodes" })
                }
                if (podcast?.overrides?.deleteFinished != null) DefaultAction("Use default for deleting finished episodes") { repo.scope.launch { repo.setOverrides(podcast.id) { it.copy(deleteFinished = null) } } }
            }
            item("sort") {
                SettingLabel("Episode order", podcast?.overrides?.order != null, { repo.scope.launch { podcast?.let { repo.setOverrides(it.id) { o -> o.copy(order = null) } } } })
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    EpisodeOrder.entries.forEachIndexed { index, order -> SegmentedButton(selected = effective.order == order, onClick = {
                        if (effective.order == order) return@SegmentedButton
                        if (podcast != null) repo.scope.launch { repo.setOverrides(podcast.id) { it.copy(order = order) } }
                        else if (library.podcasts.any { it.overrides.order != null }) pendingOrder = order else repo.scope.launch { repo.changeOrder(order, false) }
                    }, shape = SegmentedButtonDefaults.itemShape(index, 2)) { Text(if (order == EpisodeOrder.OLDEST) "Oldest first" else "Newest first") } }
                }
            }
            if (podcast != null) {
                item("bulk") {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Color(0xFF383B40))
                    TextButton({ repo.scope.launch { repo.markAll(podcast.id, true) } }, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 12.dp)) { Text("Mark all played") }
                    TextButton({ repo.scope.launch { repo.markAll(podcast.id, false) } }, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 12.dp)) { Text("Mark all unplayed") }
                }
                item("unsubscribe") { TextButton({ if (downloads > 0) confirmUnsubscribe = true else unsubscribe(podcast) }, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 12.dp)) { Text("Unsubscribe", color = MaterialTheme.colorScheme.error) } }
            }
        }
    }
    pendingOrder?.let { order -> AlertDialog(onDismissRequest = { pendingOrder = null }, title = { Text("Update custom orders too?") }, text = { Text("Some podcasts use their own episode order.") }, confirmButton = { TextButton({ pendingOrder = null; repo.scope.launch { repo.changeOrder(order, true) } }) { Text("Update all") } }, dismissButton = { TextButton({ pendingOrder = null; repo.scope.launch { repo.changeOrder(order, false) } }) { Text("Keep custom") } }) }
    if (confirmUnsubscribe && podcast != null) AlertDialog(onDismissRequest = { confirmUnsubscribe = false }, title = { Text("Unsubscribe from ${podcast.title}?") }, text = { Text("This also deletes $downloads downloaded ${if (downloads == 1) "episode" else "episodes"}.") }, confirmButton = { TextButton({ confirmUnsubscribe = false; unsubscribe(podcast) }) { Text("Unsubscribe", color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton({ confirmUnsubscribe = false }) { Text("Cancel") } })
}
@Composable private fun DefaultAction(label: String, reset: () -> Unit) { TextButton(reset, modifier = Modifier.semantics { contentDescription = label }, contentPadding = PaddingValues(horizontal = 0.dp)) { Text("Use default", fontSize = 12.sp, lineHeight = 16.sp) } }
@Composable private fun SettingLabel(text: String, custom: Boolean, reset: () -> Unit) { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(text, Modifier.weight(1f), fontWeight = FontWeight.Medium); if (custom) DefaultAction("Use default for $text", reset) } }
@Composable private fun QuietSlider(value: Float, change: (Float) -> Unit, finished: () -> Unit, range: ClosedFloatingPointRange<Float>, label: String, modifier: Modifier = Modifier, steps: Int = 0, subtle: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val colors = SliderDefaults.colors(thumbColor = TimeBlue, activeTrackColor = TimeBlue.copy(alpha = if (subtle) .65f else 1f), inactiveTrackColor = Color(0xFF353940), activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent)
    Slider(value = value, onValueChange = change, onValueChangeFinished = finished, valueRange = range, steps = steps, interactionSource = interaction, colors = colors,
        modifier = modifier.heightIn(min = 48.dp).semantics { contentDescription = label },
        thumb = { Box(Modifier.height(48.dp), contentAlignment = Alignment.Center) { SliderDefaults.Thumb(interaction, colors = colors, thumbSize = if (subtle) DpSize(12.dp, 12.dp) else DpSize(16.dp, 16.dp)) } },
        track = { SliderDefaults.Track(it, Modifier.height(if (subtle) 2.dp else 4.dp), colors = colors, thumbTrackGapSize = 0.dp, drawStopIndicator = {}) })
}
@Composable private fun SpeedControl(speed: Float, change: (Float) -> Unit, reset: (() -> Unit)? = null) {
    var preview by remember(speed) { mutableFloatStateOf(speed) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(speedLabel(preview), color = TimeBlue, fontWeight = FontWeight.Medium, modifier = Modifier.widthIn(min = 48.dp))
        QuietSlider(preview, { preview = (it * 4).roundToLong() / 4f }, { change(preview) }, .5f..3f, "Playback speed", Modifier.weight(1f), steps = 9, subtle = true)
        if (reset != null) DefaultAction("Use default for playback speed", reset)
    }
}
private fun speedLabel(speed: Float) = "${java.math.BigDecimal(speed.toString()).stripTrailingZeros().toPlainString()}×"

@Composable private fun MiniPlayer(episode: Episode, podcast: Podcast?, player: PlayerSnapshot, expand: () -> Unit, toggle: () -> Unit) {
    val position = if (player.id == episode.id) player.position else episode.position
    val total = (if (player.id == episode.id) player.duration else null) ?: episode.duration
    Column(Modifier.fillMaxWidth().background(Chrome).navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 72.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(onClickLabel = "Expand player", onClick = expand).semantics { contentDescription = "Expand player" }.padding(start = 12.dp, top = 10.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Artwork(podcast?.artwork ?: episode.artwork, podcast?.title ?: episode.title, Modifier.size(48.dp))
                Column(Modifier.weight(1f)) {
                    Text(episode.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
                    Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(podcast?.title.orEmpty(), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 12.sp, lineHeight = 16.sp)
                        Text(duration(position), color = TimeBlue, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                    if (total != null && total > 0) LinearProgressIndicator(progress = { (position.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(2.dp), color = TimeBlue, trackColor = Color(0xFF353940), drawStopIndicator = {})
                }
            }
            Action(if (player.id == episode.id && player.playing) Icons.Outlined.PauseCircleOutline else Icons.Outlined.PlayCircleOutline, if (player.id == episode.id && player.playing) "Pause" else "Play", Modifier.padding(end = 8.dp).size(52.dp), tint = Orange, onClick = toggle)
        }
    }
}

@Composable private fun FullPlayer(episode: Episode, podcast: Podcast?, speed: Float, player: PlayerSnapshot, collapse: () -> Unit, toggle: () -> Unit, changeSpeed: (Float) -> Unit, retry: () -> Unit, customSpeed: Boolean, resetSpeed: () -> Unit, seekTo: (Long) -> Unit) {
    val total = (if (player.id == episode.id) player.duration else null) ?: episode.duration
    val currentPosition = if (player.id == episode.id) player.position else episode.position
    var seeking by remember { mutableStateOf(false) }
    var preview by remember(episode.id) { mutableFloatStateOf(currentPosition.toFloat()) }
    fun seek(delta: Long) { seekTo((currentPosition + delta).coerceIn(0L, total ?: Long.MAX_VALUE)) }
    Column(Modifier.fillMaxSize().background(Background).pointerInput(Unit) { detectTapGestures {} }) {
        Row(Modifier.fillMaxWidth().background(Chrome), verticalAlignment = Alignment.CenterVertically) { Action(Icons.Outlined.KeyboardArrowDown, "Collapse player", onClick = collapse) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
          val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
          val coverSize = minOf((maxWidth - 48.dp) * .82f, (maxHeight * .30f / fontScale).coerceIn(140.dp, 310.dp))
          Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Artwork(episode.artwork ?: podcast?.artwork, episode.title, Modifier.size(coverSize))
            Text(episode.title, Modifier.fillMaxWidth().padding(top = 20.dp), fontSize = 23.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold)
            Text(podcast?.title.orEmpty(), Modifier.fillMaxWidth().padding(top = 6.dp), color = Muted, fontSize = 15.sp)
            Spacer(Modifier.height(16.dp))
            if (total != null && total > 0) {
                QuietSlider(if (seeking) preview.coerceIn(0f, total.toFloat()) else currentPosition.toFloat().coerceIn(0f, total.toFloat()), { seeking = true; preview = it }, { seekTo(preview.toLong()); seeking = false }, 0f..total.toFloat(), "Episode position", Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(duration(if (seeking) preview.toLong() else currentPosition), color = TimeBlue); Text(duration(total), color = TimeBlue) }
            } else Text(duration(currentPosition), Modifier.fillMaxWidth(), color = TimeBlue)
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) { Action(Icons.Outlined.Replay, "Back 15 seconds", Modifier.size(56.dp)) { seek(-15000) }; Text("−15 s", color = TimeBlue, fontSize = 12.sp) }
                IconButton(toggle, Modifier.size(88.dp)) { Icon(if (player.id == episode.id && player.playing) Icons.Outlined.PauseCircleOutline else Icons.Outlined.PlayCircleOutline, if (player.id == episode.id && player.playing) "Pause" else "Play", Modifier.size(76.dp), tint = Orange) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) { Action(Icons.Outlined.Forward30, "Forward 30 seconds", Modifier.size(56.dp)) { seek(30000) }; Text("+30 s", color = TimeBlue, fontSize = 12.sp) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { TextButton({ seek(-60000) }) { Text("−60 s", color = TimeBlue) }; TextButton({ seek(60000) }) { Text("+60 s", color = TimeBlue) } }
            if (player.buffering) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp), color = TimeBlue)
            player.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp); TextButton(retry) { Text("Retry playback") } }
            SpeedControl(speed, changeSpeed, if (customSpeed) resetSpeed else null)
          }
        }
    }
}

