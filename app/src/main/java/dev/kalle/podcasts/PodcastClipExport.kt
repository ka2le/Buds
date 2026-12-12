package dev.kalle.podcasts

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import java.io.File
import java.nio.ByteOrder
import kotlin.math.ceil

internal data class ClipWindow(val startMs: Long, val endMs: Long) {
    val hasAudio get() = endMs > startMs
}
internal fun selectedPodcastClipWindow(startMs: Long, endMs: Long, durationMs: Long? = null): ClipWindow {
    val limit = durationMs?.takeIf { it > 0 } ?: Long.MAX_VALUE
    val start = startMs.coerceIn(0, limit)
    return ClipWindow(start, endMs.coerceIn(start, limit))
}

internal fun ClipWindow.including(positionMs: Long, durationMs: Long? = null): ClipWindow {
    val position = positionMs.coerceIn(0, durationMs?.takeIf { it > 0 } ?: Long.MAX_VALUE)
    return ClipWindow(minOf(startMs, position), maxOf(endMs, position))
}

internal fun ClipWindow.noteRange() = if (hasAudio) "${PodcastNotesWire.clock(startMs)} – ${PodcastNotesWire.clock(endMs)}" else PodcastNotesWire.clock(startMs)
internal fun clipNoteText(text: String, window: ClipWindow) = if (window.hasAudio) window.noteRange() + "\n" + text else text
internal fun clipNoteBody(text: String, window: ClipWindow): String = if (window.hasAudio) text.removePrefix(window.noteRange() + "\n") else text
internal fun podcastClipWindow(positionMs: Long, durationMs: Long? = null): ClipWindow {
    val start = (positionMs - 10_000).coerceAtLeast(0)
    val end = (positionMs + 60_000).coerceAtMost(durationMs?.takeIf { it > 0 } ?: Long.MAX_VALUE)
    require(end > start) { uiText("No audio is available around this note", "Det finns inget ljud vid den här anteckningen") }
    return ClipWindow(start, end)
}

/** Decode just the requested window and encode a standalone AAC/M4A file, including MP3 feeds. */
internal object PodcastClipExport {
    fun export(source: String, output: File, window: ClipWindow, cancelled: () -> Boolean = { false }) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var track = -1
        var encodedDone = false
        var encodedEndUs = 0L
        var success = false
        val deadline = SystemClock.elapsedRealtime() + 180_000
        fun health() {
            check(!cancelled() && !Thread.currentThread().isInterrupted) { uiText("Audio clip cancelled", "Ljudklippet avbröts") }
            check(SystemClock.elapsedRealtime() < deadline) { uiText("Audio clip export took too long. Retry when the episode is downloaded.", "Exporten av ljudklippet tog för lång tid. Försök igen när avsnittet har hämtats.") }
        }
        val encoded = MediaCodec.BufferInfo()
        fun drain(wait: Long = 0) {
            val codec = encoder ?: return
            while (true) {
                health()
                val index = codec.dequeueOutputBuffer(encoded, wait)
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        check(!muxerStarted)
                        track = muxer!!.addTrack(codec.outputFormat); muxer!!.start(); muxerStarted = true
                    }
                    index >= 0 -> {
                        val buffer = requireNotNull(codec.getOutputBuffer(index))
                        if (encoded.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) encoded.size = 0
                        if (encoded.size > 0 && encoded.presentationTimeUs >= 0 && encoded.presentationTimeUs < encodedEndUs) {
                            check(muxerStarted)
                            buffer.position(encoded.offset); buffer.limit(encoded.offset + encoded.size)
                            muxer!!.writeSampleData(track, buffer, encoded)
                        }
                        if (encoded.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) encodedDone = true
                        codec.releaseOutputBuffer(index, false)
                    }
                }
            }
        }
        try {
            if (source.startsWith("http://") || source.startsWith("https://")) extractor.setDataSource(source, mapOf("User-Agent" to "Buds/1.0"))
            else extractor.setDataSource(source)
            val audio = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: error(uiText("This episode has no supported audio track", "Avsnittet saknar ljudspår som stöds"))
            val format = extractor.getTrackFormat(audio)
            extractor.selectTrack(audio)
            val startUs = window.startMs * 1000; val endUs = window.endMs * 1000
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            val decode = MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
            decoder = decode
            decode.configure(format, null, null, 0); decode.start()
            output.parentFile!!.mkdirs()
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var sampleRate = 0; var channels = 0; var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            var inputEnded = false; var decodedDone = false; var encoderEos = false; var queuedFrames = 0L
            val info = MediaCodec.BufferInfo()
            while (!encodedDone) {
                health()
                drain()
                if (!inputEnded) {
                    val slot = decode.dequeueInputBuffer(10_000)
                    if (slot >= 0) {
                        val buffer = requireNotNull(decode.getInputBuffer(slot)); buffer.clear()
                        val time = extractor.sampleTime
                        val size = if (time < 0 || time >= endUs) -1 else extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            decode.queueInputBuffer(slot, 0, 0, endUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputEnded = true
                        } else {
                            decode.queueInputBuffer(slot, 0, size, time, 0); extractor.advance()
                        }
                    }
                }
                if (!decodedDone) {
                    val slot = decode.dequeueOutputBuffer(info, 10_000)
                    if (slot == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        check(encoder == null) { uiText("The episode changed audio format inside this clip", "Avsnittet byter ljudformat mitt i klippet") }
                        val raw = decode.outputFormat
                        sampleRate = raw.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = raw.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        pcmEncoding = if (raw.containsKey(MediaFormat.KEY_PCM_ENCODING)) raw.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
                        require(channels in 1..2 && pcmEncoding in setOf(AudioFormat.ENCODING_PCM_16BIT, AudioFormat.ENCODING_PCM_FLOAT)) { uiText("This episode's audio layout is not supported for clips", "Avsnittets ljudformat stöds inte för klipp") }
                        val encode = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                        encoder = encode
                        encode.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                            setInteger(MediaFormat.KEY_BIT_RATE, 64_000 * channels)
                            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
                        }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                        encode.start()
                    } else if (slot >= 0) {
                        if (info.size > 0) {
                            val encode = requireNotNull(encoder) { uiText("Decoder supplied audio before its format", "Avkodaren levererade ljud före formatet") }
                            val raw = requireNotNull(decode.getOutputBuffer(slot)).duplicate().order(ByteOrder.nativeOrder())
                            val sourceBytes = if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
                            val frames = info.size / (sourceBytes * channels)
                            val left = ceil((startUs - info.presentationTimeUs).toDouble() * sampleRate / 1_000_000).toInt().coerceIn(0, frames)
                            val right = ceil((endUs - info.presentationTimeUs).toDouble() * sampleRate / 1_000_000).toInt().coerceIn(left, frames)
                            raw.position(info.offset + left * sourceBytes * channels)
                            raw.limit(info.offset + right * sourceBytes * channels)
                            var remaining = right - left
                            while (remaining > 0) {
                                health()
                                val input = encode.dequeueInputBuffer(10_000)
                                if (input < 0) { drain(); continue }
                                val pcm = requireNotNull(encode.getInputBuffer(input)).order(ByteOrder.nativeOrder()); pcm.clear()
                                val count = minOf(remaining, pcm.remaining() / (2 * channels))
                                require(count > 0)
                                repeat(count * channels) {
                                    pcm.putShort(if (sourceBytes == 4) (raw.float.coerceIn(-1f, 1f) * 32767).toInt().toShort() else raw.short)
                                }
                                encode.queueInputBuffer(input, 0, count * channels * 2, queuedFrames * 1_000_000 / sampleRate, 0)
                                queuedFrames += count; remaining -= count
                                encodedEndUs = queuedFrames * 1_000_000 / sampleRate
                                drain()
                            }
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) decodedDone = true
                        decode.releaseOutputBuffer(slot, false)
                    }
                }
                if (decodedDone && !encoderEos) {
                    require(queuedFrames > 0) { uiText("No audio is available around this note", "Det finns inget ljud vid den här anteckningen") }
                    val encode = requireNotNull(encoder)
                    val input = encode.dequeueInputBuffer(10_000)
                    if (input >= 0) { encode.queueInputBuffer(input, 0, 0, queuedFrames * 1_000_000 / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM); encoderEos = true }
                }
                if (encoderEos) drain(10_000)
            }
            check(muxerStarted)
            // AAC encoders include priming/tail packets. Keep the requested PCM timeline
            // and set the final sample's duration explicitly instead of exporting padding.
            val end = MediaCodec.BufferInfo().apply { set(0, 0, encodedEndUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
            muxer!!.writeSampleData(track, java.nio.ByteBuffer.allocate(0), end)
            muxer!!.stop(); muxerStarted = false
            check(output.length() > 0) { uiText("The audio clip is empty", "Ljudklippet är tomt") }
            success = true
        } finally {
            runCatching { decoder?.stop() }; decoder?.release()
            runCatching { encoder?.stop() }; encoder?.release()
            if (muxerStarted) runCatching { muxer?.stop() }
            muxer?.release(); extractor.release()
            if (!success) output.delete()
        }
    }
}
