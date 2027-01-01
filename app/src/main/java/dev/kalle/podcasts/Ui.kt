@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.kalle.podcasts

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

// ---- Artwork -------------------------------------------------------------------------------------

/** Feed or episode art. Without art the title fills the tile, so a cover never shows as a blank. */
@Composable fun Artwork(url: String?, title: String, modifier: Modifier = Modifier, shape: Shape = PodMedium) {
    val cache = LocalContext.current.repository.artworkCache
    // Start from memory synchronously, including when a lazy row is remounted after navigation.
    var bitmap by remember(cache, url) { mutableStateOf(cache.peek(url)) }
    LaunchedEffect(cache, url) {
        if (!url.isNullOrBlank() && bitmap == null) bitmap = cache.load(url)
    }
    BoxWithConstraints(modifier.clip(shape).background(Raised), contentAlignment = Alignment.Center) {
        val art = bitmap
        when {
            art != null -> Image(art.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            maxWidth >= 72.dp -> Text(title, Modifier.padding(10.dp), color = Ink, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 4, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            else -> Text(title.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }.uppercase(), color = TimeBlue, fontSize = (maxWidth.value * .34f).sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
// ---- Player state --------------------------------------------------------------------------------

data class PlayerSnapshot(val id: String? = null, val playing: Boolean = false, val position: Long = 0, val duration: Long? = null, val error: String? = null, val buffering: Boolean = false, val remote: Boolean = false)
@Composable private fun observePlayer(controller: MediaController?): PlayerSnapshot {
    var state by remember { mutableStateOf(PlayerSnapshot()) }
    DisposableEffect(controller) {
        fun update() { state = if (controller == null) PlayerSnapshot() else PlayerSnapshot(controller.currentMediaItem?.mediaId, controller.isPlaying, controller.currentPosition.coerceAtLeast(0), controller.duration.takeIf { it > 0 && it != C.TIME_UNSET }, controller.playerError?.message, controller.playbackState == Player.STATE_BUFFERING, controller.deviceInfo.playbackType == androidx.media3.common.DeviceInfo.PLAYBACK_TYPE_REMOTE) }
        val listener = object : Player.Listener { override fun onEvents(player: Player, events: Player.Events) { update() } }
        controller?.addListener(listener); update()
        onDispose { controller?.removeListener(listener) }
    }
    LaunchedEffect(controller) { while (isActive) { delay(500); controller?.let { state = state.copy(position = it.currentPosition.coerceAtLeast(0), playing = it.isPlaying, duration = it.duration.takeIf { d -> d > 0 && d != C.TIME_UNSET }) } } }
    return state
}

/** Everything an episode row or the player can do to an episode. */
class EpisodeActions(
    val openBlund: (Episode) -> Unit,
    val toggle: (Episode) -> Unit,
    val download: (Episode) -> Unit,
    val cancelDownload: (Episode) -> Unit,
    val deleteDownload: (Episode) -> Unit,
    val setPlayed: (Episode, Boolean) -> Unit,
    val openPodcast: (podcastId: String, episodeId: String?) -> Unit,
)

// ---- App -----------------------------------------------------------------------------------------

internal data class PodcastPositionRequest(val podcast: String, val position: PodcastNotesWire.Position, val token: String = java.util.UUID.randomUUID().toString())

@Composable internal fun PodcastsApp(repo: PodcastRepository, controller: MediaController?, connectionError: String? = null, reconnect: () -> Unit = {}, noteRequest: PodcastPositionRequest? = null, noteHandled: () -> Unit = {}) {
    val library by repo.library.collectAsState()
    val downloads by repo.downloads.collectAsState()
    val storageError by repo.storageError.collectAsState()
    val refreshing by repo.refreshing.collectAsState()
    val sleepTimer by repo.sleepTimer.collectAsState()
    val listeningNotice by repo.listeningNotice.collectAsState()
    val scope = rememberCoroutineScope()
    var route by rememberSaveable { mutableStateOf("home") }
    var fullPlayer by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf<String?>(null) }
    var playbackGroups by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(settings) {
        if (settings != null) { focus.clearFocus(); keyboard?.hide() }
    }
    // An episode the feed should bring into view once (from the player's Go to podcast).
    var focusEpisode by rememberSaveable { mutableStateOf<String?>(null) }
    val holder = rememberSaveableStateHolder()
    val observedPlayer = observePlayer(controller)
    val unreadable by repo.unreadableDownload.collectAsState()
    val player = if (unreadable != null && unreadable == observedPlayer.id && observedPlayer.error != null && !observedPlayer.remote)
        observedPlayer.copy(error = uiText("Buds couldn’t read this download. Retry uses the saved copy.",
            "Buds kunde inte läsa hämtningen. Vid nytt försök används den sparade kopian."))
    else observedPlayer
    val snackbar = remember { SnackbarHostState() }
    // Cancel only our previous success, even if it is still queued behind an Undo.
    var addition by remember { mutableStateOf<Job?>(null) }
    fun announceAddition(message: String) {
        addition?.cancel()
        addition = scope.launch { snackbar.showSnackbar(message) }
    }
    val bulkUndo by repo.bulkUndo.collectAsState()
    LaunchedEffect(bulkUndo) {
        val batch = bulkUndo ?: return@LaunchedEffect
        snackbar.currentSnackbarData?.dismiss()
        val message = if (batch.played) uiText("Marked played", "Markerat som spelat") else uiText("Marked unplayed", "Markerat som ospelat")
        val source = batch.before.keys.firstOrNull()?.let { library.episode(it) }?.let {
            if (batch.before.size == 1) it.title else library.podcast(it.podcastId)?.title
        }
        if (snackbar.showSnackbar(playedNotice("$message · ${batch.before.size}", source), uiText("Undo", "Ångra"), duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed)
            repo.restoreBulk(batch)
        repo.bulkUndo.compareAndSet(batch, null)
    }
    LaunchedEffect(noteRequest?.token, controller) {
        val request = noteRequest ?: return@LaunchedEffect
        val target = repo.library.value.episode(request.position.episodeId)?.takeIf { it.podcastId == request.podcast }
        if (target == null) {
            snackbar.showSnackbar(uiText("This episode is no longer in Buds. Add its podcast feed again to reopen the note.", "Avsnittet finns inte längre i Buds. Lägg till poddens flöde igen för att öppna anteckningen."))
            noteHandled()
            return@LaunchedEffect
        }
        settings = null
        fullPlayer = true
        withContext(Dispatchers.IO) { repo.setPlayed(target.id, false, request.position.positionMs); repo.select(target.id) }
        if (controller != null) {
            repo.playback?.openNote(target.id, request.position.positionMs) ?: return@LaunchedEffect
            withContext(Dispatchers.IO) { repo.savePosition(target.id, request.position.positionMs, target.duration) }
            noteHandled()
        }
    }
    var pendingPlay by remember { mutableStateOf<String?>(null) }
    // The newest played/unplayed action per episode owns its Undo; older snackbars resolve to nothing.
    val generations = remember { mutableMapOf<String, Int>() }
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(lifecycle) { lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { repo.scope.launch { repo.refreshAll(true) }; while (isActive) { delay(5 * 60 * 1000); repo.refreshAll(true) } } }
    fun play(episode: Episode) {
        if (controller == null) {
            pendingPlay = episode.id
            return
        }
        repo.playback?.play(episode.id)
    }
    LaunchedEffect(controller, pendingPlay) {
        if (controller != null) pendingPlay?.let { id ->
            pendingPlay = null
            repo.library.value.episode(id)?.let { play(it) }
        }
    }
    val context = LocalContext.current
    var blundEpisode by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(controller, blundEpisode) {
        val id = blundEpisode ?: return@LaunchedEffect
        if (controller != null) {
            blundEpisode = null
            context.openBlund { repo.playback?.play(id) }
        }
    }
    val actions = remember(controller, player.id, player.playing) {
        EpisodeActions(
            openBlund = { blundEpisode = it.id },
            toggle = { episode -> if (player.id == episode.id && player.playing) controller?.pause() else play(episode) },
            download = { episode -> repo.scope.launch { repo.downloadToListen(episode.id) } },
            cancelDownload = { episode -> repo.cancelDownload(episode.id) },
            deleteDownload = { episode -> repo.scope.launch { repo.deleteDownload(episode.id) } },
            setPlayed = { episode, played ->
                val generation = (generations[episode.id] ?: 0) + 1
                generations[episode.id] = generation
                scope.launch {
                    if (!played) { withContext(Dispatchers.IO) { repo.setPlayed(episode.id, false) }; return@launch }
                    // Delete-finished waits for the Undo window, so a stray swipe never costs a download.
                    val removes = episode.localFile != null && repo.library.value.effective(episode.podcastId).deleteFinished
                    withContext(Dispatchers.IO) { repo.markPlayedLater(episode.id) }
                    snackbar.currentSnackbarData?.dismiss()
                    var undone = false
                    val message = if (removes) uiText("Marked played · download removed", "Markerat som spelat · hämtning borttagen") else uiText("Marked played", "Markerat som spelat")
                    try { undone = snackbar.showSnackbar(playedNotice(message, episode.title), uiText("Undo", "Ångra"), duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed }
                    finally { if (generations[episode.id] == generation) repo.scope.launch { repo.settlePlayed(episode.id, undone, episode.position) } }
                }
            },
            openPodcast = { podcastId, episodeId -> focusEpisode = episodeId; fullPlayer = false; route = "feed:$podcastId" },
        )
    }
    BackHandler(route != "home") { route = "home" }
    val selected = library.episode(library.selectedEpisode)
    var returnPoint by remember(selected?.id, selected?.played) { mutableStateOf<Long?>(null) }
    // A real episode, not the silent headphone-ready clip or a One Breath warning.
    val audioStatus = AudioStatus(rememberHeadphonesConnected(), player.playing && !player.remote && library.episode(player.id) != null)
    var miniHeight by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(modifier = Modifier.imePadding(), containerColor = Background, contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),
        snackbarHost = { SnackbarHost(snackbar) { Snackbar(it, shape = PodMedium, containerColor = Raised, contentColor = Ink, actionColor = Orange) } },
        bottomBar = {
            if (!fullPlayer) selected?.let { episode ->
                Box(Modifier.onSizeChanged { miniHeight = it.height }.then(if (settings != null) Modifier.clearAndSetSemantics {} else Modifier)) {
                    MiniPlayer(episode, library.podcast(episode.podcastId), player, { fullPlayer = true }, { actions.toggle(episode) }, listeningNotice,
                        openPodcast = library.podcast(episode.podcastId)?.let { p -> { actions.openPodcast(p.id, episode.id) } },
                        sleepTimer = sleepTimer)
                }
            }
        }
    ) { padding ->
      CompositionLocalProvider(LocalAudioStatus provides audioStatus) {
      Box(Modifier.fillMaxSize()) {
        // Expanding the player must not enlarge the list behind it. At the end of a
        // list even one larger measure pass scrolls the last rows back up the viewport.
        val browsingPadding = if (fullPlayer && miniHeight > 0) PaddingValues(bottom = with(LocalDensity.current) { miniHeight.toDp() }) else padding
        Box(Modifier.fillMaxSize().padding(browsingPadding).consumeWindowInsets(browsingPadding)) {
            var dismissedReadError by remember { mutableStateOf(false) }
            storageError?.let { error ->
                val retry = { dismissedReadError = false; repo.scope.launch { repo.retryStorageRead() }; Unit }
                if (!dismissedReadError) AlertDialog(
                    onDismissRequest = { dismissedReadError = true },
                    title = { Text(uiText("Saved library needs attention", "Kontrollera det sparade biblioteket")) }, text = { Text(error) },
                    confirmButton = { TextButton(retry) { Text(uiText("Retry", "Försök igen")) } },
                    dismissButton = { TextButton({ dismissedReadError = true }) { Text(uiText("Close", "Stäng")) } })
                else LaunchedEffect(error) {
                    if (snackbar.showSnackbar(uiText("Library writes are paused", "Inga ändringar sparas i biblioteket just nu"), uiText("Retry", "Försök igen"), duration = SnackbarDuration.Indefinite) == SnackbarResult.ActionPerformed) retry()
                }
            }
            Box(Modifier.fillMaxSize().then(if (fullPlayer || settings != null) Modifier.clearAndSetSemantics {} else Modifier)) {
              holder.SaveableStateProvider(route) {
                when {
                    route == "home" -> HomeScreen(library, downloads, refreshing, player, repo, actions, { route = "feed:$it" }, { settings = "general" }, ::announceAddition, active = settings == null && !fullPlayer)
                    else -> library.podcast(route.substringAfter(':'))?.let { podcast -> FeedScreen(library, podcast, downloads, refreshing, player, repo, actions, { route = "home" }, { settings = podcast.id }, focusEpisode, active = settings == null && !fullPlayer) { focusEpisode = null } } ?: LaunchedEffect(Unit) { route = "home" }
                }
              }
            }
        }
        // Full screen, over the bars' areas too: it handles the status and navigation bars itself.
        Box(Modifier.fillMaxSize().then(if (settings != null) Modifier.clearAndSetSemantics {} else Modifier)) {
        if (fullPlayer) selected?.let { episode ->
            key(episode.id) {
                FullPlayer(
                    episode = episode,
                    podcast = library.podcast(episode.podcastId),
                    speed = library.effective(episode.podcastId).speed,
                    defaultSpeed = library.preferences.speed,
                    customSpeed = library.podcast(episode.podcastId)?.overrides?.speed != null,
                    player = player,
                    listeningNotice = listeningNotice,
                    download = downloads[episode.id],
                    returnPoint = returnPoint, changeReturnPoint = { if (controller != null) returnPoint = it },
                    sleepTimer = sleepTimer,
                    changeSleepTimer = { repo.changeSleepTimer?.invoke(it) },
                    timerAvailable = controller != null && player.id == episode.id,
                    sleepFinish = if (controller != null && player.id == episode.id && !player.playing)
                        library.sleepFinish() else null,
                    finishSleepStop = { repo.finishSleepStop?.invoke(it) },
                    actions = actions,
                    deleteDownload = {
                        if (pendingPlay == episode.id) pendingPlay = null
                        if (blundEpisode == episode.id) blundEpisode = null
                        repo.scope.launch {
                            repo.deleteFromPlayer(episode.id)
                            withContext(Dispatchers.Main) {
                                if (fullPlayer && repo.library.value.selectedEpisode == null)
                                    actions.openPodcast(episode.podcastId, null)
                            }
                        }
                    },
                    collapse = { fullPlayer = false },
                    changeSpeed = { speed -> scope.launch(Dispatchers.IO) { repo.setOverrides(episode.podcastId) { it.copy(speed = speed) } } },
                    resetSpeed = { scope.launch(Dispatchers.IO) { repo.setOverrides(episode.podcastId) { it.copy(speed = null) } } },
                    openSettings = { settings = episode.podcastId },
                    retry = { play(episode) },
                    seekTo = { position -> if (controller != null) repo.playback?.seekEpisode(episode.id, position) },
                    skipBy = { delta -> if (controller != null) repo.playback?.skipEpisode(episode.id, delta) else null }
                )
            }
            }
        }
        // After the mounted feed/home handlers, but before settings' own handlers: Back preserves
        // feed selection/RSS drafts and can first cancel a group-transfer selection.
        BackHandler(settings != null || fullPlayer) {
            if (playbackGroups) playbackGroups = false
            else if (settings != null) settings = null
            else fullPlayer = false
        }
        settings?.let { target ->
            val close = { settings = null; playbackGroups = false }
            // Keep the browsing/player surface mounted and visible at the left. This layer consumes
            // outside taps, so dismissing never also operates the underlying content.
            Box(Modifier.fillMaxSize().clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClickLabel = uiText("Close settings", "Stäng inställningar"), onClick = close))
            // Use the measured bottom bar height, including playback notices, so settings and
            // playback groups scroll above the mini player. Consume it before applying any
            // remaining navigation inset (also needed when settings opens over the full player).
            Surface(Modifier.fillMaxSize().padding(start = 28.dp, bottom = padding.calculateBottomPadding())
                .consumeWindowInsets(padding).navigationBarsPadding().shadow(16.dp), color = Background) {
                if (playbackGroups) holder.SaveableStateProvider("playback-groups:$target") { PlaybackGroupsScreen(library, repo, { playbackGroups = false }, close, target.takeUnless { it == "general" }) }
                else holder.SaveableStateProvider("settings:$target") { SettingsScreen(library, target.takeUnless { it == "general" }, repo, close, { playbackGroups = true }, { podcast ->
                    val index = library.podcasts.indexOf(podcast); val episodes = library.episodes.filter { it.podcastId == podcast.id }
                    close(); fullPlayer = false; route = "home"
                    scope.launch { withContext(Dispatchers.IO) { repo.unsubscribe(podcast.id) }; if (episodes.none { it.localFile != null }) { if (snackbar.showSnackbar((if (AppLanguage.swedish) "Prenumerationen på ${podcast.title} har avslutats" else "Unsubscribed from ${podcast.title}"), uiText("Undo", "Ångra"), duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) withContext(Dispatchers.IO) { repo.restoreSubscription(podcast, episodes, index) } } }
                }) }
            }
        }
        // Above the full player too: without a connection its controls do nothing, so recovery must stay reachable.
        if (connectionError != null) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = padding.calculateBottomPadding()).fillMaxWidth().background(Chrome).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(connectionError, Modifier.weight(1f), color = Danger); TextButton(reconnect) { Text(uiText("Retry player", "Anslut spelaren igen"), color = Orange) }
        }
      }
      }
    }
}

private fun playedNotice(message: String, source: String?): String {
    val title = source?.replace('\n', ' ')?.trim()?.takeIf { it.isNotEmpty() } ?: return message
    val shortTitle = if (title.length > 40) title.take(39).trimEnd() + "…" else title
    return "$shortTitle · $message"
}

/** The near-black bar at the top of every screen, running up under the status bar. */
@Composable fun TopBar(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().background(Chrome).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable private fun Refreshing(refreshing: Boolean, onRefresh: () -> Unit, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = modifier, state = state,
        indicator = { PullToRefreshDefaults.Indicator(state = state, isRefreshing = refreshing, modifier = Modifier.align(Alignment.TopCenter), containerColor = Raised, color = Orange) },
        content = content)
}

// ---- Home ----------------------------------------------------------------------------------------

@Composable private fun HomeScreen(library: Library, downloads: Map<String, DownloadProgress>, refreshing: Set<String>, player: PlayerSnapshot, repo: PodcastRepository, actions: EpisodeActions, openFeed: (String) -> Unit, openSettings: () -> Unit, message: (String) -> Unit, active: Boolean) {
    val scope = rememberCoroutineScope()
    val state = rememberLazyListState()
    val titleCutoffs = remember { mutableStateMapOf<String, TitleCutoff>() }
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
    val playingPodcast = if (player.playing) library.episode(player.id)?.podcastId else null
    val downloaded = remember(library.episodes) { library.downloaded() }
    val sharedTitles = remember(downloaded) { downloaded.titlesSharedAcrossShows() }
    fun add() {
        if (busy) return
        busy = true; error = null
        scope.launch {
            try {
                val normalized = withContext(Dispatchers.IO) { FeedNetwork.validatedUrl(url) }
                val existing = library.podcasts.find { it.url == normalized }
                val id = withContext(Dispatchers.IO) { repo.subscribe(url) }
                url = ""
                if (existing != null) {
                    focus.clearFocus()
                    message(uiText("Already added", "Redan tillagd"))
                    openFeed(id)
                }
                else {
                    message((if (AppLanguage.swedish) "Lade till ${repo.library.value.podcast(id)?.title.orEmpty()}" else "Added ${repo.library.value.podcast(id)?.title.orEmpty()}"))
                    state.animateScrollToItem((repo.library.value.podcasts.lastIndex / 3).coerceAtLeast(0))
                }
            } catch (e: Exception) { error = e.message ?: uiText("Could not add this feed.", "Det gick inte att lägga till flödet.") }
            finally { busy = false }
        }
    }
    BackHandler(adding && active) { adding = false; focus.clearFocus() }
    Column(Modifier.fillMaxSize()) {
        TopBar {
            // While the field is open the + becomes its close: one control, never both.
            if (adding) Tool(Mark.Close, uiText("Close add podcast", "Stäng Lägg till podd"), glyph = 22.dp) { adding = false; url = ""; error = null; focus.clearFocus() }
            else Tool(Mark.Add, uiText("Add podcast", "Lägg till podd"), glyph = 30.dp) { adding = true }
            Buds()
            Spacer(Modifier.weight(1f))
            Tool(Mark.Settings, uiText("General settings", "Allmänna inställningar"), onClick = openSettings)
        }
        if (adding) {
            // Home is remounted after a show visit. Only a keyboard actually hidden
            // while editing this empty field should suppress the return autofocus.
            var dismissed by rememberSaveable { mutableStateOf(false) }
            var focused by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { if (!dismissed || url.isNotEmpty()) requester.requestFocus() }
            val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value == Lifecycle.State.RESUMED
            if (focused && active && resumed && LocalWindowInfo.current.isWindowFocused && !busy && url.isEmpty()) {
                val ime = WindowInsets.ime
                val density = LocalDensity.current
                LaunchedEffect(ime, density) {
                    var wasVisible = false
                    snapshotFlow { ime.getBottom(density) > 0 }.collect { visible ->
                        if (visible || wasVisible) dismissed = !visible
                        wasVisible = visible
                    }
                }
            }
            Column(Modifier.fillMaxWidth().background(Chrome).padding(start = 14.dp, end = 6.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(url, { url = it; error = null; dismissed = false }, placeholder = { Text(uiText("RSS feed URL", "RSS-flödets adress"), color = Muted) }, singleLine = true, shape = PodMedium,
                        modifier = Modifier.weight(1f).focusRequester(requester).onFocusChanged { focused = it.isFocused },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { add() }), isError = error != null, readOnly = busy,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Orange, unfocusedBorderColor = Hairline, cursorColor = Orange, focusedContainerColor = Background, unfocusedContainerColor = Background))
                    TextButton({ add() }, enabled = !busy && url.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp), shape = PodSmall) { if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Orange, strokeWidth = 2.dp) else Text(uiText("Add", "Lägg till"), color = if (url.isNotBlank()) Orange else Muted, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                }
                error?.let { Text(storedErrorText(it), Modifier.padding(top = 6.dp, end = 8.dp), color = Danger, fontSize = 14.sp) }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { origin = it.boundsInRoot().topLeft }) {
            Refreshing(refreshing.isNotEmpty(), { if (dragging == null) repo.scope.launch { repo.refreshAll() } }, Modifier.fillMaxSize()) {
                LazyColumn(state = state, userScrollEnabled = dragging == null, contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp), modifier = Modifier.fillMaxSize().pointerInput(library.podcasts.map { it.id }) {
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
                    if (library.podcasts.isEmpty() && !adding) item("empty") {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            BeanMark(Modifier.size(132.dp))
                            Text(uiText("Add a podcast by its RSS feed URL.", "Lägg till en podd med adressen till RSS-flödet."), Modifier.padding(top = 20.dp), color = Muted, fontSize = 16.sp, textAlign = TextAlign.Center)
                            TextButton({ adding = true }, Modifier.padding(top = 6.dp), shape = PodSmall) { Text(uiText("Add podcast", "Lägg till podd"), color = Orange, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                        }
                    }
                    items(library.podcasts.chunked(3), key = { row -> row.joinToString { it.id } }) { row ->
                        // Covers, the Downloaded label, row art and the mini player's cover share one 16dp edge.
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { podcast ->
                                val index = library.podcasts.indexOf(podcast)
                                val unplayed = library.episodes.count { it.podcastId == podcast.id && !it.played }
                                DisposableEffect(podcast.id) { onDispose { bounds.remove(podcast.id) } }
                                CoverTile(podcast, unplayed, playing = podcast.id == playingPodcast, retry = { repo.scope.launch { repo.refresh(podcast.id) } },
                                    modifier = Modifier.weight(1f).padding(bottom = 8.dp).aspectRatio(1f).onGloballyPositioned { bounds[podcast.id] = it.boundsInRoot() }
                                        .alpha(if (dragging == podcast.id) .25f else 1f)
                                        .then(if (target == index && dragging != null) Modifier.border(2.dp, Orange, CoverShape) else Modifier)
                                        .clip(CoverShape)
                                        .semantics {
                                            contentDescription = "${podcast.title}${if (unplayed > 0) (if (AppLanguage.swedish) ", $unplayed ospelade" else ", $unplayed unplayed") else ""}${if (podcast.error != null) uiText(", refresh failed", ", uppdateringen misslyckades") else ""}"
                                            customActions = listOfNotNull(if (index > 0) CustomAccessibilityAction(uiText("Move earlier", "Flytta upp")) { repo.scope.launch { repo.reorder(podcast.id, index - 1) }; true } else null, if (index < library.podcasts.lastIndex) CustomAccessibilityAction(uiText("Move later", "Flytta ned")) { repo.scope.launch { repo.reorder(podcast.id, index + 1) }; true } else null)
                                        }
                                        .clickable(onClickLabel = uiText("Open podcast", "Öppna podd")) { openFeed(podcast.id) })
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    if (downloaded.isNotEmpty()) {
                        item("downloaded") {
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .semantics { stateDescription = if (library.downloadsExpanded) uiText("Expanded", "Utfälld") else uiText("Collapsed", "Hopfälld") }
                                .clickable(role = Role.Button, onClickLabel = if (library.downloadsExpanded) uiText("Hide downloaded episodes", "Dölj hämtade avsnitt") else uiText("Show downloaded episodes", "Visa hämtade avsnitt")) {
                                    repo.scope.launch { repo.toggleDownloads() }
                                }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(uiText("Downloaded", "Hämtade"), color = Muted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                GroupRule(Modifier.padding(horizontal = 10.dp).weight(1f).height(8.dp))
                                Glyph(Mark.Collapse, Muted, Modifier.rotate(if (library.downloadsExpanded) 0f else -90f))
                            }
                        }
                        if (library.downloadsExpanded) itemsIndexed(downloaded, key = { _, e -> "download:${e.id}" }) { index, episode ->
                            SwipeRow(episode, actions) { EpisodeRow(episode, library.podcast(episode.podcastId), downloads[episode.id], player, actions,
                                includeShowInActions = episode.title in sharedTitles,
                                part = downloaded.neighboringPart(index), titleCutoffs = titleCutoffs,
                                list = state, rowKey = "download:${episode.id}", hasPlayer = library.selectedEpisode != null) }
                        }
                    }
                }
            }
            val dragged = library.podcasts.find { it.id == dragging }
            if (dragged != null) {
                val width = bounds[dragged.id]?.width ?: 100f
                Box(Modifier.offset { IntOffset((dragPosition.x - origin.x - width / 2).toInt(), (dragPosition.y - origin.y - width / 2).toInt()) }.width(with(LocalDensity.current) { width.toDp() }).graphicsLayer { scaleX = 1.07f; scaleY = 1.07f; rotationZ = -2f }.shadow(20.dp, CoverShape).zIndex(4f)) { Artwork(dragged.artwork, dragged.title, Modifier.fillMaxWidth().aspectRatio(1f), CoverShape) }
            }
        }
    }
}

/**
 * A podcast cover. The unplayed count sits in a notch cut from the cover's square top corner;
 * while one of its episodes plays, the icon's talking bean sits in the opposite square corner.
 */
@Composable private fun CoverTile(podcast: Podcast, unplayed: Int, playing: Boolean, retry: () -> Unit, modifier: Modifier) {
    Box(modifier) {
        Artwork(podcast.artwork, podcast.title, Modifier.fillMaxSize(), CoverShape)
        if (unplayed > 0) Box(Modifier.align(Alignment.TopEnd).background(Background, CountNotch).padding(start = NotchEar + 7.dp, end = 3.dp, bottom = NotchEar + 4.dp)) {
            Text(if (unplayed > 99) "99+" else "$unplayed", color = TimeBlue, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, style = Figures)
        }
        if (playing || podcast.error != null) Row(Modifier.align(Alignment.BottomStart).background(Background, StatusNotch).padding(top = NotchEar, end = NotchEar), verticalAlignment = Alignment.CenterVertically) {
            if (playing) SoundWaves(true, Modifier.padding(start = 2.dp, end = 5.dp, top = 5.dp, bottom = 1.dp).size(17.dp))
            // The failure notch is its own Retry; the cover itself still opens the feed with the full error.
            if (podcast.error != null) Box(Modifier.size(32.dp).clip(PodSmall).clickable(onClickLabel = uiText("Retry refresh", "Försök uppdatera igen"), role = androidx.compose.ui.semantics.Role.Button, onClick = retry), contentAlignment = Alignment.Center) { Glyph(Mark.Warning, Danger, Modifier.size(16.dp)) }
        }
    }
}

// ---- Feed ----------------------------------------------------------------------------------------

@Composable private fun FeedScreen(library: Library, podcast: Podcast, downloads: Map<String, DownloadProgress>, refreshing: Set<String>, player: PlayerSnapshot, repo: PodcastRepository, actions: EpisodeActions, back: () -> Unit, settings: () -> Unit, focus: String?, active: Boolean, focused: () -> Unit) {
    val listState = rememberLazyListState()
    val titleCutoffs = remember { mutableStateMapOf<String, TitleCutoff>() }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var selection by rememberSaveable { mutableStateOf(emptyList<String>()) }
    // Keep selection through settings, reordering and refresh; IDs are always scoped to this podcast.
    val selectionSet = selection.toSet()
    val selected = library.episodes.filter { it.podcastId == podcast.id && it.id in selectionSet }
    val selectedIds = selected.map { it.id }.toSet()
    // An individually marked row stays inspectable for as long as it is a bulk target.
    val episodes = library.visibleEpisodes(podcast, selectedIds, player.id.takeIf { player.error != null })
    val selecting = selected.isNotEmpty()
    var selectionMenu by remember { mutableStateOf(false) }
    var pendingAction by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    fun toggleSelection(id: String) {
        // Entering or leaving selection re-wraps rows without art; keep the touched one under the finger.
        if ((selectedIds - id).isEmpty()) listState.holdRow(id)
        selection = if (id in selectedIds) selection - id else selection + id
    }
    fun execute(action: String, ids: Set<String>) {
        val confirmed = pendingAction == action
        repo.scope.launch {
            when (action) {
                "delete" -> repo.deleteSelectedDownloads(ids)
                "played" -> repo.markSelected(ids, true, allowCleanup = confirmed)
                "unplayed" -> repo.markSelected(ids, false)
                "download" -> ids.forEach { id ->
                    if (repo.library.value.episode(id)?.localFile == null && id !in repo.downloads.value) repo.downloadToListen(id)
                }
            }
        }
        selection = selection.filterNot { it in ids }
        pendingAction = null
    }
    fun bulk(action: String) {
        selectionMenu = false
        val removesFiles = selected.any { it.localFile != null && (action == "delete" || action == "played" && library.effective(it.podcastId).deleteFinished) }
        if (removesFiles) { pendingIds = selectedIds.toList(); pendingAction = action }
        else execute(action, selectedIds)
    }
    BackHandler(selecting && active) { selection = emptyList(); selectionMenu = false }
    val density = LocalDensity.current
    val heroGone by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > with(density) { 60.dp.toPx() } } }
    val titleAlpha by animateFloatAsState(if (heroGone) 1f else 0f, label = "title")
    val allSelected = episodes.isNotEmpty() && episodes.all { it.id in selectedIds }
    LaunchedEffect(focus) {
        val index = episodes.indexOfFirst { it.id == focus }
        val header = 1 + (if (podcast.error != null) 1 else 0)
        if (focus != null) { if (index >= 0) listState.scrollToItem(index + header); focused() }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar {
            Tool(if (selecting) Mark.Close else Mark.Back, if (selecting) uiText("Clear selection", "Rensa markering") else uiText("Back", "Tillbaka")) { if (selecting) selection = emptyList() else back() }
            Buds()
            // The title joins the bar once the cover has scrolled away.
            if (selecting) SelectionCount(selected.size, Modifier.weight(1f).padding(horizontal = 4.dp))
            else Text(podcast.title, Modifier.weight(1f).padding(horizontal = 4.dp).graphicsLayer { alpha = titleAlpha }, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            if (episodes.isNotEmpty()) {
                val label = if (allSelected) uiText("Deselect all episodes", "Avmarkera alla avsnitt") else uiText("Select all episodes", "Markera alla avsnitt")
                @Suppress("DEPRECATION")
                TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                    tooltip = { PlainTooltip(containerColor = Raised, contentColor = Ink, shape = PodSmall) { Text(label) } }, state = rememberTooltipState()) {
                    TriStateCheckbox(state = if (allSelected) ToggleableState.On else if (selecting) ToggleableState.Indeterminate else ToggleableState.Off,
                        onClick = { selection = if (allSelected) emptyList() else (selectedIds + episodes.map { it.id }).toList() },
                        modifier = Modifier.size(48.dp).semantics { contentDescription = label },
                        colors = CheckboxDefaults.colors(checkedColor = Orange, checkmarkColor = Chrome, uncheckedColor = Muted))
                }
            }
            if (selecting) Box {
                Tool(Mark.More, uiText("Selected episode actions", "Åtgärder för markerade avsnitt")) { selectionMenu = true }
                DropdownMenu(selectionMenu, { selectionMenu = false }) {
                    if (selected.any { it.localFile != null || it.id in downloads }) MenuItem(uiText("Delete all selected", "Ta bort alla markerade"), danger = true) { bulk("delete") }
                    MenuItem(uiText("Mark as played", "Markera som spelat")) { bulk("played") }
                    MenuItem(uiText("Mark as unplayed", "Markera som ospelat")) { bulk("unplayed") }
                    if (selected.any { it.localFile == null && it.id !in downloads }) MenuItem(uiText("Download", "Hämta")) { bulk("download") }
                }
            } else Tool(if (podcast.hidePlayed) Mark.EyeOff else Mark.Eye, if (podcast.hidePlayed) uiText("Show played episodes", "Visa spelade avsnitt") else uiText("Hide played episodes", "Dölj spelade avsnitt")) { repo.scope.launch { repo.toggleFilter(podcast.id) } }
            Tool(Mark.Settings, uiText("Podcast settings", "Poddinställningar"), onClick = settings)
        }
        Row(Modifier.weight(1f).fillMaxWidth()) {
          Refreshing(podcast.id in refreshing, { repo.scope.launch { repo.refresh(podcast.id) } }, Modifier.weight(1f).fillMaxHeight()) {
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp), modifier = Modifier.fillMaxSize()) {
                item("hero") { FeedHero(podcast, expanded) { expanded = !expanded } }
                podcast.error?.let { error -> item("error") {
                    Row(Modifier.padding(start = 16.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Glyph(Mark.Warning, Danger, Modifier.size(18.dp))
                        LibraryError(
                            libraryFailure(error, uiText("Couldn’t refresh this podcast", "Det gick inte att uppdatera podden")),
                            Modifier.weight(1f).padding(start = 8.dp), fontSize = 14.sp,
                        ) { repo.scope.launch { repo.refresh(podcast.id) } }
                    }
                } }
                if (episodes.isEmpty()) item("empty") { Text(if (podcast.hidePlayed && library.episodes.any { it.podcastId == podcast.id }) uiText("No unplayed episodes. The eye shows played ones.", "Inga ospelade avsnitt. Tryck på ögat för att visa spelade avsnitt.") else uiText("No audio episodes in this feed yet.", "Det finns inga ljudavsnitt i flödet ännu."), Modifier.padding(20.dp), color = Muted, fontSize = 15.sp) }
                itemsIndexed(episodes, key = { _, e -> e.id }) { index, episode ->
                    val row: @Composable () -> Unit = {
                        EpisodeRow(episode, podcast, downloads[episode.id], player, actions,
                            part = episodes.neighboringPart(index), titleCutoffs = titleCutoffs,
                            selecting = selecting, selected = episode.id in selectedIds,
                            list = listState, hasPlayer = library.selectedEpisode != null,
                            toggleSelection = { toggleSelection(episode.id) },
                            selectRange = { above ->
                                if (!selecting) listState.holdRow(episode.id)
                                selection = (selectedIds + episodeRange(episodes, episode.id, above)).toList()
                            },
                            // The show's cover already hangs at the top; only art of an episode's own earns a place here.
                            sharedArt = episode.artwork.isNullOrBlank() || episode.artwork == podcast.artwork)
                    }
                    SwipeRow(episode, actions, enabled = !selecting, content = row)
                }
            }
          }
          if (episodes.size > 50) EpisodeScrollbar(listState, Modifier.fillMaxHeight())
        }
    }
    pendingAction?.let { action ->
        val targets = library.episodes.filter { it.id in pendingIds }
        val removed = targets.count { it.localFile != null && (action == "delete" || library.effective(it.podcastId).deleteFinished) }
        AlertDialog(onDismissRequest = { pendingAction = null },
            title = { Text(if (action == "delete") uiText("Delete selected downloads?", "Ta bort markerade hämtningar?") else uiText("Mark selected episodes played?", "Markera valda avsnitt som spelade?")) },
            text = { Text((if (AppLanguage.swedish) "${if (removed == 1) "Ett hämtat avsnitt tas bort" else "$removed hämtade avsnitt tas bort"}. Avsnitten finns kvar i podden." else "${if (removed == 1) "This deletes 1 downloaded episode" else "This deletes $removed downloaded episodes"}. Episodes stay in the podcast.")) },
            confirmButton = { TextButton({ execute(action, pendingIds.toSet()) }) { Text(if (action == "delete") uiText("Delete downloads", "Ta bort hämtningar") else uiText("Mark played", "Markera som spelat"), color = if (action == "delete") Danger else Orange) } },
            dismissButton = { TextButton({ pendingAction = null }) { Text(uiText("Cancel", "Avbryt"), color = Ink) } })
    }
}

@Composable private fun SelectionCount(count: Int, modifier: Modifier) {
    val label = if (AppLanguage.swedish) "$count ${if (count == 1) "markerat" else "markerade"}" else "$count selected"
    val style = LocalTextStyle.current.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.clearAndSetSemantics { contentDescription = label }) {
        val fits = measurer.measure(label, style, maxLines = 1, softWrap = false).size.width <= constraints.maxWidth
        Text(if (fits) label else count.toString(), style = style, maxLines = 1)
    }
}

/** How far the top bar's black runs down behind a cover hanging from it, in a feed and in the full player. */
internal val HangBand = 24.dp

/** The cover hangs from the bar; title and the start of the description beside it. Tap to read it all, full width below. */
@Composable private fun FeedHero(podcast: Podcast, expanded: Boolean, toggle: () -> Unit) {
    val described = podcast.description.isNotBlank()
    val label = if (expanded) uiText("Show less", "Visa mindre") else uiText("Show full description", "Visa hela beskrivningen")
    Box(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Box(Modifier.fillMaxWidth().height(HangBand).background(Chrome))
        Column {
            Row(Modifier.padding(horizontal = 16.dp)) {
                Artwork(podcast.artwork, podcast.title, Modifier.size(116.dp).shadow(14.dp, CoverShape), CoverShape)
                // Starts below the band, so no line of text straddles its edge.
                Column(Modifier.weight(1f).padding(start = 14.dp, top = HangBand + 2.dp).heightIn(min = 90.dp), verticalArrangement = Arrangement.Bottom) {
                    Text(podcast.title, fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (described && !expanded) Text(podcast.description, Modifier.fillMaxWidth().clickable(onClickLabel = label, onClick = toggle).padding(vertical = 4.dp),
                        color = Muted, maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, lineHeight = 19.sp)
                }
            }
            if (described && expanded) Text(podcast.description, Modifier.fillMaxWidth().clickable(onClickLabel = label, onClick = toggle).padding(horizontal = 16.dp, vertical = 10.dp),
                color = Muted, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
}

// ---- Episode row ---------------------------------------------------------------------------------

/** Swipe a row toward the start to mark it played (or unplayed). The row's own controls stay as they are. */
@Composable private fun SwipeRow(episode: Episode, actions: EpisodeActions, enabled: Boolean = true, content: @Composable () -> Unit) {
    var offset by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(1) }
    val label = if (episode.played) uiText("Mark unplayed", "Markera som ospelat") else uiText("Mark played", "Markera som spelat")
    val armed = -offset > width * .32f
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(armed) { if (armed) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    Box(Modifier.fillMaxWidth().onSizeChanged { width = it.width }.clipToBounds().semantics { customActions = if (enabled) listOf(CustomAccessibilityAction(label) { actions.setPlayed(episode, !episode.played); true }) else emptyList() }) {
        if (offset < 0f) Row(Modifier.matchParentSize().background(Raised).padding(end = 22.dp), horizontalArrangement = Arrangement.Absolute.Right, verticalAlignment = Alignment.CenterVertically) {
            Glyph(Mark.Check, if (armed) Orange else Muted, Modifier.size(20.dp))
            Text(label, Modifier.padding(start = 8.dp), color = if (armed) Ink else Muted, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.offset { IntOffset(offset.roundToInt(), 0) }.background(Background).draggable(
            enabled = enabled,
            orientation = Orientation.Horizontal,
            state = rememberDraggableState { delta -> offset = (offset + delta).coerceIn(-width.toFloat(), 0f) },
            onDragStopped = { velocity ->
                if (-offset > width * .32f || velocity < -2600f) {
                    actions.setPlayed(episode, !episode.played)
                    animate(offset, -width.toFloat()) { value, _ -> offset = value }
                    // The row may stay (played rows shown, or the Downloaded list); bring it back.
                    animate(offset, 0f) { value, _ -> offset = value }
                } else animate(offset, 0f) { value, _ -> offset = value }
            })) { content() }
    }
}

/** Discard an offset deep inside the disappearing notes in the same measure pass. */
private fun LazyListState.anchorCollapsedRow(key: String, headingHeight: Int) {
    val row = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
    if (row.offset + headingHeight < layoutInfo.viewportStartOffset) requestScrollToItem(row.index)
}

/** Keep a row where it is while the rows above it change height in the same pass. */
private fun LazyListState.holdRow(key: String) {
    val row = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
    requestScrollToItem(row.index, -row.offset)
}

/** A one-shot request from a tap. Never replay it on a return, resize or later scroll. */
private class Expansion(val offset: Int) {
    var titleTop = 0
    var actionHeight = 0
    var firstLine = 0
}

internal fun expansionScroll(top: Int, titleInset: Int, detailBottom: Int, viewport: Int): Int {
    // Keep the controls too if they fit. In an unusually tall row, prioritize the title.
    val start = if (detailBottom <= viewport) top else top + titleInset
    return (top + detailBottom - viewport).coerceAtLeast(0).coerceAtMost(start)
}

/** Measure the two fixed sides first. Only move a long expanded title below them
 * when it would split words or extend past the controls in the remaining width. */
@Composable private fun EpisodeHeading(expanded: Boolean, modifier: Modifier, reveal: Expansion?, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier.fillMaxWidth()) { children, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val art = children[0].measure(loose)
        val controls = children[2].measure(loose.copy(maxWidth = (loose.maxWidth - art.width).coerceAtLeast(0)))
        // A row whose art is the show's own has none here, and its text starts at the edge.
        val lead = if (art.width == 0) 0 else art.width + 12.dp.roundToPx()
        val sideWidth = (loose.maxWidth - lead - controls.width - 6.dp.roundToPx()).coerceAtLeast(0)
        val top = maxOf(art.height, controls.height)
        val title = children[1]
        val below = expanded && (title.minIntrinsicWidth(top) > sideWidth || title.minIntrinsicHeight(sideWidth) > top)
        val width = if (below) loose.maxWidth - 10.dp.roundToPx() else sideWidth
        val text = title.measure(loose.copy(maxWidth = width.coerceAtLeast(0)))
        val y = if (below) top + 8.dp.roundToPx() else 0
        reveal?.titleTop = y
        layout(loose.maxWidth, maxOf(top, y + text.height)) {
            art.placeRelative(0, 0)
            text.placeRelative(if (below) 0 else lead, y)
            controls.placeRelative(loose.maxWidth - controls.width, 0)
        }
    }
}

/**
 * One episode, identical in a feed and in Downloaded. Art (with a progress sliver once started),
 * title and description; age, length and the primary action on the right; options beside it.
 * [sharedArt]: the art would only repeat the cover above the list. The text takes its place, and
 * progress moves to the player's bean line beneath it.
 */
@Composable internal fun EpisodeRow(episode: Episode, podcast: Podcast?, download: DownloadProgress?, player: PlayerSnapshot, actions: EpisodeActions,
    selecting: Boolean = false, selected: Boolean = false, toggleSelection: (() -> Unit)? = null, selectRange: ((Boolean) -> Unit)? = null,
    list: LazyListState, hasPlayer: Boolean, titleCutoffs: MutableMap<String, TitleCutoff>, rowKey: String = episode.id,
    part: EpisodePart? = null, sharedArt: Boolean = false, includeShowInActions: Boolean = false) {
    var expanded by rememberSaveable(episode.id) { mutableStateOf(false) }
    var reveal by remember(episode.id) { mutableStateOf<Expansion?>(null) }
    var menu by remember { mutableStateOf(false) }
    val current = player.id == episode.id
    val showWaves = current && !(episode.played && player.error != null)
    val actionTitle = if (includeShowInActions && podcast != null) "${episode.title}, ${podcast.title}" else episode.title
    val position = if (current) player.position else episode.position
    val total = (if (current) player.duration else null) ?: episode.duration
    val started = !episode.played && total != null && total > 0 && (position > 1_000 || position > 0 && total < 60_000)
    val streamable = episode.localFile == null && !current
    var headingHeight by remember { mutableIntStateOf(0) }
    fun collapse() {
        reveal = null
        list.anchorCollapsedRow(rowKey, headingHeight)
        expanded = false
    }
    fun expand() {
        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == rowKey }
        reveal = row?.takeUnless { list.isScrollInProgress }?.let { Expansion(it.offset) }
        expanded = true
    }
    val background = when {
        menu -> TimeBlue.copy(alpha = .16f)
        selected -> Orange.copy(alpha = .09f)
        else -> Background
    }
    // Messages under the heading line up with its text.
    // Keep the cover shortcut in the expanded episode, even when the feed shares one image.
    val omitArt = sharedArt && !expanded
    val textStart = if (omitArt) 0.dp else 68.dp
    Column(Modifier.fillMaxWidth().background(background).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
        EpisodeHeading(expanded, Modifier.onSizeChanged { headingHeight = it.height }, reveal) {
            // One checkbox column, whether or not the row has art to put back.
            if (selecting) Box(Modifier.size(width = if (sharedArt) 32.dp else 56.dp, height = 56.dp), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                    Checkbox(selected, { toggleSelection?.invoke() }, Modifier.semantics { contentDescription = (if (AppLanguage.swedish) "Välj ${episode.title}" else "Select ${episode.title}") }, colors = CheckboxDefaults.colors(checkedColor = Orange, checkmarkColor = Chrome, uncheckedColor = Muted))
                }
            } else if (omitArt) Spacer(Modifier) else Box(Modifier.size(56.dp).clip(PodMedium).then(podcast?.let { p ->
                Modifier.clickable(onClickLabel = (if (AppLanguage.swedish) "Öppna ${p.title}" else "Open ${p.title}"), role = androidx.compose.ui.semantics.Role.Button) { actions.openPodcast(p.id, episode.id) }
                    .semantics { contentDescription = (if (AppLanguage.swedish) "Öppna ${p.title}" else "Open ${p.title}") }
            } ?: Modifier)) {
                Artwork(episode.artwork ?: podcast?.artwork, podcast?.title ?: episode.title, Modifier.fillMaxSize(), PodMedium)
                // The art shows through the rest of the sliver, so the tile keeps its shape.
                if (started) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Chrome.copy(alpha = .6f))) {
                    Box(Modifier.widthIn(min = 4.dp).fillMaxWidth((position.toFloat() / total!!).coerceIn(0f, 1f)).fillMaxHeight().background(TimeBlue))
                }
            }
            val hold = toggleSelection.takeUnless { selecting }
            Column(Modifier.fillMaxWidth().combinedClickable(
                onClickLabel = if (selecting) uiText("Toggle selection", "Växla markering") else if (expanded) uiText("Hide episode details", "Dölj avsnittsinformation") else uiText("Show episode details", "Visa avsnittsinformation"),
                onLongClickLabel = hold?.let { uiText("Select episode", "Välj avsnitt") },
                onLongClick = hold,
                onClick = { if (selecting) toggleSelection?.invoke() else if (expanded) collapse() else expand() }
            ).semantics { stateDescription = if (selecting) { if (selected) uiText("Selected", "Markerat") else uiText("Not selected", "Inte markerat") } else if (expanded) uiText("Expanded", "Utfälld") else uiText("Collapsed", "Hopfälld") }) {
                EpisodeTitle(episode, if (episode.played) Muted else Ink, expanded, part, titleCutoffs)
                if (!expanded && episode.description.isNotBlank()) Text(episode.description, Modifier.padding(top = 2.dp), color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp, lineHeight = 19.sp)
                if (omitArt && started) BeanProgress(position.toFloat() / total!!, Modifier.padding(top = 4.dp, end = 8.dp).fillMaxWidth().height(14.dp), cut = background.compositeOver(Background))
            }
            Column(horizontalAlignment = Alignment.End) {
                Row(Modifier.padding(end = 12.dp, top = 2.dp).clearAndSetSemantics {
                    contentDescription = listOfNotNull(if (showWaves) uiText("Now playing", "Spelas nu") else if (episode.played) uiText("Played", "Spelat") else null, if (episode.published > 0) (if (AppLanguage.swedish) "Publicerat ${if (age(episode.published) == "I dag") "i dag" else "för ${age(episode.published)} sedan"}" else "Published ${age(episode.published).lowercase()}${if (age(episode.published) == "Today") "" else " ago"}") else null, total?.let { if (started) (if (AppLanguage.swedish) "${length(it - position)} kvar" else "${length(it - position)} left") else length(it) }).joinToString(", ")
                }, verticalAlignment = Alignment.CenterVertically) {
                    if (showWaves) SoundWaves(player.playing, Modifier.padding(end = 4.dp).size(15.dp))
                    else if (episode.played) Glyph(Mark.Check, Muted, Modifier.padding(end = 4.dp).size(13.dp))
                    // Once started, what is left matters more than how old it is.
                    if (episode.published > 0 && !started) Text(shortAge(episode.published), color = Muted, fontSize = 13.sp, lineHeight = 17.sp)
                    if (episode.published > 0 && !started && total != null) Text(" · ", color = Muted, fontSize = 13.sp, lineHeight = 17.sp)
                    total?.let { Text(if (started) (if (AppLanguage.swedish) "${length(it - position)} kvar" else "${length(it - position)} left") else length(it), color = TimeBlue, fontSize = 13.sp, lineHeight = 17.sp, style = Figures) }
                }
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    when {
                        current || episode.localFile != null -> PlayPause(current && player.playing, 46.dp, busy = current && player.buffering, label = "${if (current && player.playing) uiText("Pause", "Pausa") else uiText("Play", "Spela upp")} $actionTitle") { actions.toggle(episode) }
                        download != null -> DownloadAction(download, (if (AppLanguage.swedish) "Avbryt hämtning av ${episode.title}" else "Cancel download ${episode.title}")) { actions.cancelDownload(episode) }
                        else -> DownloadAction(null, (if (AppLanguage.swedish) "Hämta ${episode.title}" else "Download ${episode.title}")) { actions.download(episode) }
                    }
                    Box {
                        Tool(Mark.More, (if (AppLanguage.swedish) "Alternativ för $actionTitle" else "Episode options $actionTitle"), Modifier.size(width = 38.dp, height = 48.dp), tint = if (menu) TimeBlue else Muted, glyph = 20.dp) { menu = true }
                        DropdownMenu(menu, { menu = false }) {
                            if (toggleSelection != null) MenuItem(if (selected) uiText("Deselect episode", "Avmarkera avsnitt") else uiText("Select episode", "Välj avsnitt")) { menu = false; toggleSelection() }
                            if (selectRange != null) {
                                MenuItem(uiText("Select this and above", "Välj detta och alla ovanför")) { menu = false; selectRange(true) }
                                MenuItem(uiText("Select this and below", "Välj detta och alla nedanför")) { menu = false; selectRange(false) }
                                HorizontalDivider(color = Hairline)
                            }
                            MenuItem(uiText("Open in Blund", "Öppna i Blund")) { menu = false; actions.openBlund(episode) }
                            if (streamable) MenuItem(uiText("Stream now", "Strömma nu")) { menu = false; actions.toggle(episode) }
                            MenuItem(if (episode.played) uiText("Mark unplayed", "Markera som ospelat") else uiText("Mark played", "Markera som spelat")) { menu = false; actions.setPlayed(episode, !episode.played) }
                            if (episode.localFile != null) MenuItem(uiText("Delete download", "Ta bort hämtning"), danger = true) { menu = false; actions.deleteDownload(episode) }
                        }
                    }
                }
            }
        }
        if (expanded && streamable && !selecting) {
            TextButton({ actions.toggle(episode) }, Modifier.onSizeChanged { reveal?.actionHeight = it.height },
                contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text(uiText("Stream now", "Strömma nu"), color = Orange)
            }
        }
        if (expanded) {
            val density = LocalDensity.current
            val gap = if (streamable && !selecting) 0.dp else 10.dp
            val hasSummary = episode.description.isNotBlank()
            val showDetails = Modifier.onGloballyPositioned {
                val request = reveal ?: return@onGloballyPositioned
                reveal = null
                val info = list.layoutInfo
                val row = info.visibleItemsInfo.firstOrNull { it.key == rowKey } ?: return@onGloballyPositioned
                if (list.isScrollInProgress || row.offset != request.offset) return@onGloballyPositioned
                with(density) {
                    val top = row.offset - info.viewportStartOffset + 8.dp.roundToPx()
                    val height = headingHeight + request.actionHeight +
                        if (request.firstLine > 0) gap.roundToPx() + request.firstLine else 0
                    // The player's cover extends 10dp above the scaffold's bottom inset.
                    val viewport = info.viewportSize.height - if (hasPlayer) 10.dp.roundToPx() else 0
                    val shift = expansionScroll(top, request.titleTop, height, viewport)
                    if (shift != 0) list.requestScrollToItem(row.index, shift - row.offset)
                }
            }
            Column(Modifier.fillMaxWidth().then(showDetails)
                .clickable(onClickLabel = uiText("Hide episode details", "Dölj avsnittsinformation"), onClick = ::collapse)
                .padding(top = gap, end = 10.dp)) {
                if (hasSummary) Text(episode.description, color = Muted, fontSize = 15.sp, lineHeight = 22.sp,
                    onTextLayout = { reveal?.firstLine = kotlin.math.ceil(it.getLineBottom(0)).toInt() })
                if (episode.published > 0) Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, AppLanguage.locale).format(Date(episode.published)),
                    Modifier.padding(top = 8.dp), color = TimeBlue, fontSize = 13.sp, lineHeight = 17.sp,
                    onTextLayout = { if (!hasSummary) reveal?.firstLine = with(density) { 8.dp.roundToPx() } + kotlin.math.ceil(it.getLineBottom(0)).toInt() })
            }
        }
        episode.downloadError?.let { error ->
            LibraryError(
                libraryFailure(error, uiText("Couldn’t download this episode", "Det gick inte att hämta avsnittet")),
                indent = textStart,
            ) { actions.download(episode) }
        }
        if (current && player.error != null) {
            LibraryError(LibraryFailure(player.error), indent = textStart, retryLabel = uiText("Retry playback", "Försök spela upp igen")) {
                actions.toggle(episode)
            }
        }
    }
}

@Composable fun MenuItem(text: String, danger: Boolean = false, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text, fontSize = 16.sp, color = if (danger) Danger else Ink) }, onClick = onClick, modifier = Modifier.heightIn(min = 50.dp))
}
