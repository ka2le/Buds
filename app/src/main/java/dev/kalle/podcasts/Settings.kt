@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.podcasts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * General settings (podcastId null) or one podcast's. A podcast shows its effective values;
 * a value it customises carries a local "Use default (…)" naming what it would go back to.
 */
@Composable fun SettingsScreen(library: Library, podcastId: String?, repo: PodcastRepository, close: () -> Unit, openGroups: () -> Unit, unsubscribe: (Podcast) -> Unit) {
    val podcast = library.podcast(podcastId.orEmpty())
    val defaults = library.preferences
    val effective = if (podcast == null) defaults else library.effective(podcast.id)
    val custom = podcast?.overrides ?: Overrides()
    var pendingOrder by remember { mutableStateOf<EpisodeOrder?>(null) }
    var confirmUnsubscribe by remember { mutableStateOf(false) }
    var confirmMarkAll by remember { mutableStateOf(false) }
    val episodes = library.episodes.filter { it.podcastId == podcastId }
    val downloads = episodes.count { it.localFile != null }
    // Marking everything played deletes every download when delete-finished applies: worth a question.
    val removedByMarkAll = if (effective.deleteFinished) downloads else 0
    val scroll = rememberLazyListState()
    val headphoneResume by repo.headphoneResumeEnabled.collectAsState()
    val headphoneError by repo.headphoneResumeError.collectAsState()
    var headphoneHelp by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    fun overrides(change: (Overrides) -> Overrides) { podcast?.let { p -> repo.scope.launch { repo.setOverrides(p.id, change) } } }
    fun prefs(change: (Preferences) -> Preferences) { repo.scope.launch { repo.setPreferences(change) } }
    Column(Modifier.fillMaxSize()) {
        TopBar {
            Buds()
            Spacer(Modifier.width(4.dp))
            if (podcast != null) Artwork(podcast.artwork, podcast.title, Modifier.padding(end = 10.dp).size(34.dp), PodSmall)
            Text(podcast?.title ?: "Settings", Modifier.weight(1f).padding(end = 12.dp), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Tool(Mark.Settings, "Close settings", onClick = close)
        }
        LazyColumn(state = scroll, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 28.dp)) {
            item("speed") {
                SettingLabel("Playback speed", if (custom.speed != null) speedLabel(defaults.speed) else null) { overrides { it.copy(speed = null) } }
                SpeedControl(effective.speed, { value -> if (podcast == null) prefs { it.copy(speed = value) } else overrides { it.copy(speed = value) } }, Modifier.padding(bottom = 6.dp))
            }
            item("auto") {
                SettingSwitch("Download new episodes", effective.autoDownload, if (custom.autoDownload != null) onOff(defaults.autoDownload) else null, { overrides { it.copy(autoDownload = null) } }) { value ->
                    if (podcast == null) prefs { it.copy(autoDownload = value) } else overrides { it.copy(autoDownload = value) }
                }
            }
            item("delete") {
                SettingSwitch("Delete episodes when finished", effective.deleteFinished, if (custom.deleteFinished != null) onOff(defaults.deleteFinished) else null, { overrides { it.copy(deleteFinished = null) } }) { value ->
                    if (podcast == null) prefs { it.copy(deleteFinished = value) } else overrides { it.copy(deleteFinished = value) }
                }
            }
            if (podcast == null) item("next") {
                SettingSwitch("Play the next download when an episode ends", defaults.playNext, null, {}) { value -> prefs { it.copy(playNext = value) } }
            }
            if (podcast == null) item("headphones") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SettingSwitch("Use Buds for headphone Play", headphoneResume, null, {}, repo::setHeadphoneResume) }
                    Box {
                        @Suppress("DEPRECATION")
                        TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                            tooltip = { PlainTooltip(containerColor = Raised, contentColor = Ink, shape = PodSmall) { Text("About headphone Play") } }, state = rememberTooltipState()) {
                            IconButton({ headphoneHelp = !headphoneHelp }, Modifier.semantics { stateDescription = if (headphoneHelp) "Expanded" else "Collapsed" }) {
                                Icon(Icons.Outlined.Info, "About headphone Play", tint = Muted)
                            }
                        }
                        DropdownMenu(headphoneHelp, { headphoneHelp = false }, shape = PodMedium, containerColor = Raised) {
                            Text("A brief silent clip makes Buds ready for the headphone Play button when headphones connect, or other media stops while they’re connected. Your podcast stays paused. Active media is left alone. Android keeps a silent standby notification while this is on.",
                                Modifier.widthIn(max = 288.dp).padding(horizontal = 16.dp, vertical = 8.dp), color = Ink, fontSize = 14.sp, lineHeight = 20.sp)
                        }
                    }
                }
                headphoneError?.let { message ->
                    Text(message, color = Danger, fontSize = 14.sp)
                    Row {
                        TextButton(repo::retryHeadphoneResume) { Text("Retry", color = Orange) }
                        if (message.contains("Android app settings")) TextButton({
                            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:${context.packageName}")))
                        }) { Text("App settings", color = Orange) }
                    }
                }
            }
            item("groups") { ActionRow("Playback groups", navigation = true, onClick = openGroups) }
            item("order") {
                SettingLabel("Episode order", if (custom.order != null) orderLabel(defaults.order) else null) { overrides { it.copy(order = null) } }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)) {
                    EpisodeOrder.entries.forEachIndexed { index, order ->
                        SegmentedButton(selected = effective.order == order, onClick = {
                            if (effective.order == order) return@SegmentedButton
                            if (podcast != null) overrides { it.copy(order = order) }
                            else if (library.podcasts.any { it.overrides.order != null }) pendingOrder = order else repo.scope.launch { repo.changeOrder(order, false) }
                        }, shape = SegmentedButtonDefaults.itemShape(index, 2, PodMedium), icon = {},
                            colors = SegmentedButtonDefaults.colors(activeContainerColor = Orange.copy(alpha = .16f), activeContentColor = Orange, activeBorderColor = Orange.copy(alpha = .7f), inactiveContainerColor = Background, inactiveContentColor = Ink, inactiveBorderColor = Hairline),
                            modifier = Modifier.heightIn(min = 48.dp)) { Text(orderLabel(order), fontSize = 15.sp, fontWeight = FontWeight.Medium) }
                    }
                }
            }
            if (podcast != null) {
                item("actions-header") {
                    Row(Modifier.padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Episodes", color = Muted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        GroupRule(Modifier.padding(start = 10.dp).weight(1f).height(8.dp))
                    }
                }
                item("mark-all-played") { ActionRow("Mark all played") { if (removedByMarkAll > 0) confirmMarkAll = true else repo.scope.launch { repo.markAll(podcast.id, true) } } }
                item("mark-all-unplayed") { ActionRow("Mark all unplayed") { repo.scope.launch { repo.markAll(podcast.id, false) } } }
                item("unsubscribe") { ActionRow("Unsubscribe", danger = true) { if (downloads > 0) confirmUnsubscribe = true else unsubscribe(podcast) } }
                item("url") { FeedUrl(podcast.url) }
            }
        }
    }
    pendingOrder?.let { order -> AlertDialog(onDismissRequest = { pendingOrder = null }, title = { Text("Update custom orders too?") }, text = { Text("Some podcasts use their own episode order.") }, confirmButton = { TextButton({ pendingOrder = null; repo.scope.launch { repo.changeOrder(order, true) } }) { Text("Update all", color = Orange) } }, dismissButton = { TextButton({ pendingOrder = null; repo.scope.launch { repo.changeOrder(order, false) } }) { Text("Keep custom", color = Ink) } }) }
    if (confirmMarkAll && podcast != null) AlertDialog(onDismissRequest = { confirmMarkAll = false }, title = { Text("Mark all played?") }, text = { Text("This also deletes $removedByMarkAll downloaded ${if (removedByMarkAll == 1) "episode" else "episodes"}.") },
        confirmButton = { TextButton({ confirmMarkAll = false; repo.scope.launch { repo.markAll(podcast.id, true) } }) { Text("Mark played", color = Danger) } }, dismissButton = { TextButton({ confirmMarkAll = false }) { Text("Cancel", color = Ink) } })
    if (confirmUnsubscribe && podcast != null) AlertDialog(onDismissRequest = { confirmUnsubscribe = false }, title = { Text("Unsubscribe from ${podcast.title}?") }, text = { Text("This also deletes $downloads downloaded ${if (downloads == 1) "episode" else "episodes"}.") },
        confirmButton = { TextButton({ confirmUnsubscribe = false; unsubscribe(podcast) }) { Text("Unsubscribe", color = Danger) } }, dismissButton = { TextButton({ confirmUnsubscribe = false }) { Text("Cancel", color = Ink) } })
}

private fun onOff(value: Boolean) = if (value) "On" else "Off"
private fun orderLabel(order: EpisodeOrder) = if (order == EpisodeOrder.OLDEST) "Oldest first" else "Newest first"

/** A setting's name; when customised, "Use default (value)" sits right beside it. */
@Composable private fun SettingLabel(text: String, defaultValue: String?, reset: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Medium)
        if (defaultValue != null) UseDefault(text, defaultValue, reset)
    }
}

@Composable private fun UseDefault(setting: String, defaultValue: String, reset: () -> Unit) {
    TextButton(reset, shape = PodSmall, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.semantics { contentDescription = "Use default for $setting, $defaultValue" }) {
        Text("Use default ($defaultValue)", color = Orange, fontSize = 13.sp)
    }
}

/** The whole row toggles. */
@Composable private fun SettingSwitch(text: String, checked: Boolean, defaultValue: String?, reset: () -> Unit, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).toggleable(checked, role = Role.Switch, onValueChange = change), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp)
            if (defaultValue != null) UseDefault(text, defaultValue, reset)
        }
        Switch(checked, null, colors = SwitchDefaults.colors(checkedThumbColor = Chrome, checkedTrackColor = Orange, checkedBorderColor = Orange, uncheckedThumbColor = Muted, uncheckedTrackColor = Raised, uncheckedBorderColor = Hairline))
    }
}

@Composable private fun ActionRow(text: String, danger: Boolean = false, navigation: Boolean = false, onClick: () -> Unit) {
    Text(text, Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 14.dp), color = if (danger) Danger else if (navigation) Orange else Ink, fontSize = 16.sp)
}

/** The feed address, for when a feed misbehaves or is to be shared. Tap copies it. */
@Composable private fun FeedUrl(url: String) {
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1800); copied = false } }
    Column(Modifier.fillMaxWidth().padding(top = 14.dp).clickable(onClickLabel = "Copy feed URL") { clipboard.setText(AnnotatedString(url)); copied = true }.padding(vertical = 8.dp)) {
        Text(if (copied) "Copied" else "Feed URL", color = if (copied) Orange else Muted, fontSize = 13.sp)
        Text(url, color = Muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
