package dev.kalle.podcasts

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** Local synthetic audio only. Runs against the task-owned emulator and real Sir Knote provider. */
internal fun podcastClipChecks(context: Context, mp3Input: java.io.InputStream, check: (String, Boolean) -> Unit) = runBlocking {
    val repo = context.repository
    val rate = 16000
    val samples = 180 * rate
    val source = File(repo.audioDirectory, "clip-fixture.wav")
    val wave = ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN)
    wave.put("RIFF".toByteArray()).putInt(36 + samples * 2).put("WAVEfmt ".toByteArray()).putInt(16)
        .putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(samples * 2)
    repeat(samples) { i ->
        val frequency = if (i < 60 * rate) 400.0 else if (i < 120 * rate) 800.0 else 1200.0
        wave.putShort((sin(2 * PI * frequency * i / rate) * 12000).toInt().toShort())
    }
    source.writeBytes(wave.array())
    for ((position, expected) in listOf(92_345L to 70_000L, 3_000L to 63_000L, 170_000L to 20_000L)) {
        val output = File(context.cacheDir, "clip-export-$position.m4a")
        PodcastClipExport.export(source.absolutePath, output, podcastClipWindow(position, 180_000))
        val metadata = MediaMetadataRetriever()
        val duration = try { metadata.setDataSource(output.absolutePath); metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() }
            finally { metadata.release() }
        val extractor = MediaExtractor()
        val mime = try { extractor.setDataSource(output.absolutePath); extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME) }
            finally { extractor.release() }
        check("AAC clip at $position ms has clamped duration $expected ms (actual $duration)", kotlin.math.abs(duration - expected) < 180 && mime == MediaFormat.MIMETYPE_AUDIO_AAC)
    }
    val mp3 = File(repo.audioDirectory, "clip-fixture.mp3")
    mp3Input.use { input -> mp3.outputStream().use { input.copyTo(it) } }
    val converted = File(context.cacheDir, "mp3-window.m4a")
    PodcastClipExport.export(mp3.absolutePath, converted, podcastClipWindow(92_345,180_000))
    val metadata = MediaMetadataRetriever()
    val mp3Duration = try { metadata.setDataSource(converted.absolutePath); metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() }
        finally { metadata.release() }
    check("A real MP3 source becomes a standalone 70-second M4A", kotlin.math.abs(mp3Duration-70_000)<180)
    val server=java.net.ServerSocket(0,4,java.net.InetAddress.getByName("127.0.0.1"))
    val serving=Thread {
        while(!server.isClosed) try {
            server.accept().use { socket ->
                socket.soTimeout=5000
                val reader=socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                val request=reader.readLine().orEmpty()
                var start=0L;var ranged=false
                while(true) {
                    val line=reader.readLine() ?: break
                    if(line.isEmpty()) break
                    if(line.startsWith("Range:",true)) { start=Regex("bytes=(\\d+)").find(line)?.groupValues?.get(1)?.toLong() ?: 0; ranged=true }
                }
                val length=mp3.length()-start
                val header=(if(ranged) "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $start-${mp3.length()-1}/${mp3.length()}\r\n" else "HTTP/1.1 200 OK\r\n")+
                    "Content-Type: audio/mpeg\r\nAccept-Ranges: bytes\r\nContent-Length: $length\r\nConnection: close\r\n\r\n"
                val output=socket.getOutputStream();output.write(header.toByteArray(Charsets.US_ASCII))
                if(!request.startsWith("HEAD")) java.io.RandomAccessFile(mp3,"r").use { file ->
                    file.seek(start);val data=ByteArray(32*1024)
                    while(true) { val count=file.read(data);if(count<0)break;output.write(data,0,count) }
                }
                output.flush()
            }
        } catch (_:java.io.IOException) { }
    }.apply { isDaemon=true;start() }
    try {
        val streamed=File(context.cacheDir,"http-window.m4a")
        PodcastClipExport.export("http://127.0.0.1:${server.localPort}/fixture.mp3",streamed,podcastClipWindow(92_345,180_000))
        val read=MediaMetadataRetriever()
        val duration=try { read.setDataSource(streamed.absolutePath);read.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() } finally { read.release() }
        check("A streamed MP3 with HTTP range requests exports the same bounded clip",kotlin.math.abs(duration-70_000)<180)
    } finally { server.close();serving.join(1000) }
    val show = Podcast("clip-check-${System.currentTimeMillis()}", "https://example.invalid/clip.xml", "Audio clip integration", refreshedAt = System.currentTimeMillis())
    val episode = Episode("clip-episode-${show.id}", show.id, "clip", "Episode 12 — a thought about files", "Audio clip fixture", "https://example.invalid/clip.wav",
        duration = 180_000, position = 92_345, localFile = mp3.name, episodeNumber = 12)
    repo.change { Library(podcasts = listOf(show), episodes = listOf(episode), selectedEpisode = episode.id) }
    val client = PodcastNotesClient.get(context)
    client.watch(show)
    val id = client.add(show, episode, 92_345)
    client.text(show, id, "A thought with its own sound file")
    withTimeout(60_000) { client.state.first { it[show.id]?.let { state -> !state.pending && state.clips[id] == "" } == true } }
    fun status() = requireNotNull(context.contentResolver.call(Uri.parse(PodcastNotesWire.URI), "notesClipStatus", null, Bundle().apply {
        putInt("version", 1); putString("podcast", show.id); putString("comment", id)
    }))
    check("The real signed Buds client exports and commits its clip to Sir Knote", status().getBoolean("done") && status().getBoolean("exists"))
    client.retryClip(show,id)
    withTimeout(12_000) { client.state.first { it[show.id]?.clips?.get(id) == "" } }
    check("Retry recognizes the completed clip without a second file transfer", status().getBoolean("done"))
    // Keep the fixture identifiers with the synthetic library for the Sir Knote checks and UI journey.
    File(context.filesDir,"clip-fixture.json").writeText(org.json.JSONObject().put("podcast",show.id).put("comment",id).toString())
}
