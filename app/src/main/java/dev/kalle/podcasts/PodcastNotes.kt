@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package dev.kalle.podcasts

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

internal typealias CommitPodcastComment = (ClipWindow?) -> String?

/** The same source/time/comment relationship as Sir Knote, in the player's existing list. */
@Composable internal fun PodcastNotes(podcast: Podcast, episode: Episode, position: Long, seek: (Long) -> Unit, viewportHeight: Dp,
    editingId: String?, edit: (String?) -> Unit, rangePreview: ClipWindow? = null, total: Long? = episode.duration,
    registerCommit: (CommitPodcastComment?) -> Unit = {}, accepted: (String) -> Unit = {}, revealAccepted: String? = null,
    revealed: () -> Unit = {}, centerEditor: suspend (Rect) -> Unit = {}, revealCaret: suspend (Rect) -> Unit = {}) {
    val client = PodcastNotesClient.get(LocalContext.current)
    val states by client.state.collectAsState()
    val state = states[podcast.id] ?: PodcastNotesState()
    val timestampMeasurer = rememberTextMeasurer()
    val timestampStyle = MaterialTheme.typography.bodyMedium.merge(Figures).copy(fontSize = 14.sp)
    val rows = state.rows.filter { it.position.episodeId == episode.id }.sortedBy { it.position.positionMs }
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var error by remember(episode.id) { mutableStateOf<String?>(null) }
    var retry by remember(episode.id) { mutableStateOf<(() -> Unit)?>(null) }
    val commits = remember { mutableMapOf<String, () -> Boolean>() }
    var currentId by remember(editingId) { mutableStateOf(editingId) }
    fun attempt(action: () -> Unit): Boolean = try { action(); error = null; retry = null; true }
        catch (e: Exception) { error = e.localizedMessage ?: uiText("Could not save this comment", "Det gick inte att spara kommentaren"); retry = { attempt(action) }; false }
    fun prepare(preview: ClipWindow?): String? {
        if (commits["body"]?.invoke() == false) return null
        if (client.state.value[podcast.id]?.rows?.find { it.id == currentId }?.text?.isBlank() == true) return currentId
        if (preview != null && !attempt { currentId = client.range(podcast, requireNotNull(currentId), preview) }) return null
        if (!commits.filterKeys { it != "body" }.values.toList().all { it() }) return null
        return currentId
    }
    val latestPrepare by rememberUpdatedState<CommitPodcastComment>({ prepare(it) })
    val register by rememberUpdatedState(registerCommit)
    DisposableEffect(editingId != null) {
        if (editingId != null) register { latestPrepare(it) }
        onDispose { register(null) }
    }
    fun accept() {
        val id = prepare(rangePreview) ?: return
        if (attempt { client.finish(podcast, id) }) { focusManager.clearFocus(); keyboard?.hide(); accepted(id); edit(null) }
    }
    fun deleteComment() {
        if (commits["body"]?.invoke() == false) return
        // Keep the latest valid cut and text. An incomplete time must not block deletion.
        if (rangePreview != null && !attempt { currentId = client.range(podcast, requireNotNull(currentId), rangePreview) }) return
        commits.filterKeys { it != "body" }.values.toList().forEach { it() }
        val id = currentId ?: return
        if (attempt { client.deleteComment(podcast, id) }) { focusManager.clearFocus(); keyboard?.hide(); edit(null) }
    }
    fun open() {
        val id = if (editingId != null) prepare(rangePreview) ?: return else null
        scope.launch {
            try {
                id?.let { client.finish(podcast, it) }
                val target = id?.takeIf { client.state.value[podcast.id]?.rows?.any { row -> row.id == it } == true }
                edit(target)
                client.open(podcast, target)
                error = null
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = (if (AppLanguage.swedish) "Det gick inte att öppna Sir Knote: ${e.localizedMessage.orEmpty()}" else "Could not open Sir Knote: ${e.localizedMessage.orEmpty()}"); retry = { open() } }
        }
    }
    LaunchedEffect(lifecycle, podcast.id) { lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { client.watch(podcast) } }
    LaunchedEffect(revealAccepted, editingId) {
        if (revealAccepted != null && (editingId != null || rows.none { it.id == revealAccepted })) revealed()
    }
    Column(Modifier.fillMaxWidth()) {
        if (editingId != null) Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp).clip(PodSmall)
            .clickable(onClickLabel = uiText("Continue in Sir Knote", "Fortsätt i Sir Knote")) { open() }.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_sir_knote), contentDescription = null, tint = androidx.compose.ui.graphics.Color.Unspecified, modifier = Modifier.size(20.dp))
            Text(state.title ?: podcast.title, Modifier.padding(start = 8.dp), color = Orange, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        rows.forEach { row -> key(row.id) {
            val editing = row.id == editingId
            val window = if (editing) rangePreview ?: state.windows[row.id] else state.windows[row.id]
            val requester = remember { FocusRequester() }
            val rowCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
            val textCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
            val center by rememberUpdatedState(centerEditor)
            val reveal by rememberUpdatedState(revealCaret)
            var focused by remember { mutableStateOf(false) }
            var draft by rememberSaveable(row.id, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(row.text)) }
            var synced by rememberSaveable(row.id) { mutableStateOf(row.text) }
            val layout = remember { arrayOfNulls<TextLayoutResult>(1) }
            val latestDraft by rememberUpdatedState(draft)
            val density = LocalDensity.current
            val timestampValues = window?.let { listOf(clock(it.startMs), clock(it.endMs)) } ?: listOf(clock(row.position.positionMs))
            val timestampWidthPx = timestampValues.maxOf { timestampMeasurer.measure(AnnotatedString(it), timestampStyle, maxLines = 1, softWrap = false).size.width }
            val timestampWidth = with(density) { timestampWidthPx.toDp() + 4.dp }.coerceAtLeast(48.dp)
            val ime = WindowInsets.ime.getBottom(density)
            val viewport = with(density) { viewportHeight.toPx() }
            // Acceptance restores the cover and changes text wrapping. Reveal the saved
            // occurrence only once in the final viewport, including the top of a long note.
            LaunchedEffect(revealAccepted, ime, viewport) {
                if (revealAccepted == row.id && !editing && ime == 0) {
                    withFrameNanos { }
                    rowCoordinates[0]?.takeIf { it.isAttached }?.let {
                        val origin = it.localToRoot(Offset.Zero)
                        reveal(Rect(origin, androidx.compose.ui.geometry.Size(it.size.width.toFloat(), minOf(viewport, it.size.height.toFloat()))))
                    }
                    revealed()
                }
            }
            LaunchedEffect(row.text, focused) {
                if (!focused && draft.text == synced) { draft = TextFieldValue(row.text, TextRange(row.text.length)); synced = row.text }
            }
            LaunchedEffect(editing) { if (editing) { requester.requestFocus(); keyboard?.show() } }
            suspend fun showCaret() {
                val location = textCoordinates[0]?.takeIf { it.isAttached } ?: return
                val measured = layout[0] ?: return
                val cursor = measured.getCursorRect(latestDraft.selection.end.coerceIn(0, measured.layoutInput.text.length))
                reveal(cursor.translate(location.localToRoot(Offset.Zero)).inflate(with(density) { 12.dp.toPx() }))
            }
            if (editing) {
                var centered by remember { mutableStateOf(false) }
                val resumed = lifecycle.lifecycle.currentStateAsState().value == Lifecycle.State.RESUMED
                val active = focused && resumed && LocalWindowInfo.current.isWindowFocused
                // Center only when entering the editor. On return or IME changes,
                // wait for the viewport to settle and reveal just the caret line.
                LaunchedEffect(active, viewport, ime) {
                    if (!active) return@LaunchedEffect
                    delay(100)
                    if (!centered) {
                        rowCoordinates[0]?.takeIf { it.isAttached }?.let {
                            center(Rect(it.localToRoot(Offset.Zero), androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())))
                            centered = true
                        }
                    }
                    withFrameNanos { }
                    showCaret()
                }
            }
            LaunchedEffect(focused, draft.text, draft.selection) {
                if (focused) { delay(50); showCaret() }
            }
            val write by rememberUpdatedState({
                if (draft.text == synced) true else attempt {
                    client.text(podcast, if (editing) currentId ?: row.id else row.id, draft.text); synced = draft.text
                }
            })
            DisposableEffect(editing, row.id) {
                val callback = { write() }
                if (editing) commits["body"] = callback
                onDispose { if (commits["body"] === callback) commits.remove("body") }
            }
            var startError by rememberSaveable(editing) { mutableStateOf<String?>(null) }
            var endError by rememberSaveable(editing) { mutableStateOf<String?>(null) }
            Row(Modifier.fillMaxWidth().onGloballyPositioned { rowCoordinates[0] = it }.padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.width(timestampWidth)) {
                    if (editing && window != null) {
                        val endFocus = remember { FocusRequester() }
                        fun changeTime(value: Long, start: Boolean) {
                            val id = currentId ?: row.id
                            val latest = client.state.value[podcast.id]?.windows?.get(id) ?: window
                            val next = if (start) ClipWindow(value, latest.endMs) else ClipWindow(latest.startMs, value)
                            require(next.startMs <= next.endMs) { uiText("Start must not be after end.", "Starttiden får inte vara efter sluttiden.") }
                            require(total == null || next.endMs <= total) { uiText("End is past the episode.", "Sluttiden är efter avsnittets slut.") }
                            currentId = client.range(podcast, id, next); edit(currentId)
                        }
                        ClipTimeField(row.id, window.startMs, uiText("Audio start time", "Ljudets starttid"), Modifier.fillMaxWidth(), commits, { startError = it }, next = { endFocus.requestFocus() }) { changeTime(it, true) }
                        ClipTimeField(row.id, window.endMs, uiText("Audio end time", "Ljudets sluttid"), Modifier.fillMaxWidth(), commits, { endError = it }, requester = endFocus) { changeTime(it, false) }
                    } else {
                        Text(window?.let { if (it.hasAudio) "${clock(it.startMs)}\n${clock(it.endMs)}" else clock(it.startMs) } ?: clock(row.position.positionMs), Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clickable(onClickLabel = uiText("Go to comment timestamp", "Gå till kommentarens tidsstämpel")) { seek(window?.startMs ?: row.position.positionMs) }.padding(top = 8.dp),
                            color = TimeBlue, style = Figures, fontSize = 14.sp, lineHeight = 20.sp)
                    }
                }
                BasicTextField(draft, { value -> draft = value; attempt { client.text(podcast, if (editing) currentId ?: row.id else row.id, value.text); synced = value.text } },
                    Modifier.weight(1f).padding(start = 6.dp, end = if (editing) 8.dp else 0.dp).heightIn(min = 48.dp)
                        .padding(vertical = 8.dp).onGloballyPositioned { textCoordinates[0] = it }.focusRequester(requester)
                        .onFocusChanged { focused = it.isFocused; if (it.isFocused && !editing) edit(row.id) }
                        .semantics { contentDescription = (if (AppLanguage.swedish) "Anteckning vid ${clock(row.position.positionMs)}" else "Note at ${clock(row.position.positionMs)}") },
                    cursorBrush = SolidColor(Orange), onTextLayout = { layout[0] = it },
                    decorationBox = { inner -> Box { if (draft.text.isEmpty()) Text(uiText("Your thought…", "Din tanke…"), color = Muted, fontSize = 16.sp, lineHeight = 24.sp); inner() } },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink, fontSize = 16.sp, lineHeight = 24.sp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Default))
                if (editing) Column(horizontalAlignment = Alignment.End) {
                    Button({ accept() }, shape = PodSmall, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.heightIn(min = 48.dp)
                        .semantics { contentDescription = uiText("Accept comment", "Godkänn kommentar") }) { Text(uiText("Accept", "Godkänn")) }
                    Tool(Mark.Delete, uiText("Delete comment", "Ta bort kommentar"), tint = Muted, glyph = 18.dp) { deleteComment() }
                }
            }
            (startError ?: endError)?.let { validation ->
                val requester = remember { BringIntoViewRequester() }
                Text(validation, Modifier.fillMaxWidth().bringIntoViewRequester(requester)
                    .semantics { liveRegion = LiveRegionMode.Polite }, color = Danger, fontSize = 14.sp, lineHeight = 19.sp)
                LaunchedEffect(validation) { requester.bringIntoView() }
            }
            state.clips[row.id]?.takeIf { it.isNotBlank() }?.let { clip -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(clip, Modifier.weight(1f), color = if (clip.isClipFailure()) Danger else Muted, fontSize = 12.sp)
                if (clip.isClipFailure()) TextButton({ client.retryClip(podcast, row.id) }) { Text(uiText("Retry clip", "Försök igen med klippet")) }
            } }
        } }
        error?.let { failure -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(failure, Modifier.weight(1f), color = Danger, fontSize = 14.sp)
            TextButton({ retry?.invoke() ?: client.refresh(podcast) }) { Text(uiText("Retry", "Försök igen")) }
        } }
        if (error == null && state.error != null && (rows.isNotEmpty() || state.pending)) {
            var details by rememberSaveable(episode.id) { mutableStateOf(false) }
            Text(uiText("Notes saved on this phone.", "Anteckningar sparade på telefonen.") + " " + state.connectionMessage,
                Modifier.fillMaxWidth().padding(top = 6.dp), color = Muted, fontSize = 14.sp, lineHeight = 19.sp)
            Row {
                TextButton({ client.refresh(podcast) }) { Text(uiText("Retry", "Försök igen")) }
                TextButton({ details = !details }) {
                    Text(if (details) uiText("Hide details", "Dölj detaljer") else uiText("Details", "Detaljer"), color = Muted)
                }
            }
            if (details) Text(state.error, color = Muted, fontSize = 13.sp)
        }
        // Extra scroll extent makes room below the editor so its row can sit at viewport center.
        if (editingId != null) Spacer(Modifier.height(viewportHeight * .55f))
    }
}

/** A time is still the time while editing; incomplete input stays beside its boundary. */
@Composable private fun ClipTimeField(id: String, milliseconds: Long, label: String, modifier: Modifier, commits: MutableMap<String, () -> Boolean>, report: (String?) -> Unit, requester: FocusRequester? = null, next: (() -> Unit)? = null, change: (Long) -> Unit) {
    var draft by rememberSaveable(id) { mutableStateOf(clock(milliseconds)) }
    var focused by remember { mutableStateOf(false) }
    var synchronizedMs by rememberSaveable(id) { mutableLongStateOf(milliseconds) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(milliseconds) { if (milliseconds != synchronizedMs) { draft = clock(milliseconds); synchronizedMs = milliseconds; report(null) } }
    fun commit(): Boolean {
        if (draft == clock(milliseconds)) { report(null); return true }
        return try {
            val parsed = requireNotNull(parsePodcastClipTime(draft)) { uiText("Use m:ss or h:mm:ss.", "Använd m:ss eller h:mm:ss.") }
            change(parsed)
            draft = clock(parsed)
            report(null)
            true
        } catch (e: Exception) { report(e.localizedMessage ?: uiText("Check this time.", "Kontrollera tiden.")); false }
    }
    val latestCommit by rememberUpdatedState({ commit() })
    DisposableEffect(id, label) {
        val callback = { latestCommit() }
        commits[label] = callback
        onDispose { if (commits[label] === callback) commits.remove(label) }
    }
    Column(modifier) {
        BasicTextField(draft, { draft = it; report(null) },
            Modifier.fillMaxWidth().heightIn(min = 40.dp).then(if (requester != null) Modifier.focusRequester(requester) else Modifier).onFocusChanged {
                val leaving = focused && !it.isFocused
                focused = it.isFocused
                if (leaving) commit()
            }.semantics { contentDescription = label }.padding(vertical = 8.dp),
            singleLine = true, cursorBrush = SolidColor(Orange),
            textStyle = MaterialTheme.typography.bodyMedium.merge(Figures).copy(color = TimeBlue, fontSize = 14.sp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = if (next != null) ImeAction.Next else ImeAction.Done),
            keyboardActions = KeyboardActions(onNext = { if (commit()) next?.invoke() },
                onDone = { if (commit()) focus.clearFocus() }))
    }
}

internal fun parsePodcastClipTime(value: String): Long? {
    val parts = value.trim().split(':')
    if (parts.size !in 2..3 || parts.any { it.isEmpty() || it.any { c -> !c.isDigit() } }) return null
    val numbers = parts.map { it.toLongOrNull() ?: return null }
    if (numbers.last() > 59 || numbers.size == 3 && numbers[1] > 59) return null
    var seconds = 0L
    numbers.forEach { if (seconds > 31_536_000) return null; seconds = seconds * 60 + it }
    return (seconds * 1000).takeIf { seconds <= 31_536_000 }
}
