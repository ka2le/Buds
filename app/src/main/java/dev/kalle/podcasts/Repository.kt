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
        repository = PodcastRepository(this)
        getSystemService(JobScheduler::class.java).schedule(JobInfo.Builder(601, ComponentName(this, RefreshJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(6 * 60 * 60 * 1000L).build())
    }
}
val Context.repository: PodcastRepository get() = (applicationContext as PodcastsApplication).repository
data class DownloadProgress(val bytes: Long = 0, val total: Long = -1)

class PodcastRepository(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val file = AtomicFile(File(context.filesDir, "library.json"))
    val audioDirectory = File(context.filesDir, "audio").apply { mkdirs() }
    val storageError = MutableStateFlow<String?>(null)
    private val mutable = MutableStateFlow(load())
    init { audioDirectory.listFiles()?.filter { it.extension == "part" }?.forEach { it.delete() } }
    val library: StateFlow<Library> = mutable
    val downloads = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
    val refreshing = MutableStateFlow<Set<String>>(emptySet())
    private val downloadJobs = ConcurrentHashMap<String, Job>()
    var beforeRemoveSource: (suspend (String) -> Unit)? = null
    var onPreferencesChanged: (() -> Unit)? = null
    private val subscribing = Mutex()
    suspend fun change(block: (Library) -> Library) = withContext(Dispatchers.IO) { mutex.withLock { val next = block(mutable.value); persist(next); mutable.value = next } }
    private fun persist(library: Library) {
        val json = JSONObject().put("version", 1).put("preferences", preferencesJson(library.preferences)).put("selected", library.selectedEpisode)
        json.put("podcasts", JSONArray().apply { library.podcasts.forEach { p -> put(JSONObject().put("id", p.id).put("url", p.url).put("title", p.title).put("description", p.description).put("artwork", p.artwork).put("hidePlayed", p.hidePlayed).put("refreshedAt", p.refreshedAt).put("error", p.error).put("overrides", JSONObject().put("speed", p.overrides.speed).put("auto", p.overrides.autoDownload).put("delete", p.overrides.deleteFinished).put("order", p.overrides.order?.name))) } })
        json.put("episodes", JSONArray().apply { library.episodes.forEach { e -> put(JSONObject().put("id", e.id).put("podcast", e.podcastId).put("identity", e.identity).put("title", e.title).put("description", e.description).put("audio", e.audio).put("artwork", e.artwork).put("published", e.published).put("duration", e.duration).put("position", e.position).put("played", e.played).put("file", e.localFile).put("downloadError", e.downloadError)) } })
        val stream = file.startWrite()
        try { stream.write(json.toString().toByteArray()); file.finishWrite(stream) } catch (e: Exception) { file.failWrite(stream); throw e }
    }
    suspend fun retryStorageRead() {
        storageError.value = null
        mutex.withLock { mutable.value = load() }
    }
    private fun preferencesJson(p: Preferences) = JSONObject().put("speed", p.speed).put("auto", p.autoDownload).put("delete", p.deleteFinished).put("order", p.order.name)
    private fun JSONObject.stringOrNull(key: String) = if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
    private fun load(): Library {
        return runCatching {
            val json = file.openRead().use { JSONObject(it.readBytes().toString(Charsets.UTF_8)) }
            val pref = json.getJSONObject("preferences")
            val preferences = Preferences(pref.optDouble("speed", 1.0).toFloat(), pref.optBoolean("auto"), pref.optBoolean("delete", true), runCatching { EpisodeOrder.valueOf(pref.optString("order")) }.getOrDefault(EpisodeOrder.OLDEST))
            val podcasts = json.getJSONArray("podcasts").let { array -> (0 until array.length()).map { i -> val p = array.getJSONObject(i); val o = p.optJSONObject("overrides") ?: JSONObject(); Podcast(p.getString("id"), p.getString("url"), p.getString("title"), p.optString("description"), p.stringOrNull("artwork"), Overrides(if (o.isNull("speed")) null else o.getDouble("speed").toFloat(), if (o.isNull("auto")) null else o.getBoolean("auto"), if (o.isNull("delete")) null else o.getBoolean("delete"), o.stringOrNull("order")?.let { EpisodeOrder.valueOf(it) }), p.optBoolean("hidePlayed", true), p.optLong("refreshedAt"), p.stringOrNull("error")) } }
            val episodes = json.getJSONArray("episodes").let { array -> (0 until array.length()).map { i -> val e = array.getJSONObject(i); val saved = e.stringOrNull("file")?.takeIf { File(audioDirectory, it).isFile }; Episode(e.getString("id"), e.getString("podcast"), e.getString("identity"), e.getString("title"), e.optString("description"), e.getString("audio"), e.stringOrNull("artwork"), e.optLong("published"), if (e.isNull("duration")) null else e.getLong("duration"), e.optLong("position"), e.optBoolean("played"), saved, e.stringOrNull("downloadError")) } }
            Library(preferences, podcasts, episodes, json.stringOrNull("selected"))
        }.getOrElse { error ->
            if (file.baseFile.exists()) {
                val backup = File(context.filesDir, "library-recovery-${System.currentTimeMillis()}.json")
                runCatching { file.baseFile.copyTo(backup) }
                storageError.value = "Could not read the saved library. Original preserved as ${backup.name}. ${error.message.orEmpty().take(100)}"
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
    suspend fun refresh(id: String, inBackgroundJob: Boolean = false) {
        synchronized(refreshing) { if (id in refreshing.value) return; refreshing.value += id }
        try {
            val podcast = mutable.value.podcast(id) ?: return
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
        } catch (e: Exception) { if (e is CancellationException) throw e; change { it.copy(podcasts = it.podcasts.map { p -> if (p.id == id) p.copy(error = e.message ?: "Could not refresh this podcast.") else p }) } }
        finally { synchronized(refreshing) { refreshing.value -= id } }
    }
    suspend fun refreshAll(staleOnly: Boolean = false, inBackgroundJob: Boolean = false) = coroutineScope {
        mutable.value.podcasts.filter { !staleOnly || System.currentTimeMillis() - it.refreshedAt > 30 * 60 * 1000 }.map { p -> async { refresh(p.id, inBackgroundJob) } }.awaitAll(); Unit
    }
    suspend fun setOverrides(id: String, changeOverride: (Overrides) -> Overrides) {
        change { it.copy(podcasts = it.podcasts.map { p -> if (p.id == id) p.copy(overrides = changeOverride(p.overrides)) else p }) }; withContext(Dispatchers.Main) { onPreferencesChanged?.invoke() }
    }
    suspend fun setPreferences(update: (Preferences) -> Preferences) { change { it.copy(preferences = update(it.preferences)) }; withContext(Dispatchers.Main) { onPreferencesChanged?.invoke() } }
    suspend fun changeOrder(order: EpisodeOrder, clear: Boolean) { change { it.globalOrder(order, clear) } }
    suspend fun toggleFilter(id: String) = change { it.copy(podcasts = it.podcasts.map { p -> if (p.id == id) p.copy(hidePlayed = !p.hidePlayed) else p }) }
    suspend fun reorder(id: String, target: Int) = change { library -> val list = library.podcasts.toMutableList(); val from = list.indexOfFirst { it.id == id }; if (from >= 0) { val item = list.removeAt(from); list.add(target.coerceIn(0, list.size), item) }; library.copy(podcasts = list) }
    suspend fun select(id: String) = change { it.copy(selectedEpisode = id) }
    suspend fun savePosition(id: String, position: Long, duration: Long?) = change { it.copy(episodes = it.episodes.map { e -> if (e.id == id) e.copy(position = position.coerceAtLeast(0), duration = duration?.takeIf { d -> d > 0 } ?: e.duration) else e }) }
    fun requestDownload(id: String) {
        try { ContextCompat.startForegroundService(context, Intent(context, AudioDownloadService::class.java).putExtra("episode", id)) }
        catch (e: Exception) { scope.launch { downloadError(id, "Download could not start. Open Podcasts and retry. ${e.message.orEmpty().take(80)}") } }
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
                    require(source.responseCode in 200..299) { "Audio server returned HTTP ${source.responseCode}." }
                    val total = source.contentLengthLong
                    val type = source.contentType.orEmpty()
                    require(!type.contains("text/html")) { "The audio URL returned a web page." }
                    var count = 0L
                    var lastUpdate = 0L
                    source.inputStream.use { input -> partial.outputStream().use { output -> val buffer = ByteArray(64 * 1024); while (true) { ensureActive(); val n = input.read(buffer); if (n < 0) break; output.write(buffer, 0, n); count += n; if (System.currentTimeMillis() - lastUpdate > 200) { synchronized(downloads) { downloads.value = downloads.value + (id to DownloadProgress(count, total)) }; lastUpdate = System.currentTimeMillis() } } } }
                    require(count > 0 && (total <= 0 || count == total)) { "The audio download was incomplete." }
                    ensureActive()
                    val destination = File(audioDirectory, "$id.audio")
                    check(partial.renameTo(destination)) { "Could not store downloaded audio." }
                    change { it.copy(episodes = it.episodes.map { e -> if (e.id == id) e.copy(localFile = destination.name, downloadError = null) else e }) }
                } catch (e: Exception) {
                    if (e !is CancellationException) downloadError(id, e.message ?: "Download failed. Retry.")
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
    suspend fun markPlayed(id: String, played: Boolean) {
        change { it.copy(episodes = it.episodes.map { e -> if (e.id == id) e.copy(played = played, position = if (!played) 0 else e.position) else e }) }
        val episode = mutable.value.episode(id) ?: return
        if (shouldDeleteFinished(episode, mutable.value.effective(episode.podcastId))) deleteDownload(id)
    }
    suspend fun markAll(id: String, played: Boolean) { mutable.value.episodes.filter { it.podcastId == id }.forEach { markPlayed(it.id, played) } }
    suspend fun unsubscribe(id: String) {
        val episodes = mutable.value.episodes.filter { it.podcastId == id }
        episodes.forEach { cancelDownload(it.id) }
        episodes.forEach { downloadJobs[it.id]?.join() }
        episodes.forEach { beforeRemoveSource?.invoke(it.id); File(audioDirectory, "${it.id}.audio").delete(); File(audioDirectory, "${it.id}.part").delete() }
        change { library -> library.copy(podcasts = library.podcasts.filter { it.id != id }, episodes = library.episodes.filter { it.podcastId != id }, selectedEpisode = library.selectedEpisode.takeUnless { selected -> episodes.any { it.id == selected } }) }
    }
    suspend fun restoreSubscription(podcast: Podcast, episodes: List<Episode>, index: Int) {
        change { if (it.podcast(podcast.id) != null) it else it.copy(podcasts = it.podcasts.toMutableList().apply { add(index.coerceAtMost(size), podcast) }, episodes = it.episodes + episodes.map { e -> e.copy(localFile = null) }) }
    }
}

