@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package dev.kalle.podcasts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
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
    var pendingOrder by rememberSaveable { mutableStateOf<EpisodeOrder?>(null) }
    var confirmUnsubscribe by remember { mutableStateOf(false) }
    var confirmMarkAll by remember { mutableStateOf(false) }
    val episodes = library.episodes.filter { it.podcastId == podcastId }
    val downloads = episodes.count { it.localFile != null }
    // Marking everything played deletes every download when delete-finished applies: worth a question.
    val removedByMarkAll = if (effective.deleteFinished) downloads else 0
    val scroll = rememberLazyListState()
    val lockOutput by repo.lockAudioOutput.collectAsState()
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
            Text(podcast?.title ?: uiText("Settings", "Inställningar"), Modifier.weight(1f).padding(end = 12.dp), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Tool(Mark.Settings, uiText("Close settings", "Stäng inställningar"), onClick = close)
        }
        LazyColumn(state = scroll, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 28.dp)) {
            item("playback-header") { SettingsHeading(uiText("Playback", "Uppspelning"), Icons.Outlined.PlayCircle) }
            item("speed") {
                SettingLabel(uiText("Playback speed", "Uppspelningshastighet"), if (custom.speed != null) speedLabel(defaults.speed) else null) { overrides { it.copy(speed = null) } }
                SpeedControl(effective.speed, { value -> if (podcast == null) prefs { it.copy(speed = value) } else overrides { it.copy(speed = value) } }, Modifier.padding(bottom = 6.dp))
            }
            item("order") {
                SettingSwitch(uiText("Newest first", "Nyast först"), effective.order == EpisodeOrder.NEWEST,
                    if (custom.order != null) onOff(defaults.order == EpisodeOrder.NEWEST) else null,
                    { overrides { it.copy(order = null) } }) { newest ->
                    val order = if (newest) EpisodeOrder.NEWEST else EpisodeOrder.OLDEST
                    when {
                        podcast != null -> overrides { it.copy(order = order) }
                        library.podcasts.any { it.overrides.order != null } -> pendingOrder = order
                        else -> repo.scope.launch { repo.changeOrder(order, false) }
                    }
                }
            }
            if (podcast == null) item("next") {
                SettingSwitch(uiText("Autoplay next", "Spela nästa automatiskt"), defaults.playNext, null, {}) { value -> prefs { it.copy(playNext = value) } }
            }
            item("groups") {
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(role = Role.Button, onClick = openGroups)
                    .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(uiText("Playback groups", "Uppspelningsgrupper"), color = Orange, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        if (podcast != null) Text(uiText("All podcasts", "Alla poddar"), color = Muted, fontSize = 13.sp)
                    }
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Orange)
                }
            }
            if (podcast == null) item("lock-output") {
                SettingSwitch(uiText("Lock audio output during playback", "Lås ljudutgång under uppspelning"),
                    lockOutput, null, {}, change = repo::setLockAudioOutput)
            }
            if (podcast == null) item("headphones") {
                SettingSwitch(uiText("Headphone Play", "Spela via hörlurar"), headphoneResume, null, {}, accessory = {
                    Box {
                        @Suppress("DEPRECATION")
                        TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                            tooltip = { PlainTooltip(containerColor = Raised, contentColor = Ink, shape = PodSmall) { Text(uiText("About headphone Play", "Om uppspelning via hörlurar")) } }, state = rememberTooltipState()) {
                            IconButton({ headphoneHelp = !headphoneHelp }, Modifier.semantics { stateDescription = if (headphoneHelp) uiText("Expanded", "Utfälld") else uiText("Collapsed", "Hopfälld") }) {
                                Icon(Icons.Outlined.Info, uiText("About headphone Play", "Om uppspelning via hörlurar"), tint = Muted)
                            }
                        }
                        DropdownMenu(headphoneHelp, { headphoneHelp = false }, shape = PodMedium, containerColor = Raised) {
                            Text(uiText("A brief silent clip makes Buds ready for the headphone Play button when headphones connect, or other media stops while they’re connected. Your podcast stays paused. Active media is left alone. Android keeps a silent standby notification while this is on.", "Ett kort tyst ljud gör Buds redo för hörlurarnas uppspelningsknapp när hörlurarna ansluts eller när andra medier stannar medan hörlurarna är anslutna. Podden förblir pausad. Pågående uppspelning påverkas inte. Android visar en tyst avisering så länge vänteläget är på."),
                                Modifier.widthIn(max = 288.dp).padding(horizontal = 16.dp, vertical = 8.dp), color = Ink, fontSize = 14.sp, lineHeight = 20.sp)
                        }
                    }
                }, change = repo::setHeadphoneResume)
                headphoneError?.let { message ->
                    Text(message, color = Danger, fontSize = 14.sp)
                    Row {
                        TextButton(repo::retryHeadphoneResume) { Text(uiText("Retry", "Försök igen"), color = Orange) }
                        if (message.hasAndroidSettingsAction()) TextButton({
                            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:${context.packageName}")))
                        }) { Text(uiText("App settings", "Appinställningar"), color = Orange) }
                    }
                }
            }
            item("downloads-header") { SettingsHeading(uiText("Downloads", "Hämtningar")) { Glyph(Mark.Download, Muted, Modifier.size(20.dp)) } }
            item("auto") {
                SettingSwitch(uiText("Download new episodes", "Hämta nya avsnitt"), effective.autoDownload, if (custom.autoDownload != null) onOff(defaults.autoDownload) else null, { overrides { it.copy(autoDownload = null) } }) { value ->
                    if (podcast == null) prefs { it.copy(autoDownload = value) } else overrides { it.copy(autoDownload = value) }
                }
            }
            item("delete") {
                SettingSwitch(uiText("Delete after playback", "Ta bort efter uppspelning"), effective.deleteFinished, if (custom.deleteFinished != null) onOff(defaults.deleteFinished) else null, { overrides { it.copy(deleteFinished = null) } }) { value ->
                    if (podcast == null) prefs { it.copy(deleteFinished = value) } else overrides { it.copy(deleteFinished = value) }
                }
            }
            if (podcast == null) item("app-language") { LanguageChoice() }
            if (podcast != null) {
                item("actions-header") { SettingsHeading(uiText("Episodes", "Avsnitt"), Icons.AutoMirrored.Outlined.List) }
                item("mark-all-played") { ActionRow(uiText("Mark all played", "Markera alla som spelade")) { if (removedByMarkAll > 0) confirmMarkAll = true else repo.scope.launch { repo.markAll(podcast.id, true) } } }
                item("mark-all-unplayed") { ActionRow(uiText("Mark all unplayed", "Markera alla som ospelade")) { repo.scope.launch { repo.markAll(podcast.id, false) } } }
                item("subscription-header") { SettingsHeading(uiText("Subscription", "Prenumeration"), Icons.Outlined.RssFeed) }
                item("url") { FeedUrl(podcast.url) }
                item("unsubscribe") { ActionRow(uiText("Unsubscribe", "Avsluta prenumeration"), danger = true) { if (downloads > 0) confirmUnsubscribe = true else unsubscribe(podcast) } }
            }
        }
    }
    pendingOrder?.let { order ->
        fun applyOrder(clearCustom: Boolean) {
            pendingOrder = null
            repo.scope.launch { repo.changeOrder(order, clearCustom) }
        }
        AlertDialog(
            onDismissRequest = { pendingOrder = null },
            title = { Text(uiText("Update custom orders too?", "Även uppdatera egna sorteringar?")) },
            text = { Text((if (AppLanguage.swedish) "Ny standard blir ${if (order == EpisodeOrder.NEWEST) "nyast" else "äldst"} först." else "The new default will be ${if (order == EpisodeOrder.NEWEST) "newest" else "oldest"} first.")) },
            confirmButton = { TextButton({ applyOrder(true) }) { Text(uiText("Update all", "Uppdatera alla"), color = Orange) } },
            dismissButton = {
                TextButton({ pendingOrder = null }) { Text(uiText("Cancel", "Avbryt"), color = Ink) }
                TextButton({ applyOrder(false) }) { Text(uiText("Keep custom", "Behåll egna"), color = Ink) }
            }
        )
    }
    if (confirmMarkAll && podcast != null) AlertDialog(onDismissRequest = { confirmMarkAll = false }, title = { Text(uiText("Mark all played?", "Markera alla som spelade?")) }, text = { Text((if (AppLanguage.swedish) "Då tas även ${if (removedByMarkAll == 1) "ett hämtat avsnitt" else "$removedByMarkAll hämtade avsnitt"} bort." else "This also deletes $removedByMarkAll downloaded ${if (removedByMarkAll == 1) "episode" else "episodes"}.")) },
        confirmButton = { TextButton({ confirmMarkAll = false; repo.scope.launch { repo.markAll(podcast.id, true, allowCleanup = true) } }) { Text(uiText("Mark played", "Markera som spelat"), color = Danger) } }, dismissButton = { TextButton({ confirmMarkAll = false }) { Text(uiText("Cancel", "Avbryt"), color = Ink) } })
    if (confirmUnsubscribe && podcast != null) AlertDialog(onDismissRequest = { confirmUnsubscribe = false }, title = { Text((if (AppLanguage.swedish) "Avsluta prenumerationen på ${podcast.title}?" else "Unsubscribe from ${podcast.title}?")) }, text = { Text((if (AppLanguage.swedish) "Då tas även ${if (downloads == 1) "ett hämtat avsnitt" else "$downloads hämtade avsnitt"} bort." else "This also deletes $downloads downloaded ${if (downloads == 1) "episode" else "episodes"}.")) },
        confirmButton = { TextButton({ confirmUnsubscribe = false; unsubscribe(podcast) }) { Text(uiText("Unsubscribe", "Avsluta prenumeration"), color = Danger) } }, dismissButton = { TextButton({ confirmUnsubscribe = false }) { Text(uiText("Cancel", "Avbryt"), color = Ink) } })
}

private fun onOff(value: Boolean) = if (value) uiText("On", "På") else uiText("Off", "Av")

@Composable private fun SettingsHeading(title: String, icon: ImageVector) {
    SettingsHeading(title) { Icon(icon, null, Modifier.size(20.dp), tint = Muted) }
}

@Composable private fun SettingsHeading(title: String, icon: @Composable () -> Unit) {
    Row(Modifier.padding(top = 12.dp, bottom = 4.dp).semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically) {
        icon()
        Text(title, Modifier.padding(start = 8.dp), color = Muted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        GroupRule(Modifier.padding(start = 10.dp).weight(1f).height(8.dp))
    }
}

/** A setting's name; when customised, "Use default (value)" sits right beside it. */
@Composable private fun SettingLabel(text: String, defaultValue: String?, reset: () -> Unit) {
    FlowRow(Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.Center, itemVerticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        if (defaultValue != null) UseDefault(text, defaultValue, reset)
    }
}

@Composable private fun UseDefault(setting: String, defaultValue: String, reset: () -> Unit) {
    TextButton(reset, shape = PodSmall, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.semantics { contentDescription = (if (AppLanguage.swedish) "Använd standardvärdet för $setting, $defaultValue" else "Use default for $setting, $defaultValue") }) {
        Text((if (AppLanguage.swedish) "Använd standard ($defaultValue)" else "Use default ($defaultValue)"), color = Orange, fontSize = 13.sp)
    }
}

/** The whole row toggles. */
@Composable private fun SettingSwitch(text: String, checked: Boolean, defaultValue: String?, reset: () -> Unit, accessory: @Composable (() -> Unit)? = null, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).toggleable(checked, role = Role.Switch, onValueChange = change), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp, top = if (defaultValue != null) 10.dp else 0.dp)) {
            Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp)
            if (defaultValue != null) UseDefault(text, defaultValue, reset)
        }
        accessory?.invoke()
        Switch(checked, null, colors = SwitchDefaults.colors(checkedThumbColor = Chrome, checkedTrackColor = Orange, checkedBorderColor = Orange, uncheckedThumbColor = Muted, uncheckedTrackColor = Raised, uncheckedBorderColor = Hairline))
    }
}

@Composable private fun ActionRow(text: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(text, Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 14.dp), color = if (danger) Danger else Ink, fontSize = 16.sp)
}

/** The feed address, for when a feed misbehaves or is to be shared. Tap copies it. */
@Composable private fun FeedUrl(url: String) {
    @Suppress("DEPRECATION") val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1800); copied = false } }
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = uiText("Copy feed URL", "Kopiera flödesadress")) { clipboard.setText(AnnotatedString(url)); copied = true }.padding(vertical = 8.dp)) {
        Text(if (copied) uiText("Copied", "Kopierad") else uiText("Feed URL", "Flödesadress"), color = if (copied) Orange else Muted, fontSize = 13.sp)
        Text(url, color = Muted, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
