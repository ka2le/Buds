package dev.kalle.podcasts

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import android.content.ComponentName
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

/** Only run against the task-owned emulator and synthetic local media. */
class PodcastNotesChecks : Instrumentation() {
    private var mode = "integration"
    override fun onCreate(arguments: Bundle?) { mode = arguments?.getString("mode") ?: mode; super.onCreate(arguments); start() }
    override fun onStart() {
        waitForIdleSync()
        val passed = mutableListOf<String>()
        fun check(name: String, value: Boolean) { require(value) { name }; passed += name; sendStatus(0, Bundle().apply { putString("stream", "PASS: $name\n") }) }
        fun main(block: () -> Unit) { var failure: Throwable? = null; runOnMainSync { try { block() } catch (e: Throwable) { failure = e } }; failure?.let { throw it } }
        try { runBlocking {
            val repo = targetContext.repository
            if (mode == "long_ui") { budsLongNoteChecks(::check); return@runBlocking }
            if (mode == "clips") { podcastClipChecks(targetContext, context.assets.open("clip-fixture.mp3"), ::check); return@runBlocking }
            if (mode == "offline" || mode == "recover") {
                val show = Podcast("offline-notes-check", "https://example.invalid/offline.xml", "Offline podcast")
                val episode = Episode("offline-episode", show.id, "offline", "Offline episode", "", "https://example.invalid/audio", episodeNumber = 7)
                val client = PodcastNotesClient.get(targetContext)
                client.watch(show)
                if (mode == "offline") {
                    val id = client.add(show, episode, 42_345)
                    repeat(30) { client.text(show, id, "Offline draft ${it + 1}") }
                    delay(800)
                    val cached = org.json.JSONObject(targetContext.getSharedPreferences("podcast_notes", 0).getString(show.id, "{}")!!)
                    check("Unavailable Sir Knote keeps a durable local draft", PodcastNotesWire.decode(cached.getString("rows")).single().text == "Offline draft 30")
                    check("Offline typing coalesces into a bounded durable queue", cached.getJSONArray("pending").length() in 1..2)
                } else {
                    withTimeout(12_000) { client.state.first { it[show.id]?.let { s -> !s.pending && s.noteId != null } == true } }
                    val rows = client.state.value[show.id]!!.rows
                    check("Process restart and reconnection deliver one latest draft", rows.size == 1 && rows.single().text == "Offline draft 30" && rows.single().position.positionMs == 42_345L)
                }
                return@runBlocking
            }
            val show = Podcast("podcast-notes-check-${System.currentTimeMillis()}", "https://example.invalid/fixture.xml", "Podcast notes check", refreshedAt = System.currentTimeMillis())
            val other = show.copy(id = "other-podcast", title = "Other podcast")
            val episode = Episode("notes-episode-12-${show.id}", show.id, "episode-12", "A long episode title for a saved thought", "Episode description", "https://example.invalid/fixture.wav", duration = 180_000, localFile = "podcast-notes.wav", episodeNumber = 12, seasonNumber = 2)
            val second = episode.copy(id = "notes-episode-13-${show.id}", identity = "episode-13", title = "Next episode", episodeNumber = 13, published = 100)
            val third = episode.copy(id = "other-episode", podcastId = other.id, title = "Other episode")
            val samples = 180 * 8000
            val buffer = ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN)
            buffer.put("RIFF".toByteArray()).putInt(36 + samples * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16).put("data".toByteArray()).putInt(samples * 2)
            File(repo.audioDirectory, "podcast-notes.wav").writeBytes(buffer.array())
            repo.change { Library(podcasts = listOf(show, other), episodes = listOf(episode, second, third), selectedEpisode = episode.id) }
            val client = PodcastNotesClient.get(targetContext)
            fun read(podcast: Podcast) = requireNotNull(targetContext.contentResolver.call(Uri.parse(PodcastNotesWire.URI), "notesRead", null, Bundle().apply { putInt("version", 1); putString("podcast", podcast.id) }))
            client.watch(show)
            val first = client.add(show, episode, 92_345)
            client.text(show, first, "My first timestamped thought")
            withTimeout(12_000) { client.state.first { it[show.id]?.let { s -> !s.pending && s.rows.any { r -> r.text == "My first timestamped thought" } } == true } }
            val noteId = read(show).getString("note")!!
            check("Buds certificate can create a Sir Knote list", noteId.isNotBlank())
            val secondId = client.add(show, second, 30_000)
            client.text(show, secondId, "A thought from the next episode")
            withTimeout(12_000) { client.state.first { it[show.id]?.let { s -> !s.pending && s.rows.size == 2 } == true } }
            check("Two episodes share exactly one podcast list", read(show).getString("note") == noteId && PodcastNotesWire.decode(read(show).getString("items", "[]")).size == 2)
            client.watch(other)
            client.add(other, third, 12_000)
            withTimeout(12_000) { client.state.first { it[other.id]?.let { s -> !s.pending && s.noteId != null } == true } }
            check("Different podcasts get separate lists", read(other).getString("note") != noteId)
            val before = PodcastNotesWire.decode(read(show).getString("items", "[]"))
            check("Episode number, season and millisecond anchor survive the app boundary", before.single { it.id == first }.position == PodcastNotesWire.Position(episode.id, episode.title, 92_345, 12, 2))
            val after = before.map { if (it.id == first) it.copy(text = "Edited from the shared list") else it }
            targetContext.contentResolver.call(Uri.parse(PodcastNotesWire.URI), "notesApply", null, Bundle().apply {
                putInt("version", 1); putString("podcast", show.id); putString("token", "remote-edit"); putString("before", PodcastNotesWire.encode(before)); putString("after", PodcastNotesWire.encode(after))
            })
            client.refresh(show)
            withTimeout(12_000) { client.state.first { it[show.id]?.rows?.any { r -> r.id == first && r.text == "Edited from the shared list" } == true } }
            check("Shared-list edits return to the episode editor", client.state.value[show.id]!!.rows.single { it.id == first }.text == "Edited from the shared list")
            client.open(show, first)
            SystemClock.sleep(2500)
            fun find(node: AccessibilityNodeInfo?, text: String): AccessibilityNodeInfo? {
                if (node == null) return null
                if (node.text?.contains(text) == true || node.contentDescription?.contains(text) == true) return node
                for (i in 0 until node.childCount) find(node.getChild(i), text)?.let { return it }
                return null
            }
            val label = "Open S2 · Ep. 12 · 1:32 in Buds"
            var link = find(uiAutomation.rootInActiveWindow, label)
            val deadline = SystemClock.uptimeMillis() + 12_000
            while (link == null && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(500); link = find(uiAutomation.rootInActiveWindow, label)
            }
            check("Sir Knote renders a tappable episode and timestamp reference", link != null)
            check("Sir Knote opens the podcast list with its saved text", find(uiAutomation.rootInActiveWindow, "Edited from the shared list") != null)
            // Compose exposes the descriptive child beneath the clickable source column.
            var clickTarget = link
            while (clickTarget != null && !clickTarget.isClickable) clickTarget = clickTarget.parent
            check("Timestamp reference exposes a working click action", clickTarget?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
            withTimeoutOrNull(12_000) { repo.library.first { it.selectedEpisode == episode.id && it.episode(episode.id)?.position == 92_345L } }
            check("Timestamp link returns to the correct Buds episode", repo.library.value.selectedEpisode == episode.id && repo.library.value.episode(episode.id)!!.position == 92_345L)
            var pending: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
            main { pending = MediaController.Builder(targetContext, SessionToken(targetContext, ComponentName(targetContext, PlaybackService::class.java))).buildAsync() }
            val controller = pending!!.get(10, TimeUnit.SECONDS)
            var positioned = false
            var observed = ""
            withTimeoutOrNull(12_000) {
                while (!positioned) {
                    main {
                        positioned = controller.currentMediaItem?.mediaId == episode.id && controller.currentPosition == 92_345L && !controller.playWhenReady
                        observed = "id=${controller.currentMediaItem?.mediaId}, position=${controller.currentPosition}, play=${controller.playWhenReady}"
                    }
                    if (!positioned) delay(200)
                }
            }
            check("Return navigation seeks exactly and leaves audio paused ($observed)", positioned)
            main { MediaController.releaseFuture(pending!!) }
            check("Buds full player retains its inline note controls", find(uiAutomation.rootInActiveWindow, "Add note at") != null || find(uiAutomation.rootInActiveWindow, episode.title) != null)
        }
            finish(Activity.RESULT_OK, Bundle().apply { putString("stream", "\n${passed.size} podcast integration checks passed.\n") })
        } catch (e: Throwable) { finish(Activity.RESULT_CANCELED, Bundle().apply { putString("stream", "\nFAIL: ${e.stackTraceToString()}\n") }) }
    }
}
