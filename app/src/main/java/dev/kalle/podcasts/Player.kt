@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.podcasts

import androidx.compose.animation.core.animate
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.delay
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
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

/**
 * Always at the bottom once something is selected. The cover rides up over the bar's edge, and the
 * episode's time line runs along that edge from the cover, so its first minutes are never hidden behind it.
 */
@Composable fun MiniPlayer(episode: Episode, podcast: Podcast?, player: PlayerSnapshot, expand: () -> Unit, toggle: () -> Unit, listeningNotice: String? = null, openPodcast: (() -> Unit)? = null, sleepTimer: SleepTimerState = SleepTimerState()) {
    val current = player.id == episode.id
    val position = if (current) player.position else episode.position
    val total = (if (current) player.duration else null) ?: episode.duration
    // The bar keeps its height, so a second title line and the time left appear only where they fit.
    val roomy = LocalDensity.current.fontScale <= 1.3f
    Column(Modifier.fillMaxWidth().background(Chrome).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(Hairline)) {
            if (total != null && total > 0) BeanProgress(position.toFloat() / total, Modifier.padding(start = 90.dp, end = 16.dp).fillMaxSize(), bean = 15.dp, cut = Chrome)
        }
        Row(Modifier.fillMaxWidth().height(78.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = uiText("Expand player", "Visa hela spelaren"), onClick = expand).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(podcast?.artwork ?: episode.artwork, podcast?.title ?: episode.title, Modifier.align(Alignment.Top).offset(y = (-12).dp).size(66.dp).shadow(12.dp, PodMedium)
                    .then(if (podcast != null && openPodcast != null) Modifier.clip(PodMedium).clickable(onClickLabel = (if (AppLanguage.swedish) "Öppna ${podcast.title}" else "Open ${podcast.title}"), role = Role.Button, onClick = openPodcast).semantics { contentDescription = (if (AppLanguage.swedish) "Öppna ${podcast.title}" else "Open ${podcast.title}") } else Modifier), PodMedium)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(episode.title, maxLines = if (roomy) 2 else 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(clock(position), color = TimeBlue, fontSize = 13.sp, lineHeight = 17.sp, style = Figures)
                        sleepTimer.shortLabel?.let { label ->
                            Glyph(Mark.Sleep, TimeBlue, Modifier.padding(start = 8.dp, end = 3.dp).size(14.dp))
                            Text(label, Modifier.semantics { contentDescription = sleepTimer.accessibleLabel() },
                                color = TimeBlue, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, style = Figures)
                        }
                        // Same pair of times as the full player. A running sleep timer needs the space more.
                        if (roomy && !sleepTimer.active && total != null && total > 0) {
                            val left = clock((total - position).coerceAtLeast(0L))
                            Spacer(Modifier.weight(1f))
                            Text("−$left", Modifier.semantics { contentDescription = if (AppLanguage.swedish) "$left kvar" else "$left remaining" },
                                color = TimeBlue, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, style = Figures)
                        }
                    }
                }
            }
            PlayPause(current && player.playing, 62.dp, Modifier.padding(end = 10.dp), busy = current && player.buffering, onClick = toggle)
        }
        listeningNotice?.let { ListeningNotice(it, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) }
    }
}

// ---- Full player ---------------------------------------------------------------------------------

/**
 * One episode, full screen. Collapse and settings in the bar (speed beside settings);
 * art, title, podcast link and notes in the middle; transport and the seek line at the bottom.
 * Pull down to collapse.
 */
@Composable internal fun FullPlayer(
    episode: Episode, podcast: Podcast?, speed: Float, defaultSpeed: Float, customSpeed: Boolean, player: PlayerSnapshot, download: DownloadProgress?,
    actions: EpisodeActions, deleteDownload: () -> Unit, collapse: () -> Unit, changeSpeed: (Float) -> Unit, resetSpeed: () -> Unit, openSettings: () -> Unit, retry: () -> Unit, seekTo: (Long) -> Unit,
    sleepTimer: SleepTimerState, changeSleepTimer: (SleepTimerState) -> Unit, timerAvailable: Boolean,
    listeningNotice: String? = null,
    returnPoint: Long? = null, changeReturnPoint: (Long?) -> Unit = {},
    skipBy: ((Long) -> Long?)? = null,
    sleepFinish: SleepFinish? = null, finishSleepStop: (SleepFinish) -> Unit = {},
) {
    val current = player.id == episode.id
    val total = (if (current) player.duration else null) ?: episode.duration
    val position = if (current) player.position else episode.position
    // The IME already resizes the host Scaffold. Give that smaller viewport to the notes,
    // rather than keeping the listening-only artwork and oversized transport above it.
    val compact = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val notesClient = PodcastNotesClient.get(LocalContext.current)
    val noteStates by notesClient.state.collectAsState()
    val notes = podcast?.let { noteStates[it.id] }
    var selectedNote by rememberSaveable(episode.id) { mutableStateOf<String?>(null) }
    var acceptedNote by rememberSaveable(episode.id) { mutableStateOf<String?>(null) }
    var restoredEditor by rememberSaveable(episode.id) { mutableStateOf(false) }
    LaunchedEffect(notes != null) {
        if (!restoredEditor && notes != null) {
            selectedNote = notes.rows.lastOrNull { it.position.episodeId == episode.id && it.id in notes.editing }?.id
            restoredEditor = true
        }
    }
    val editingId = selectedNote
    val editing = notes?.rows?.any { it.id == editingId } == true
    var rangePreview by remember(editingId) { mutableStateOf<ClipWindow?>(null) }
    val clipWindow = rangePreview ?: notes?.windows?.get(editingId)
    var prepareComment by remember(episode.id) { mutableStateOf<CommitPodcastComment?>(null) }
    var noteError by remember(episode.id) { mutableStateOf<String?>(null) }
    val noteFocus = LocalFocusManager.current
    val noteKeyboard = LocalSoftwareKeyboardController.current
    var followingClip by remember(editingId) { mutableStateOf(true) }
    var rangeDragging by remember { mutableStateOf(false) }
    var seeking by remember { mutableStateOf(false) }
    var scrubOrigin by remember(episode.id) { mutableLongStateOf(position) }
    var preview by remember(episode.id) { mutableFloatStateOf(position.toFloat()) }
    var expanded by rememberSaveable(episode.id) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    fun include(at: Long) {
        if (editing && clipWindow != null) rangePreview = (rangePreview ?: clipWindow).including(at, total)
    }
    fun persistRange() {
        if (podcast != null && editingId != null && rangePreview != null) try {
            selectedNote = notesClient.range(podcast, editingId, requireNotNull(rangePreview)); rangePreview = null
        } catch (e: Exception) { noteError = e.localizedMessage ?: uiText("Could not change clip range", "Det gick inte att ändra klippets längd") }
    }
    fun seek(delta: Long) {
        val at = if (skipBy != null) skipBy(delta) ?: return
            else (position + delta).coerceIn(0L, total ?: Long.MAX_VALUE).also(seekTo)
        followingClip = true
        include(at); persistRange()
    }
    fun acceptComment() {
        if (podcast == null) return
        val id = prepareComment?.invoke(rangePreview) ?: return
        try {
            notesClient.finish(podcast, id); acceptedNote = id; selectedNote = null; rangePreview = null
            noteFocus.clearFocus(); noteKeyboard?.hide(); noteError = null
        } catch (e: Exception) { noteError = e.localizedMessage ?: uiText("Could not accept comment", "Det gick inte att godkänna kommentaren") }
    }
    LaunchedEffect(position, player.playing, editingId) {
        if (editing && player.playing && !seeking && !rangeDragging) {
            if (clipWindow != null && position in clipWindow.startMs..clipWindow.endMs) followingClip = true
            if (followingClip) include(position)
        }
    }
    val saveRange by rememberUpdatedState({ if (!rangeDragging && !seeking) persistRange() })
    LaunchedEffect(editingId, player.playing) {
        if (editingId != null && player.playing) while (true) { delay(2_000); saveRange() }
        else saveRange()
    }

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
            Tool(Mark.Collapse, uiText("Collapse player", "Minimera spelaren"), onClick = collapse)
            Buds()
            Spacer(Modifier.weight(1f))
            if (podcast != null) {
                val label = when {
                    editing -> uiText("Accept and close comment", "Godkänn och stäng kommentaren")
                    notes?.error != null -> uiText("Add comment on this phone", "Lägg till kommentar på telefonen") + " · " + notes.connectionMessage
                    else -> uiText("Add comment", "Lägg till kommentar")
                }
                Tool(Mark.Comment, label, tint = if (editing) Orange else Ink) {
                    if (editing) acceptComment() else try {
                        selectedNote = notesClient.add(podcast, episode, position, editing = true, duration = total)
                        noteError = null
                    } catch (e: Exception) { noteError = e.localizedMessage ?: uiText("Could not add comment", "Det gick inte att lägga till kommentaren") }
                }
            }
            SleepTimerControl(sleepTimer, episode.id, timerAvailable, changeSleepTimer)
            SpeedChip(speed, defaultSpeed, customSpeed, podcast?.title, changeSpeed, resetSpeed)
            Box {
                Tool(Mark.Settings, uiText("Episode settings", "Avsnittsinställningar")) { menu = !menu }
                DropdownMenu(menu, { menu = false }, modifier = Modifier.widthIn(max = 300.dp)) {
                    podcast?.let { MenuItem((if (AppLanguage.swedish) "Gå till ${it.title}" else "Go to ${it.title}")) { menu = false; actions.openPodcast(it.id, episode.id) } }
                    MenuItem(uiText("Open in Blund", "Öppna i Blund")) { menu = false; actions.openBlund(episode) }
                    MenuItem(uiText("Podcast settings", "Poddinställningar")) { menu = false; openSettings() }
                    when {
                        episode.localFile != null -> MenuItem(uiText("Delete download", "Ta bort hämtning"), danger = true) { menu = false; deleteDownload() }
                        download != null -> MenuItem(uiText("Cancel download", "Avbryt hämtning")) { menu = false; actions.cancelDownload(episode) }
                        else -> MenuItem(uiText("Download", "Hämta")) { menu = false; actions.download(episode) }
                    }
                    MenuItem(if (episode.played) uiText("Mark unplayed", "Markera som ospelat") else uiText("Mark played", "Markera som spelat")) { menu = false; actions.setPlayed(episode, !episode.played) }
                }
            }
        }
        var contentBounds by remember { mutableStateOf<Rect?>(null) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { contentBounds = it.boundsInRoot() }) {
            val notesViewportHeight = maxHeight
            val contentScroll = rememberScrollState()
            val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val cover = minOf(maxWidth - 56.dp, maxHeight * .64f / fontScale).coerceAtLeast(120.dp)
            // The cover hangs from the bar, as in its feed: the bar's black scrolls away with it.
            Column(Modifier.fillMaxSize().nestedScroll(connection).verticalScroll(contentScroll)
                .drawBehind { if (!compact) drawRect(Chrome, size = size.copy(height = HangBand.toPx())) }
                .padding(start = if (compact) 12.dp else 24.dp, end = if (compact) 12.dp else 24.dp, top = if (compact) 4.dp else 0.dp, bottom = if (compact) 4.dp else 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (!compact) Artwork(episode.artwork ?: podcast?.artwork, episode.title, Modifier.size(cover).shadow(18.dp, PodLarge)
                    .then(podcast?.let { p -> Modifier.clip(PodLarge).clickable(onClickLabel = (if (AppLanguage.swedish) "Öppna ${p.title}" else "Open ${p.title}"), role = Role.Button) { actions.openPodcast(p.id, episode.id) }
                        .semantics { contentDescription = (if (AppLanguage.swedish) "Öppna ${p.title}" else "Open ${p.title}") } } ?: Modifier), PodLarge)
                Text(episode.title, Modifier.fillMaxWidth().padding(top = if (compact) 0.dp else 18.dp),
                    fontSize = if (compact) 16.sp else 22.sp, lineHeight = if (compact) 21.sp else 28.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = if (compact) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                podcast?.let { p -> PodcastNotes(p, episode, position, { at ->
                    if (at != position && returnPoint == null) changeReturnPoint(position)
                    followingClip = false
                    seekTo(at)
                }, notesViewportHeight, editingId, { selectedNote = it; rangePreview = null },
                    rangePreview, total, registerCommit = { prepareComment = it },
                    accepted = { acceptedNote = it }, revealAccepted = acceptedNote, revealed = { acceptedNote = null },
                    centerEditor = { row ->
                        contentBounds?.let { viewport ->
                            contentScroll.scrollTo((contentScroll.value + row.center.y - viewport.center.y).roundToInt().coerceIn(0, contentScroll.maxValue))
                        }
                    }, revealCaret = { caret ->
                        contentBounds?.let { viewport ->
                            val delta = when { caret.bottom > viewport.bottom -> caret.bottom - viewport.bottom
                                caret.top < viewport.top -> caret.top - viewport.top; else -> 0f }
                            if (delta != 0f) contentScroll.scrollTo((contentScroll.value + delta).roundToInt().coerceIn(0, contentScroll.maxValue))
                        }
                    }) }
                noteError?.let { Text(it, color = Danger, fontSize = 14.sp) }
                if (!compact && episode.description.isNotBlank()) Text(episode.description, Modifier.fillMaxWidth().clickable(onClickLabel = if (expanded) uiText("Show less episode description", "Visa mindre av avsnittsbeskrivningen") else uiText("Show full episode description", "Visa hela avsnittsbeskrivningen")) { expanded = !expanded }.padding(top = 4.dp),
                    color = Muted, fontSize = 14.sp, lineHeight = 21.sp, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = if (compact) 0.dp else 12.dp)) {
            listeningNotice?.let { ListeningNotice(it, Modifier.padding(vertical = 6.dp)) }
            if (sleepFinish != null && !editing && !compact) {
                val stopped = uiText("Sleep timer ended. Play starts over.", "Insomningstimern har gått ut. Spela upp från början.")
                val removal = if (sleepFinish.removesDownload) uiText(" Finishing deletes this download.", " Om du avslutar tas hämtningen bort.") else ""
                HorizontalDivider(color = Hairline)
                Text(stopped + removal, Modifier.fillMaxWidth().padding(top = 8.dp), color = Ink, fontSize = 14.sp, lineHeight = 19.sp)
                TextButton({ finishSleepStop(sleepFinish) }, Modifier.align(Alignment.CenterHorizontally)) {
                    Text(if (sleepFinish.nextId != null) uiText("Finish and continue", "Avsluta och fortsätt") else uiText("Finish episode", "Avsluta avsnittet"), color = Orange)
                }
            }
            if (current && player.error != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(Mark.Warning, Danger, Modifier.size(18.dp))
                Text(player.error, Modifier.weight(1f).padding(start = 8.dp), color = Danger, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                TextButton(retry) { Text(uiText("Retry", "Försök igen"), color = Orange) }
            }
            notes?.deletionHistory?.get(episode.id)?.takeIf { it.canUndo || it.canRedo }?.let { history ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (history.canRedo) TextButton({
                        try { notesClient.redoDelete(requireNotNull(podcast), episode.id)?.let { if (selectedNote == it) { selectedNote = null; rangePreview = null; noteFocus.clearFocus(); noteKeyboard?.hide() } } }
                        catch (e: Exception) { noteError = e.localizedMessage ?: uiText("Could not redo deletion", "Det gick inte att göra om borttagningen") }
                    }, modifier = Modifier.semantics { contentDescription = uiText("Redo comment deletion", "Gör om borttagningen av kommentaren") }) { Text(uiText("Redo", "Gör om"), color = Orange) }
                    TextButton({
                        try { selectedNote = notesClient.undoDelete(requireNotNull(podcast), episode.id); rangePreview = null }
                        catch (e: Exception) { noteError = e.localizedMessage ?: uiText("Could not undo deletion", "Det gick inte att ångra borttagningen") }
                    }, enabled = history.canUndo, modifier = Modifier.semantics { contentDescription = uiText("Undo comment deletion", "Ångra borttagningen av kommentaren") }) { Text(uiText("Undo", "Ångra"), color = if (history.canUndo) Orange else Muted) }
                }
            }
            @Composable fun ReturnAction() {
                returnPoint?.let { origin ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ followingClip = false; seekTo(origin); changeReturnPoint(null) }) { Text((if (AppLanguage.swedish) "Tillbaka till ${clock(origin)}" else "Return to ${clock(origin)}"), color = TimeBlue) }
                        Tool(Mark.Close, uiText("Dismiss return point", "Ta bort återgångspunkten")) { changeReturnPoint(null) }
                    }
                }
            }
            if (!compact) ReturnAction()
            if (compact) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SkipButton(15, false, size = 48.dp) { seek(-15_000) }
                PlayPause(current && player.playing, 48.dp, busy = current && player.buffering) { actions.toggle(episode) }
                SkipButton(30, true, size = 48.dp) { seek(30_000) }
                val shown = if (seeking) preview.toLong() else position
                Column(Modifier.weight(1f).padding(start = 8.dp), horizontalAlignment = Alignment.End) {
                    Text(clock(shown), color = TimeBlue, fontSize = 13.sp, lineHeight = 17.sp, style = Figures)
                    if (total != null && total > 0) Text("−${clock((total - shown).coerceAtLeast(0L))}",
                        Modifier.semantics { contentDescription = (if (AppLanguage.swedish) "${clock((total - shown).coerceAtLeast(0L))} kvar" else "${clock((total - shown).coerceAtLeast(0L))} remaining") },
                        color = TimeBlue, fontSize = 13.sp, lineHeight = 17.sp, style = Figures)
                }
            } else BoxWithConstraints(Modifier.fillMaxWidth()) {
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
            if (compact) ReturnAction()
            if (total != null && total > 0) {
                val shown = if (seeking) preview.toLong() else position
                if (editing && clipWindow != null && podcast != null && editingId != null) {
                    EpisodeClipTimeline(clipWindow, total, if (seeking) preview.toLong() else position,
                        { at -> followingClip = true; seeking = true; preview = at.toFloat(); include(at) },
                        { seekTo(preview.toLong()); seeking = false; persistRange() },
                        { followingClip = true; rangeDragging = true; rangePreview = it }, { rangeDragging = false; persistRange() })
                } else SeekBar(if (seeking) preview.coerceIn(0f, total.toFloat()) else position.toFloat().coerceIn(0f, total.toFloat()), 0f..total.toFloat(), { if (!seeking) scrubOrigin = position; seeking = true; preview = it }, {
                    if (returnPoint == null && kotlin.math.abs(preview.toLong() - scrubOrigin) >= 60_000L) changeReturnPoint(scrubOrigin)
                    seekTo(preview.toLong()); seeking = false
                }, compact = compact)
                if (!compact) Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(clock(shown), color = TimeBlue, fontSize = 14.sp, style = Figures)
                    Text("−${clock(total - shown)}", Modifier.semantics { contentDescription = (if (AppLanguage.swedish) "${clock(total - shown)} kvar" else "${clock(total - shown)} remaining") }, color = TimeBlue, fontSize = 14.sp, style = Figures)
                }
            } else if (!compact) Text(clock(position), Modifier.fillMaxWidth().padding(top = 12.dp), color = TimeBlue, fontSize = 14.sp, style = Figures, textAlign = TextAlign.Center)
        }
    }
}

/** Approval warnings belong beside Play, and must never be disguised as a playback Retry. */
@Composable private fun ListeningNotice(message: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val openOneBreath = remember(message, context) {
        if (message.hasOneBreathAction()) context.packageManager.getLaunchIntentForPackage("dev.kalle.onebreath") else null
    }
    Column(modifier.fillMaxWidth()) {
        Text(message, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, color = Danger, fontSize = 14.sp, lineHeight = 20.sp)
        if (openOneBreath != null) TextButton({ context.startActivity(openOneBreath) }, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Text(uiText("Open One Breath", "Öppna One Breath"), color = Orange)
        }
        if (message.hasAndroidSettingsAction()) TextButton({
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:${context.packageName}")))
        }, contentPadding = PaddingValues(horizontal = 0.dp)) { Text(uiText("App settings", "Appinställningar"), color = Orange) }
    }
}

private fun SleepTimerState.valueLabel() = remainingMs?.let { clock(((it + 999) / 1000) * 1000) }
    ?: if (episodeId != null) uiText("End of episode", "När avsnittet tar slut") else uiText("Off", "Av")
private fun SleepTimerState.accessibleLabel() = uiText("Sleep timer", "Insomningstimer") + " · " + valueLabel()

/** Timer choices share the top-bar icon and stay available with the keyboard open. */
@Composable private fun SleepTimerControl(state: SleepTimerState, episodeId: String, available: Boolean, change: (SleepTimerState) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val value = state.valueLabel()
    Box {
        Tool(Mark.Sleep, state.accessibleLabel(), Modifier.semantics { stateDescription = value },
            tint = if (state.active) TimeBlue else Ink, caption = state.shortLabel) { expanded = !expanded }
        DropdownMenu(expanded, { expanded = false }) {
            if (state.active) Text(value, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = TimeBlue, style = Figures)
            if (!available) Text(uiText("Connect the player to set a timer.", "Anslut spelaren för att ställa in en timer."), Modifier.padding(16.dp), color = Muted, fontSize = 14.sp)
            listOf(5, 15, 30, 60).forEach { minutes ->
                DropdownMenuItem(text = { Text("$minutes min") }, onClick = { change(SleepTimerState(remainingMs = minutes * 60_000L)); expanded = false }, enabled = available)
            }
            DropdownMenuItem(text = { Text(uiText("End of episode", "När avsnittet tar slut")) }, onClick = { change(SleepTimerState(episodeId = episodeId)); expanded = false }, enabled = available)
            if (state.remainingMs != null) DropdownMenuItem(text = { Text("+5 min") }, onClick = { change(state.copy(remainingMs = state.remainingMs + 300_000)); expanded = false }, enabled = available)
            if (state.active) DropdownMenuItem(text = { Text(uiText("Off", "Av")) }, onClick = { change(SleepTimerState()); expanded = false }, enabled = available)
        }
    }
}

/** The existing seek slider stays draggable; clip grips sit directly on the same line. */
@Composable internal fun EpisodeClipTimeline(window: ClipWindow, total: Long, position: Long, seek: (Long) -> Unit,
    seekFinished: () -> Unit, change: (ClipWindow) -> Unit, finished: () -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val latestWindow by rememberUpdatedState(window)
    val latestChange by rememberUpdatedState(change)
    val latestFinished by rememberUpdatedState(finished)
    BoxWithConstraints(Modifier.fillMaxWidth().height(64.dp).semantics {
        contentDescription = uiText("Comment audio range", "Kommentarens ljudintervall")
        stateDescription = if (window.hasAudio) window.noteRange() else (if (AppLanguage.swedish) "${window.noteRange()}, endast tidsstämpel" else "${window.noteRange()}, timestamp only")
    }) {
        val inset = with(density) { 27.dp.toPx() }
        val trackWidth = with(density) { (maxWidth - 54.dp).toPx() }.coerceAtLeast(1f)
        fun x(time: Long): Float {
            val fraction = (time.toDouble() / total).toFloat().coerceIn(0f, 1f)
            return inset + trackWidth * if (rtl) 1f - fraction else fraction
        }
        fun move(start: Boolean, value: Long) {
            val old = latestWindow
            latestChange(if (start) selectedPodcastClipWindow(value.coerceAtMost(old.endMs), old.endMs, total)
                else selectedPodcastClipWindow(old.startMs, value, total))
        }
        SeekBar(position.toFloat().coerceIn(0f, total.toFloat()), 0f..total.toFloat(), { seek(it.toLong()) }, seekFinished,
            compact = true, modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp), selection = window)
        listOf(true, false).forEach { start -> key(start) {
            val value = if (start) window.startMs else window.endMs
            val opposite = if (start) window.endMs else window.startMs
            val label = if (start) uiText("Drag audio start time", "Dra för att ändra ljudets starttid") else uiText("Drag audio end time", "Dra för att ändra ljudets sluttid")
            val left = start != rtl
            var dragPosition by remember { mutableFloatStateOf(0f) }
            var focused by remember { mutableStateOf(false) }
            fun update(value: Long) { move(start, value); latestFinished() }
            val drag = rememberDraggableState { delta ->
                dragPosition = (dragPosition + if (rtl) -delta else delta).coerceIn(0f, trackWidth)
                move(start, (total * (dragPosition / trackWidth).toDouble()).toLong())
            }
            Box(Modifier.absoluteOffset { IntOffset((x(value) + with(density) { (if (left) (-54).dp else 6.dp).toPx() }).roundToInt(), with(density) { 8.dp.roundToPx() }) }.size(48.dp)) {
                @Suppress("DEPRECATION")
                TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                    tooltip = { PlainTooltip(containerColor = Raised, contentColor = Ink, shape = PodSmall) { Text(if (start) uiText("Clip start", "Klippets början") else uiText("Clip end", "Klippets slut")) } }, state = rememberTooltipState()) {
                    Canvas(Modifier.size(48.dp).semantics {
                        contentDescription = label; stateDescription = clock(value)
                        progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), if (start) 0f..opposite.toFloat() else opposite.toFloat()..total.toFloat())
                        setProgress { requested ->
                            val bounded = requested.toLong().coerceIn(if (start) 0 else opposite, if (start) opposite else total)
                            if (bounded == value) false else { update(bounded); true }
                        }
                    }.onFocusChanged { focused = it.isFocused }.focusable().onKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key in listOf(Key.DirectionLeft, Key.DirectionRight)) {
                            update(value + if ((event.key == Key.DirectionRight) != rtl) 1_000 else -1_000); true
                        } else false
                    }.draggable(drag, Orientation.Horizontal,
                        onDragStarted = { dragPosition = trackWidth * ((if (start) latestWindow.startMs else latestWindow.endMs).toDouble() / total).toFloat() },
                        onDragStopped = { latestFinished() })) {
                        val gripLeft = if (left) size.width - 22.dp.toPx() else 0f
                        drawRoundRect(Orange, Offset(gripLeft, 7.dp.toPx()), androidx.compose.ui.geometry.Size(22.dp.toPx(), 34.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()))
                        if (focused) drawRoundRect(Ink, Offset(gripLeft, 7.dp.toPx()), androidx.compose.ui.geometry.Size(22.dp.toPx(), 34.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()), style = Stroke(2.dp.toPx()))
                        val middle = gripLeft + 11.dp.toPx()
                        drawLine(Chrome, Offset(middle - 2.dp.toPx(), 17.dp.toPx()), Offset(middle - 2.dp.toPx(), 31.dp.toPx()), 1.5.dp.toPx())
                        drawLine(Chrome, Offset(middle + 2.dp.toPx(), 17.dp.toPx()), Offset(middle + 2.dp.toPx(), 31.dp.toPx()), 1.5.dp.toPx())
                    }
                }
            }
        } }
    }
}

/**
 * Seek line, led by the same bean as every other time line. Trimming a clip needs an exact edge beside the
 * grips, so there the thumb is a slim needle. Previews while dragging; seeks on release.
 */
@Composable private fun SeekBar(value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit, finished: () -> Unit, compact: Boolean = false, modifier: Modifier = Modifier, selection: ClipWindow? = null) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val interaction = remember { MutableInteractionSource() }
    val colors = SliderDefaults.colors(thumbColor = TimeBlue, activeTrackColor = TimeBlue, inactiveTrackColor = Hairline, activeTickColor = TimeBlue, inactiveTickColor = Hairline)
    Slider(value = value, onValueChange = change, onValueChangeFinished = finished, valueRange = range, interactionSource = interaction, colors = colors,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = if (compact) 0.dp else 8.dp).semantics { contentDescription = uiText("Episode position", "Position i avsnittet") },
        thumb = {
            // The bean is drawn past the needle's measured size, so the line and its touch mapping stay the same.
            if (selection == null) Canvas(Modifier.size(width = 6.dp, height = 26.dp)) { playhead(center, 30.dp.toPx(), rtl, Background) }
            else Box(Modifier.size(width = 6.dp, height = 26.dp).background(TimeBlue, RoundedCornerShape(3.dp)))
        },
        track = { SliderDefaults.Track(it, Modifier.height(5.dp).drawBehind {
            selection?.takeIf { it.hasAudio }?.let { clip ->
                val extent = range.endInclusive - range.start
                val a = size.width * (clip.startMs / extent)
                val b = size.width * (clip.endMs / extent)
                drawLine(Orange.copy(alpha = .45f), Offset(if (rtl) size.width - a else a, size.height / 2), Offset(if (rtl) size.width - b else b, size.height / 2), 11.dp.toPx(), StrokeCap.Round)
            }
        }, colors = colors, thumbTrackGapSize = 0.dp, drawStopIndicator = {}) })
}

// ---- Speed ---------------------------------------------------------------------------------------

/** The current speed in the player's bar; opens the same control the podcast's settings use. */
@Composable private fun SpeedChip(speed: Float, defaultSpeed: Float, custom: Boolean, podcastTitle: String?, change: (Float) -> Unit, reset: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.heightIn(min = 48.dp).clip(PodSmall).clickable(onClickLabel = uiText("Change playback speed", "Ändra uppspelningshastighet"), role = Role.Button) { open = true }.semantics { contentDescription = (if (AppLanguage.swedish) "Uppspelningshastighet ${speedLabel(speed)}" else "Playback speed ${speedLabel(speed)}") }.padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
            Text(speedLabel(speed), Modifier.border(1.dp, if (custom) TimeBlue.copy(alpha = .55f) else Hairline, PodSmall).padding(horizontal = 10.dp, vertical = 5.dp), color = TimeBlue, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, style = Figures)
        }
        DropdownMenu(open, { open = false }, shape = PodMedium, containerColor = Raised) {
            Column(Modifier.width(296.dp).padding(horizontal = 16.dp, vertical = 4.dp)) {
                // Measure both headers, placing only the active one. The title gets
                // the entire width when inherited and the stepper never moves.
                Layout(content = {
                    for (withReset in listOf(false, true)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(podcastTitle?.let { (if (AppLanguage.swedish) "Hastighet för $it" else "Speed for $it") } ?: uiText("Playback speed", "Uppspelningshastighet"), Modifier.weight(1f).padding(vertical = 8.dp), color = Muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (withReset) TextButton(reset, enabled = custom, shape = PodSmall, contentPadding = PaddingValues(horizontal = 8.dp)) { Text((if (AppLanguage.swedish) "Använd standard (${speedLabel(defaultSpeed)})" else "Use default (${speedLabel(defaultSpeed)})"), color = Orange, fontSize = 13.sp) }
                        }
                    }
                }) { headers, constraints ->
                    val inherited = headers[0].measure(constraints)
                    val overridden = headers[1].measure(constraints)
                    val height = maxOf(inherited.height, overridden.height)
                    val active = if (custom) overridden else inherited
                    layout(active.width, height) { active.placeRelative(0, (height - active.height) / 2) }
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
            StepButton("−", uiText("Slower", "Långsammare"), preview > .5f) { commit(snap(preview - .05f)) }
            Text(speedLabel(preview), Modifier.weight(1f), color = TimeBlue, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, style = Figures)
            StepButton("+", uiText("Faster", "Snabbare"), preview < 3f) { commit(snap(preview + .05f)) }
        }
        Slider(value = preview, onValueChange = { preview = snap(it) }, onValueChangeFinished = { commit(preview) }, valueRange = .5f..3f, steps = 49, interactionSource = interaction,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = uiText("Playback speed", "Uppspelningshastighet") },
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
