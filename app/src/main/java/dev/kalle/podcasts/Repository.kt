package dev.kalle.podcasts

import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.AtomicFile
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class PodcastsApplication : Application() {
    lateinit var repository: PodcastRepository
    override fun onCreate() {
        super.onCreate()
        AppLanguage.load(this)
        repository = PodcastRepository(this)
        PodcastNotesClient.get(this).resumeClips()
        getSystemService(JobScheduler::class.java).schedule(JobInfo.Builder(601, ComponentName(this, RefreshJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(6 * 60 * 60 * 1000L).build())
    }
}
val Context.repository: PodcastRepository get() = (applicationContext as PodcastsApplication).repository
data class DownloadProgress(val bytes: Long = 0, val total: Long = -1)

class PodcastRepository(private val context: Context) {
    private val headphonePreferences = context.getSharedPreferences("headphones", Context.MODE_PRIVATE)
    val headphoneResumeEnabled = MutableStateFlow(headphonePreferences.getBoolean("resume", false))
    val headphoneResumeError = MutableStateFlow<String?>(null)
    val listeningNotice = MutableStateFlow<String?>(null)
    var appVisible = false
    var ownsAudio = false
    var ownAudioEndedAt = 0L
    fun setHeadphoneResume(enabled: Boolean) {
        headphonePreferences.edit().putBoolean("resume", enabled).apply()
        headphoneResumeEnabled.value = enabled
        headphoneResumeError.value = null
        HeadphoneStandbyService.reconcile(context)
    }
    fun retryHeadphoneResume() = HeadphoneStandbyService.reconcile(context)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val file = AtomicFile(File(context.filesDir, "library.json"))
    val audioDirectory = File(context.filesDir, "audio").apply { mkdirs() }
    val storageError = MutableStateFlow<String?>(null)
    private var readBlocked = false
    private var recoveryCopy: File? = null
    private val mutable = MutableStateFlow(load())
    init { audioDirectory.listFiles()?.filter { it.extension == "part" }?.forEach { it.delete() } }
    val library: StateFlow<Library> = mutable
    val artworkCache = ArtworkCache(File(context.filesDir, "artwork")) {
        val library = mutable.value
        (library.podcasts.mapNotNull { it.artwork } + library.episodes.filter { it.localFile != null }.mapNotNull { it.artwork }).toSet()
    }
    val downloads = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
    val refreshing = MutableStateFlow<Set<String>>(emptySet())
    private val downloadJobs = ConcurrentHashMap<String, Job>()
    var beforeRemoveSource: (suspend (String) -> Unit)? = null
    var onPreferencesChanged: (() -> Unit)? = null
    // The playback service owns this session state; activity recreation only observes it.
    val sleepTimer = MutableStateFlow(SleepTimerState())
    var changeSleepTimer: ((SleepTimerState) -> Unit)? = null
    private val subscribing = Mutex()
    suspend fun change(block: (Library) -> Library) = withContext(Dispatchers.IO) { mutex.withLock { if (readBlocked) return@withLock; val next = block(mutable.value); persist(next); mutable.value = next } }
    private fun persist(library: Library) {
        val json = JSONObject().put("version", 1).put("preferences", preferencesJson(library.preferences)).put("selected", library.selectedEpisode).put("pendingDeletes", JSONArray(library.pendingDeletes)).put("downloadsExpanded", library.downloadsExpanded)
        json.put("playbackGroups", JSONArray().apply { library.playbackLayout().forEach { put(JSONArray(it)) } })
        json.put("podcasts", JSONArray().apply { library.podcasts.forEach { p -> put(JSONObject().put("id", p.id).put("url", p.url).put("title", p.title).put("description", p.description).put("artwork", p.artwork).put("hidePlayed", p.hidePlayed).put("refreshedAt", p.refreshedAt).put("refreshAttemptedAt", p.refreshAttemptedAt).put("error", p.error).put("overrides", JSONObject().put("speed", p.overrides.speed).put("auto", p.overrides.autoDownload).put("delete", p.overrides.deleteFinished).put("order", p.overrides.order?.name))) } })
        json.put("episodes", JSONArray().apply { library.episodes.forEach { e -> put(JSONObject().put("id", e.id).put("podcast", e.podcastId).put("identity", e.identity).put("title", e.title).put("description", e.description).put("audio", e.audio).put("artwork", e.artwork).put("published", e.published).put("duration", e.duration).put("position", e.position).put("played", e.played).put("file", e.localFile).put("downloadError", e.downloadError).put("episodeNumber", e.episodeNumber).put("seasonNumber", e.seasonNumber)) } })
        val stream = file.startWrite()
        try { stream.write(json.toString().toByteArray()); file.finishWrite(stream) } catch (e: Exception) { file.failWrite(stream); throw e }
    }
    suspend fun retryStorageRead() {
        mutex.withLock { mutable.value = load() }
    }
    private fun preferencesJson(p: Preferences) = JSONObject().put("speed", p.speed).put("auto", p.autoDownload).put("delete", p.deleteFinished).put("order", p.order.name).put("next", p.playNext)
    private fun JSONObject.stringOrNull(key: String) = if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
    private fun load(): Library {
        return runCatching {
            val json = file.openRead().use { JSONObject(it.readBytes().toString(Charsets.UTF_8)) }
            val pref = json.getJSONObject("preferences")
            val preferences = Preferences(pref.optDouble("speed", 1.0).toFloat(), pref.optBoolean("auto"), pref.optBoolean("delete", true), runCatching { EpisodeOrder.valueOf(pref.optString("order")) }.getOrDefault(EpisodeOrder.OLDEST), pref.optBoolean("next", true))
            val podcasts = json.getJSONArray("podcasts").let { array -> (0 until array.length()).map { i -> val p = array.getJSONObject(i); val o = p.optJSONObject("overrides") ?: JSONObject(); Podcast(p.getString("id"), p.getString("url"), p.getString("title"), p.optString("description"), p.stringOrNull("artwork"), Overrides(if (o.isNull("speed")) null else o.getDouble("speed").toFloat(), if (o.isNull("auto")) null else o.getBoolean("auto"), if (o.isNull("delete")) null else o.getBoolean("delete"), o.stringOrNull("order")?.let { EpisodeOrder.valueOf(it) }), p.optBoolean("hidePlayed", true), p.optLong("refreshedAt"), p.stringOrNull("error"), p.optLong("refreshAttemptedAt")) } }
            val episodes = json.getJSONArray("episodes").let { array -> (0 until array.length()).map { i -> val e = array.getJSONObject(i); val saved = e.stringOrNull("file")?.takeIf { File(audioDirectory, it).isFile }; Episode(e.getString("id"), e.getString("podcast"), e.getString("identity"), e.getString("title"), e.optString("description"), e.getString("audio"), e.stringOrNull("artwork"), e.optLong("published"), if (e.isNull("duration")) null else e.getLong("duration"), e.optLong("position"), e.optBoolean("played"), saved, e.stringOrNull("downloadError"), (e.opt("episodeNumber") as? Number)?.toInt(), (e.opt("seasonNumber") as? Number)?.toInt()) } }
            val pending = json.optJSONArray("pendingDeletes")?.let { array -> (0 until array.length()).map { array.getString(it) } } ?: emptyList()
            val groups = json.optJSONArray("playbackGroups")?.let { array -> (0 until array.length()).map { i -> array.getJSONArray(i).let { group -> (0 until group.length()).map { group.getString(it) } } } }.orEmpty()
            Library(preferences, podcasts, episodes, json.stringOrNull("selected"), pending, groups, json.optBoolean("downloadsExpanded", true))
        }.onSuccess {
            readBlocked = false
            recoveryCopy = null
            storageError.value = null
        }.getOrElse { error ->
            if (readBlocked || file.baseFile.exists() || File(file.baseFile.path + ".bak").exists() || error !is java.io.FileNotFoundException) {
                readBlocked = true
                val backup = File(context.filesDir, "library-recovery-${System.currentTimeMillis()}.json")
                if (recoveryCopy == null) recoveryCopy = runCatching { file.baseFile.copyTo(backup) }.getOrNull()
                storageError.value = (if (AppLanguage.swedish) "Det gick inte att läsa det sparade biblioteket. Inga ändringar sparas just nu.${recoveryCopy?.let { " Återställningskopia: ${it.name}." }.orEmpty()} ${error.message.orEmpty().take(100)}" else "Could not read the saved library. Writes are paused.${recoveryCopy?.let { " Recovery copy: ${it.name}." }.orEmpty()} ${error.message.orEmpty().take(100)}")
            }
            Library()
        }
    }
    suspend fun subscribe(raw: String): String = subscribing.withLock {
        val url = FeedNetwork.validatedUrl(raw)
        mutable.value.podcasts.find { it.url == url }?.let { return@withLock it.id }
        val parsed = withContext(Dispatchers.IO) { FeedNetwork.fetch(url) }
        val podcast = Podcast(stableId(url), url, parsed.title)
        change { mergeFeed(it.copy(podcasts = it.podcasts + podcast), podcast, parsed, System.currentTimeMillis()).library }
        podcast.id
    }
    suspend fun refresh(id: String, inBackgroundJob: Boolean = false, staleOnly: Boolean = false) {
        synchronized(refreshing) { if (id in refreshing.value) return; refreshing.value += id }
        try {
            val podcast = mutable.value.podcast(id) ?: return
            if (staleOnly && !podcast.isRefreshDue(System.currentTimeMillis())) return
            change { library -> library.copy(podcasts = library.podcasts.map { p -> if (p.id == id) p.copy(refreshAttemptedAt = System.currentTimeMillis()) else p }) }
            val parsed = withContext(Dispatchers.IO) { FeedNetwork.fetch(podcast.url) }
            var added = emptyList<String>()
            change { library -> val current = library.podcast(id) ?: return@change library; val result = mergeFeed(library, current, parsed, System.currentTimeMillis()); added = result.newEpisodeIds; result.library }
            if (mutable.value.effective(id).autoDownload) added.forEach { e ->
                if (mutable.value.episode(e)?.played == false) {
                    if (inBackgroundJob) {
                        val done = CompletableDeferred<Unit>()
                        download(e) { done.complete(Unit) }
                        try { done.await() } finally { if (!currentCoroutineContext().isActive) cancelDownload(e) }
                    } else requestDownload(e)
                }
            }
        } catch (e: Exception) { if (e is CancellationException) throw e; change { it.copy(podcasts = it.podcasts.map { p -> if (p.id == id) p.copy(error = e.message ?: uiText("Could not refresh this podcast.", "Det gick inte att uppdatera podden.")) else p }) } }
        finally { synchronized(refreshing) { refreshing.value -= id } }
    }
    suspend fun refreshAll(staleOnly: Boolean = false, inBackgroundJob: Boolean = false) = coroutineScope {
        mutable.value.podcasts.map { p -> async { refresh(p.id, inBackgroundJob, staleOnly) } }.awaitAll(); Unit
    }
    suspend fun setOverrides(id: String, changeOverride: (Overrides) -> Overrides) {
        change { it.copy(podcasts = it.podcasts.map { p -> if (p.id == id) p.copy(overrides = changeOverride(p.overrides)) else p }) }; withContext(Dispatchers.Main) { onPreferencesChanged?.invoke() }
    }
    suspend fun setPreferences(update: (Preferences) -> Preferences) { change { it.copy(preferences = update(it.preferences)) }; withContext(Dispatchers.Main) { onPreferencesChanged?.invoke() } }
    suspend fun changeOrder(order: EpisodeOrder, clear: Boolean) { change { it.globalOrder(order, clear) } }
    suspend fun movePlayback(id: String, target: String?, placement: PlaybackPlacement) = change { it.movePlayback(id, target, placement) }
    suspend fun toggleFilter(id: String) = change { it.copy(podcasts = it.podcasts.map { p -> if (p.id == id) p.copy(hidePlayed = !p.hidePlayed) else p }) }
    suspend fun toggleDownloads() = change { it.copy(downloadsExpanded = !it.downloadsExpanded) }
    suspend fun reorder(id: String, target: Int) = change { library -> val list = library.podcasts.toMutableList(); val from = list.indexOfFirst { it.id == id }; if (from >= 0) { val item = list.removeAt(from); list.add(target.coerceIn(0, list.size), item) }; library.copy(podcasts = list) }
    suspend fun select(id: String) = change { it.copy(selectedEpisode = id) }
    suspend fun savePosition(id: String, position: Long, duration: Long?) = change { it.copy(episodes = it.episodes.map { e -> if (e.id == id) e.copy(position = position.coerceAtLeast(0), duration = duration?.takeIf { d -> d > 0 } ?: e.duration) else e }) }
    fun requestDownload(id: String) {
        try { ContextCompat.startForegroundService(context, Intent(context, AudioDownloadService::class.java).putExtra("episode", id)) }
        catch (e: Exception) { scope.launch { downloadError(id, (if (AppLanguage.swedish) "Hämtningen kunde inte starta. Öppna Buds och försök igen. ${e.message.orEmpty().take(80)}" else "Download could not start. Open Podcasts and retry. ${e.message.orEmpty().take(80)}")) } }
    }
    fun download(id: String, finished: () -> Unit) {
        synchronized(downloadJobs) {
            if (downloadJobs.containsKey(id) || mutable.value.episode(id)?.localFile != null) { finished(); return }
            val job = scope.launch(start = CoroutineStart.LAZY) {
                var connection: java.net.HttpURLConnection? = null
                val partial = File(audioDirectory, "$id.part")
                try {
                    val episode = mutable.value.episode(id) ?: return@launch
                    downloadError(id, null)
                    synchronized(downloads) { downloads.value = downloads.value + (id to DownloadProgress()) }
                    connection = FeedNetwork.connection(episode.audio)
                    val source = connection!!
                    require(source.responseCode in 200..299) { (if (AppLanguage.swedish) "Ljudservern svarade med HTTP ${source.responseCode}." else "Audio server returned HTTP ${source.responseCode}.") }
                    val total = source.contentLengthLong
                    val type = source.contentType.orEmpty()
                    require(!type.contains("text/html")) { uiText("The audio URL returned a web page.", "Ljudadressen ledde till en webbsida.") }
                    var count = 0L
                    var lastUpdate = 0L
                    source.inputStream.use { input -> partial.outputStream().use { output -> val buffer = ByteArray(64 * 1024); while (true) { ensureActive(); val n = input.read(buffer); if (n < 0) break; output.write(buffer, 0, n); count += n; if (System.currentTimeMillis() - lastUpdate > 200) { synchronized(downloads) { downloads.value = downloads.value + (id to DownloadProgress(count, total)) }; lastUpdate = System.currentTimeMillis() } } } }
                    require(count > 0 && (total <= 0 || count == total)) { uiText("The audio download was incomplete.", "Hela ljudfilen kunde inte hämtas.") }
                    ensureActive()
                    val destination = File(audioDirectory, "$id.audio")
                    check(partial.renameTo(destination)) { uiText("Could not store downloaded audio.", "Det gick inte att spara ljudfilen.") }
                    change { it.copy(episodes = it.episodes.map { e -> if (e.id == id) e.copy(localFile = destination.name, downloadError = null) else e }) }
                } catch (e: Exception) {
                    if (e !is CancellationException) downloadError(id, e.message ?: uiText("Download failed. Retry.", "Hämtningen misslyckades. Försök igen."))
                } finally {
                    connection?.disconnect(); partial.delete()
                    synchronized(downloads) { downloads.value = downloads.value - id }
                    downloadJobs.remove(id); finished()
                }
            }
            downloadJobs[id] = job; job.start()
        }
    }
    val hasDownloads get() = downloadJobs.isNotEmpty()
    fun cancelDownload(id: String) { downloadJobs[id]?.cancel() }
    private suspend fun downloadError(id: String, error: String?) = change { it.copy(episodes = it.episodes.map { e -> if (e.id == id) e.copy(downloadError = error) else e }) }
    suspend fun deleteDownload(id: String) {
        val episode = mutable.value.episode(id) ?: return
        beforeRemoveSource?.invoke(id)
        episode.localFile?.let { File(audioDirectory, it).delete() }
        change { it.copy(episodes = it.episodes.map { e -> if (e.id == id) e.copy(localFile = null, downloadError = null) else e }) }
    }
    /** Played state only. Unplayed restarts at [position] (0 unless an Undo restores the old place). */
    suspend fun setPlayed(id: String, played: Boolean, position: Long = 0) {
        change { it.copy(episodes = it.episodes.map { e -> if (e.id == id) e.copy(played = played, position = if (!played) position else e.position) else e }, pendingDeletes = if (played) it.pendingDeletes else it.pendingDeletes - id) }
    }
    /** Played now; delete-finished waits for [settlePlayed]. Recorded, so a process death mid-Undo still finishes it. */
    suspend fun markPlayedLater(id: String) {
        change { it.copy(episodes = it.episodes.map { e -> if (e.id == id) e.copy(played = true) else e }, pendingDeletes = it.pendingDeletes - id + id) }
    }
    /** The Undo window closed: either restore the episode, or apply delete-finished. */
    suspend fun settlePlayed(id: String, undo: Boolean, position: Long = 0) {
        // A newer bulk action or listen-again action supersedes an earlier row's Undo.
        if (id !in mutable.value.pendingDeletes) return
        if (undo) setPlayed(id, false, position)
        else { deleteIfFinished(id); change { it.copy(pendingDeletes = it.pendingDeletes - id) } }
    }
    /** Applies delete-finished once an Undo window has passed or playback really ended. */
    suspend fun deleteIfFinished(id: String) {
        val episode = mutable.value.episode(id) ?: return
        if (shouldDeleteFinished(episode, mutable.value.effective(episode.podcastId))) deleteDownload(id)
    }
    suspend fun markPlayed(id: String, played: Boolean) { setPlayed(id, played); deleteIfFinished(id) }
    /** Downloading or playing a played episode means it is wanted again: show it as unplayed, from the start. */
    suspend fun prepareToListen(id: String) { if (mutable.value.episode(id)?.played == true) setPlayed(id, false) }
    suspend fun downloadToListen(id: String) { prepareToListen(id); requestDownload(id) }
    class BulkUndo(val played: Boolean, val before: Map<String, Pair<Boolean, Long>>)
    val bulkUndo = MutableStateFlow<BulkUndo?>(null)
    suspend fun markSelected(ids: Set<String>, played: Boolean, allowCleanup: Boolean = false) {
        val cleanup = mutex.withLock {
            if (readBlocked) return
            val library = mutable.value
            val selected = library.episodes.filter { it.id in ids }
            val deletes = selected.filter { allowCleanup && played && it.localFile != null && library.effective(it.podcastId).deleteFinished }.map { it.id }
            val changed = selected.filter { it.played != played || !played && it.position != 0L }
            val next = library.markSelected(ids, played)
            persist(next)
            mutable.value = next
            bulkUndo.value = if (deletes.isEmpty() && changed.isNotEmpty())
                BulkUndo(played, changed.associate { it.id to (it.played to it.position) }) else null
            deletes
        }
        cleanup.forEach { deleteIfFinished(it) }
    }
    suspend fun restoreBulk(action: BulkUndo) = change { library ->
        if (bulkUndo.value !== action) return@change library
        bulkUndo.value = null
        library.copy(episodes = library.episodes.map { episode ->
            val before = action.before[episode.id]
            if (before == null || episode.played != action.played) episode
            else episode.copy(played = before.first, position = if (!action.played && episode.position == 0L) before.second else episode.position)
        })
    }
    suspend fun deleteSelectedDownloads(ids: Set<String>) {
        ids.forEach { cancelDownload(it) }
        ids.forEach { downloadJobs[it]?.join() }
        ids.forEach { id -> if (mutable.value.episode(id)?.localFile != null) deleteDownload(id) }
    }
    /** One write for the whole podcast, then delete-finished for its downloads. */
    suspend fun markAll(id: String, played: Boolean, allowCleanup: Boolean = false) {
        markSelected(mutable.value.episodes.filter { it.podcastId == id }.map { it.id }.toSet(), played, allowCleanup)
    }
    suspend fun unsubscribe(id: String) {
        val episodes = mutable.value.episodes.filter { it.podcastId == id }
        episodes.forEach { cancelDownload(it.id) }
        episodes.forEach { downloadJobs[it.id]?.join() }
        episodes.forEach { beforeRemoveSource?.invoke(it.id); File(audioDirectory, "${it.id}.audio").delete(); File(audioDirectory, "${it.id}.part").delete() }
        change { library -> library.copy(podcasts = library.podcasts.filter { it.id != id }, episodes = library.episodes.filter { it.podcastId != id }, selectedEpisode = library.selectedEpisode.takeUnless { selected -> episodes.any { it.id == selected } }, playbackGroups = library.playbackLayout().map { it - id }.filter { it.isNotEmpty() }) }
    }
    suspend fun restoreSubscription(podcast: Podcast, episodes: List<Episode>, index: Int) {
        change { if (it.podcast(podcast.id) != null) it else it.copy(podcasts = it.podcasts.toMutableList().apply { add(index.coerceAtMost(size), podcast) }, episodes = it.episodes + episodes.map { e -> e.copy(localFile = null) }) }
    }
    // Finish deletions whose Undo window was cut short by the process ending.
    init { scope.launch { mutable.value.pendingDeletes.forEach { settlePlayed(it, false) } } }
}

