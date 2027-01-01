package dev.kalle.podcasts

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.io.File

internal data class CommentDeleteHistory(val canUndo: Boolean = false, val canRedo: Boolean = false)

internal data class PodcastNotesState(val rows: List<PodcastNotesWire.Entry> = emptyList(), val noteId: String? = null,
    val pending: Boolean = false, val error: String? = null, val clips: Map<String, String> = emptyMap(),
    val windows: Map<String, ClipWindow> = emptyMap(), val editing: Set<String> = emptySet(), val title: String? = null, val deletionHistory: Map<String, CommentDeleteHistory> = emptyMap(),
    val missingCompanion: Boolean = false) {
    val connectionMessage get() = if (missingCompanion) uiText("Sir Knote isn’t installed.", "Sir Knote är inte installerad.")
        else uiText("Couldn’t sync with Sir Knote.", "Det gick inte att synka med Sir Knote.")
}

internal fun clipStatus(stage: String, pendingNotes: Boolean, failure: String? = null): String = when (stage) {
    "done", "removed", "editing", "none" -> ""
    "error" -> failure ?: uiText("Audio clip: unavailable", "Ljudklipp: inte tillgängligt")
    "exporting" -> uiText("Creating audio clip…", "Skapar ljudklipp…")
    "uploading" -> uiText("Sending audio clip…", "Skickar ljudklipp…")
    else -> if (pendingNotes) uiText("Waiting for Sir Knote", "Väntar på Sir Knote")
        else uiText("Audio clip queued", "Ljudklipp i kö")
}

/** Durable local operations, applied once by Sir Knote. Only rows cross the app boundary. */
internal class PodcastNotesClient private constructor(private val context: Context) {
    private val preferences = context.getSharedPreferences("podcast_notes", Context.MODE_PRIVATE)
    private val gate = Any()
    private val syncGate = Mutex()
    private val clipGate = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutable = MutableStateFlow<Map<String, PodcastNotesState>>(emptyMap())
    val state = mutable.asStateFlow()
    private val watched = mutableMapOf<String, Podcast>()
    private fun saved(id: String) = JSONObject(preferences.getString(id, "{}")!!)
    private fun pending(j: JSONObject) = j.optJSONArray("pending") ?: JSONArray()
    private fun publish(id: String, j: JSONObject, error: String? = mutable.value[id]?.error,
                        missingCompanion: Boolean = mutable.value[id]?.missingCompanion == true) {
        val jobs = clips(j).associateBy { it.getString("id") }
        val pendingNotes = pending(j).length() > 0
        val rows = PodcastNotesWire.decode(j.optString("rows", "[]")).map { row ->
            jobs[row.id]?.takeIf { it.has("start") }?.let { row.copy(text = clipNoteBody(row.text, window(it))) } ?: row
        }
        mutable.value = mutable.value + (id to PodcastNotesState(rows,
            j.opt("note") as? String, pendingNotes, error,
            jobs.mapValues { (_, job) -> clipStatus(job.optString("stage"), pendingNotes, job.opt("error") as? String) },
            jobs.filterValues { it.has("start") }.mapValues { window(it.value) },
            jobs.filterValues { it.optString("stage") == "editing" }.keys, j.opt("noteTitle") as? String, historyState(j), missingCompanion))
    }
    private fun persist(id: String, j: JSONObject, synced: Boolean = false) {
        // Validate before committing: an oversized draft must not make the saved cache unreadable.
        PodcastNotesWire.decode(j.optString("rows", "[]"))
        check(preferences.edit().putString(id, j.toString()).commit()) { uiText("Could not save this podcast note on the phone", "Det gick inte att spara poddanteckningen på telefonen") }
        if (synced) publish(id, j, null, false) else publish(id, j)
    }
    init {
        // The observer is only a wake-up; reads and merges remain serialized off the UI thread.
        runCatching { context.contentResolver.registerContentObserver(Uri.parse(PodcastNotesWire.URI), true,
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { synchronized(gate) { watched.values.toList() }.forEach(::refresh) }
            }) }
    }
    fun watch(podcast: Podcast) {
        synchronized(gate) {
            val saved = saved(podcast.id)
            clips(saved).forEach { job ->
                val stage = job.optString("stage")
                if (stage == "error" || podcast.id !in watched && stage in setOf("exporting", "uploading")) job.put("stage", "queued")
            }
            saved.put("title", podcast.title)
            persist(podcast.id, saved)
            watched[podcast.id] = podcast
        }
        refresh(podcast)
    }
    fun refresh(podcast: Podcast) { scope.launch { sync(podcast); sendClips(podcast) } }
    private fun sharedRows(j: JSONObject, rows: List<PodcastNotesWire.Entry>): List<PodcastNotesWire.Entry> {
        val drafts = clips(j).filter { it.optBoolean("draft") }.map { it.getString("id") }.toSet()
        return rows.filterNot { it.id in drafts }
    }
    private fun mutate(podcast: Podcast, clip: JSONObject? = null, preserveRedo: Boolean = false, update: (JSONObject) -> Unit = {}, change: (List<PodcastNotesWire.Entry>) -> List<PodcastNotesWire.Entry>) {
        var needsSync = false
        synchronized(gate) {
            val j = saved(podcast.id)
            val before = PodcastNotesWire.decode(j.optString("rows", "[]"))
            val beforeShared = sharedRows(j, before)
            val after = change(before)
            if (!preserveRedo && before != after) {
                val changed = before.filter { old -> after.find { it.id == old.id } != old } + after.filter { next -> before.find { it.id == next.id } != next }
                changed.map { it.position.episodeId }.distinct().forEach { episode -> history(j, episode).put("redo", JSONArray()) }
            }
            update(j)
            if (clip != null) j.put("clips", (j.optJSONArray("clips") ?: JSONArray()).put(clip))
            val afterShared = sharedRows(j, after)
            val queue = pending(j)
            if (beforeShared != afterShared) {
                // A sent token retains its payload; only unsent operations can coalesce.
                val last = queue.optJSONObject(queue.length() - 1)
                if (last != null && !last.optBoolean("sent")) last.put("after", PodcastNotesWire.encode(afterShared))
                else queue.put(JSONObject().put("token", UUID.randomUUID().toString())
                    .put("before", PodcastNotesWire.encode(beforeShared)).put("after", PodcastNotesWire.encode(afterShared)))
            }
            j.put("title", podcast.title).put("rows", PodcastNotesWire.encode(after)).put("pending", queue)
            persist(podcast.id, j)
            needsSync = queue.length() > 0
        }
        if (needsSync) refresh(podcast)
    }
    fun add(podcast: Podcast, episode: Episode, position: Long, editing: Boolean = false, duration: Long? = episode.duration): String {
        val id = UUID.randomUUID().toString()
        val clip = JSONObject().put("id", id).put("episode", episode.id).put("title", episode.title)
            .put("audio", episode.audio).put("local", episode.localFile ?: JSONObject.NULL)
            .put("position", position.coerceAtLeast(0)).put("duration", duration ?: JSONObject.NULL).put("stage", "queued")
        val window = podcastClipWindow(position, duration)
        if (editing) clip.put("start", window.startMs).put("end", window.endMs).put("stage", "editing").put("draft", true)
        mutate(podcast, clip) { it + PodcastNotesWire.Entry(id, if (editing) clipNoteText("", window) else "", PodcastNotesWire.Position(episode.id, episode.title,
            position.coerceAtLeast(0), episode.episodeNumber, episode.seasonNumber, episode.published)) }
        return id
    }
    fun text(podcast: Podcast, id: String, text: String) = synchronized(gate) {
        val job = clips(saved(podcast.id)).find { it.getString("id") == id }
        val value = if (job?.has("start") == true) clipNoteText(text, window(job)) else text
        mutate(podcast) { rows -> rows.map { if (it.id == id) it.copy(text = value) else it } }
    }
    private fun window(job: JSONObject) = if (job.has("start")) ClipWindow(job.getLong("start"), job.getLong("end"))
        else podcastClipWindow(job.getLong("position"), (job.opt("duration") as? Number)?.toLong())

    /** A completed attachment is immutable in v1. Replace that occurrence atomically on range edits. */
    fun range(podcast: Podcast, id: String, selected: ClipWindow): String = synchronized(gate) {
        val job = clips(saved(podcast.id)).find { it.getString("id") == id } ?: error(uiText("This note has no audio source", "Anteckningen saknar ljudkälla"))
        require(selected.startMs >= 0 && selected.endMs >= selected.startMs) { uiText("Choose an end time at or after the start", "Välj en sluttid som är samma som eller senare än starttiden") }
        val previous = window(job)
        if (previous == selected) return@synchronized id
        val anchor = if (selected.hasAudio) job.getLong("position") else selected.startMs
        // v1 source positions are immutable. A collapsed cutout links to its meeting point.
        val nextId = if (job.optBoolean("draft") || job.optString("stage") == "editing" && anchor == job.getLong("position")) id else UUID.randomUUID().toString()
        val next = JSONObject(job.toString()).put("id", nextId).put("start", selected.startMs).put("end", selected.endMs).put("position", anchor).put("stage", "editing")
        mutate(podcast, clip = if (nextId != id) next else null, update = { j ->
            history(j, PodcastNotesWire.decode(j.optString("rows", "[]")).first { it.id == id }.position.episodeId).put("redo", JSONArray())
            if (nextId == id) clips(j).find { it.getString("id") == id }?.apply {
                put("start", selected.startMs); put("end", selected.endMs); put("position", anchor); put("stage", "editing")
            }
        }) { rows -> rows.map { row -> if (row.id != id) row else row.copy(id = nextId,
            text = clipNoteText(if (job.has("start")) clipNoteBody(row.text, previous) else row.text, selected),
            position = row.position.copy(positionMs = anchor)) } }
        nextId
    }
    /** Accept the actual comment; an empty editor never creates a shared occurrence. */
    fun finish(podcast: Podcast, id: String) = synchronized(gate) {
        val j = saved(podcast.id)
        val row = PodcastNotesWire.decode(j.optString("rows", "[]")).find { it.id == id } ?: return@synchronized
        val job = clips(j).find { it.getString("id") == id }
        val body = if (job?.has("start") == true) clipNoteBody(row.text, window(job)) else row.text
        if (body.isBlank()) { remove(podcast, id); return@synchronized }
        mutate(podcast, update = { latest ->
            clips(latest).find { it.getString("id") == id }?.apply {
                put("draft", false)
                if (optString("stage") == "editing") put("stage", if (window(this).hasAudio) "queued" else "none")
            }
        }) { it }
        refresh(podcast)
    }
    fun remove(podcast: Podcast, id: String) = mutate(podcast) { rows -> rows.filterNot { it.id == id } }
    fun restore(podcast: Podcast, row: PodcastNotesWire.Entry) {
        synchronized(gate) {
            val job = clips(saved(podcast.id)).find { it.getString("id") == row.id }
            val restored = if (job?.has("start") == true) row.copy(text = clipNoteText(row.text, window(job))) else row
            mutate(podcast) { rows -> if (rows.any { it.id == row.id }) rows else rows + restored }
            if (job?.optString("stage") != "editing") stage(podcast, row.id, if (job != null && !window(job).hasAudio) "none" else "queued")
        }
        refresh(podcast)
    }

    private fun history(j: JSONObject, episode: String): JSONObject {
        val all = j.optJSONObject("deletionHistory") ?: JSONObject().also { j.put("deletionHistory", it) }
        return all.optJSONObject(episode) ?: JSONObject().also { all.put(episode, it) }
    }
    private fun steps(history: JSONObject, key: String) = history.optJSONArray(key)?.let { array ->
        List(array.length()) { array.getJSONObject(it) }
    }.orEmpty()
    private fun historyRow(step: JSONObject) = PodcastNotesWire.decode(step.getString("row")).single()
    private fun snapshot(j: JSONObject, row: PodcastNotesWire.Entry) = JSONObject().put("row", PodcastNotesWire.encode(listOf(row)))
        .put("clip", clips(j).find { it.getString("id") == row.id }?.let { JSONObject(it.toString()) } ?: JSONObject.NULL)
    private fun historyState(j: JSONObject): Map<String, CommentDeleteHistory> {
        val all = j.optJSONObject("deletionHistory") ?: return emptyMap()
        val rows = PodcastNotesWire.decode(j.optString("rows", "[]"))
        return all.keys().asSequence().associateWith { episode ->
            val h = all.getJSONObject(episode)
            val redo = steps(h, "redo").lastOrNull()?.let { historyRow(it) }
            CommentDeleteHistory(steps(h, "undo").isNotEmpty(), redo != null && rows.find { it.id == redo.id } == redo)
        }
    }
    /** Persistent, per-episode deletion history: restore occurrences, never the entire podcast list. */
    fun deleteComment(podcast: Podcast, id: String) = synchronized(gate) {
        val j = saved(podcast.id)
        val row = PodcastNotesWire.decode(j.optString("rows", "[]")).find { it.id == id } ?: return@synchronized
        val deleted = snapshot(j, row)
        mutate(podcast, update = { latest ->
            val h = history(latest, row.position.episodeId)
            h.put("undo", JSONArray((steps(h, "undo") + deleted).takeLast(30))).put("redo", JSONArray())
        }) { rows -> rows.filterNot { it.id == id } }
    }
    fun undoDelete(podcast: Podcast, episode: String): String? = synchronized(gate) {
        val j = saved(podcast.id)
        val h = history(j, episode)
        val step = steps(h, "undo").lastOrNull() ?: return@synchronized null
        val row = historyRow(step)
        val current = PodcastNotesWire.decode(j.optString("rows", "[]")).find { it.id == row.id }
        val redo = step.takeIf { current == null || current == row }
        mutate(podcast, preserveRedo = true, update = { latest ->
            val next = history(latest, episode)
            next.put("undo", JSONArray(steps(next, "undo").dropLast(1)))
                .put("redo", if (redo == null) JSONArray() else JSONArray((steps(next, "redo") + redo).takeLast(30)))
            if (clips(latest).none { it.getString("id") == row.id }) step.optJSONObject("clip")?.let {
                latest.put("clips", (latest.optJSONArray("clips") ?: JSONArray()).put(JSONObject(it.toString())))
            }
            clips(latest).find { it.getString("id") == row.id }?.let { job ->
                if (job.optString("stage") in setOf("exporting", "uploading", "error")) job.put("stage", "queued")
            }
        }) { rows -> if (current != null) rows else (rows + row).sortedWith(PodcastNotesWire.order) }
        refresh(podcast)
        row.id
    }
    fun redoDelete(podcast: Podcast, episode: String): String? = synchronized(gate) {
        val j = saved(podcast.id)
        val h = history(j, episode)
        val step = steps(h, "redo").lastOrNull() ?: return@synchronized null
        val expected = historyRow(step)
        val row = PodcastNotesWire.decode(j.optString("rows", "[]")).find { it.id == expected.id }
        // A later local/remote edit branches history instead of deleting newer work.
        if (row == null || row != expected) { h.put("redo", JSONArray()); persist(podcast.id, j); return@synchronized null }
        val deleted = snapshot(j, row)
        mutate(podcast, preserveRedo = true, update = { latest ->
            val next = history(latest, episode)
            next.put("redo", JSONArray(steps(next, "redo").dropLast(1)))
                .put("undo", JSONArray((steps(next, "undo") + deleted).takeLast(30)))
        }) { rows -> rows.filterNot { it.id == row.id } }
        row.id
    }

    private fun call(podcast: Podcast, method: String, operation: JSONObject? = null): Bundle {
        val extras = Bundle().apply {
            putInt("version", 1); putString("podcast", podcast.id); putString("title", podcast.title)
            operation?.let { putString("token", it.getString("token")); putString("before", it.getString("before")); putString("after", it.getString("after")) }
        }
        return requireNotNull(context.contentResolver.call(Uri.parse(PodcastNotesWire.URI), method, null, extras)) { uiText("Install the updated Sir Knote to connect podcast notes", "Installera den senaste versionen av Sir Knote för att ansluta poddanteckningar") }
            .also { require(it.getInt("version") == 1) { uiText("Update Sir Knote to connect podcast notes", "Uppdatera Sir Knote för att ansluta poddanteckningar") } }
    }
    private suspend fun sync(podcast: Podcast) = withContext(Dispatchers.IO) { syncGate.withLock {
        try {
            while (true) {
                val operation = synchronized(gate) {
                    val saved = saved(podcast.id)
                    pending(saved).optJSONObject(0)?.also { it.put("sent", true); persist(podcast.id, saved) }
                }
                val response = call(podcast, if (operation == null) "notesRead" else "notesApply", operation)
                synchronized(gate) {
                    val latest = saved(podcast.id)
                    val queue = pending(latest)
                    val remaining = JSONArray()
                    for (i in 0 until queue.length()) {
                        val op = queue.getJSONObject(i)
                        if (op.getString("token") != operation?.getString("token")) remaining.put(op)
                    }
                    var rows = PodcastNotesWire.decode(response.getString("items", "[]"))
                    for (i in 0 until remaining.length()) remaining.getJSONObject(i).let {
                        rows = PodcastNotesWire.merge(rows, PodcastNotesWire.decode(it.getString("before")), PodcastNotesWire.decode(it.getString("after")))
                    }
                    // A provider read/ack must never replace an unaccepted local editor.
                    val draftIds = clips(latest).filter { it.optBoolean("draft") }.map { it.getString("id") }.toSet()
                    val drafts = PodcastNotesWire.decode(latest.optString("rows", "[]")).filter { it.id in draftIds }
                    rows = rows.filterNot { it.id in draftIds } + drafts
                    latest.put("rows", PodcastNotesWire.encode(rows)).put("pending", remaining)
                    latest.put("note", response.getString("note") ?: JSONObject.NULL)
                    response.getString("title")?.let { latest.put("noteTitle", it) }
                    persist(podcast.id, latest, synced = true)
                }
                if (operation == null || synchronized(gate) { pending(saved(podcast.id)).length() == 0 }) break
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            val missing = try {
                context.packageManager.getApplicationInfo("dev.kalle.aichat", 0)
                false
            } catch (_: android.content.pm.PackageManager.NameNotFoundException) { true }
            synchronized(gate) { publish(podcast.id, saved(podcast.id), e.localizedMessage ?: e.javaClass.simpleName, missing) }
        }
    }
    }
    private fun clips(j: JSONObject): List<JSONObject> = j.optJSONArray("clips")?.let { array ->
        List(array.length()) { array.getJSONObject(it) }
    }.orEmpty()
    private fun stage(podcast: Podcast, id: String, stage: String, error: String? = null) = synchronized(gate) {
        val latest = saved(podcast.id)
        clips(latest).find { it.getString("id") == id }?.apply { put("stage", stage); put("error", error ?: JSONObject.NULL) }
        persist(podcast.id, latest)
    }
    fun retryClip(podcast: Podcast, id: String) {
        val job = synchronized(gate) { clips(saved(podcast.id)).find { it.getString("id") == id } }
        stage(podcast, id, if (job != null && !window(job).hasAudio) "none" else "queued")
        refresh(podcast)
    }
    fun resumeClips() {
        preferences.all.keys.forEach { id ->
            val saved = synchronized(gate) { saved(id) }
            if (clips(saved).any { it.optString("stage") !in setOf("done", "editing", "removed", "none") }) {
                watch(Podcast(id, "", saved.optString("title", uiText("Podcast", "Podd"))))
            }
        }
    }
    private fun clipCall(podcast: Podcast, id: String, method: String, filename: String? = null) =
        requireNotNull(context.contentResolver.call(Uri.parse(PodcastNotesWire.URI), method, null, Bundle().apply {
            putInt("version", 1); putString("podcast", podcast.id); putString("comment", id)
            if (filename != null) putString("filename", filename)
        })) { uiText("Install the updated Sir Knote to receive audio clips", "Installera den senaste versionen av Sir Knote för att ta emot ljudklipp") }
    private suspend fun sendClips(podcast: Podcast) {
        if (!clipGate.tryLock()) return
        try {
            // Notes can continue syncing while the codec works. A clip never owns the notes mutex.
            val shows = (listOf(podcast) + synchronized(gate) { watched.values.toList() }).distinctBy { it.id }
            for (show in shows) {
                val snapshot = synchronized(gate) { saved(show.id) }
                if (pending(snapshot).length() != 0) continue
                val ids = PodcastNotesWire.decode(snapshot.optString("rows", "[]")).map { it.id }.toSet()
                for (job in clips(snapshot)) {
                    val id = job.getString("id")
                    if (id !in ids || job.optString("stage") in setOf("done", "error", "editing", "removed", "none")) continue
                    if (!window(job).hasAudio) { stage(show, id, "none"); continue }
                    val directory = File(context.filesDir, "podcast-note-clips").apply { mkdirs() }
                    val output = File(directory, stableId(show.id + ":" + id) + ".m4a")
                    try {
                        currentCoroutineContext().ensureActive()
                        val status = clipCall(show, id, "notesClipStatus")
                        if (status.getBoolean("done") || !status.getBoolean("exists")) {
                            stage(show, id, "done"); output.delete(); continue
                        }
                        if (!output.isFile) {
                            stage(show, id, "exporting")
                            val local = (job.opt("local") as? String)?.let { File(context.repository.audioDirectory, it) }?.takeIf { it.isFile }
                            val source = local?.absolutePath ?: job.getString("audio")
                            val window = window(job)
                            val temporary = File(directory, output.name + ".part")
                            val owner = currentCoroutineContext()
                            PodcastClipExport.export(source, temporary, window) { !owner.isActive }
                            check(temporary.renameTo(output)) { uiText("Could not save the audio clip", "Det gick inte att spara ljudklippet") }
                        }
                        stage(show, id, "uploading")
                        val uri = Uri.parse("content://dev.kalle.aichat.podcasts").buildUpon().appendPath("clips").appendPath(show.id).appendPath(id).build()
                        requireNotNull(context.contentResolver.openOutputStream(uri, "w")) { uiText("Sir Knote could not receive the clip", "Sir Knote kunde inte ta emot klippet") }.use { target ->
                            output.inputStream().use { it.copyTo(target) }
                        }
                        val at = window(job).noteRange().replace(':', '-')
                        clipCall(show, id, "notesClipCommit", job.getString("title").take(100) + " - " + at + ".m4a")
                        stage(show, id, "done"); output.delete()
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { stage(show, id, "error", (if (AppLanguage.swedish) "Ljudklipp: ${e.localizedMessage ?: "inte tillgängligt"}" else "Audio clip: ${e.localizedMessage ?: "unavailable"}")) }
                }
            }
        } finally { clipGate.unlock() }
    }
    suspend fun open(podcast: Podcast, comment: String? = null) {
        sync(podcast)
        check(synchronized(gate) { pending(saved(podcast.id)).length() == 0 }) { uiText("Notes are saved on this phone. Retry the Sir Knote connection first.", "Anteckningarna är sparade på telefonen. Försök först ansluta till Sir Knote igen.") }
        val response = withContext(Dispatchers.IO) { call(podcast, "notesEnsure") }
        withContext(Dispatchers.Main) {
            context.startActivity(Intent().setClassName("dev.kalle.aichat", "dev.kalle.aichat.MainActivity")
                .setAction(PodcastNotesWire.OPEN_NOTE).putExtra("podcast_note", response.getString("note"))
                .putExtra("podcast_comment", comment).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }
    companion object {
        @Volatile private var instance: PodcastNotesClient? = null
        fun get(context: Context): PodcastNotesClient = instance ?: synchronized(this) {
            instance ?: PodcastNotesClient(context.applicationContext).also { instance = it }
        }
    }
}
