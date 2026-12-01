package dev.kalle.podcasts

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Durable art, independent of RSS and audio transfers. Subscribed covers stay available offline. */
class ArtworkCache(private val directory: File, private val retainedUrls: () -> Set<String>) {
    private val memory = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val requests = ConcurrentHashMap<String, Mutex>()
    private val network = Semaphore(3)
    private val diskWrites = Mutex()

    fun peek(url: String?): Bitmap? = url?.let { memory.get(it) }

    suspend fun load(url: String): Bitmap? = withContext(Dispatchers.IO) {
        peek(url)?.let { return@withContext it }
        // Deduplicate only this URL. A slow server must never lock out another cover's disk read.
        requests.getOrPut(url) { Mutex() }.withLock {
            peek(url)?.let { return@withLock it }
            val file = File(directory, stableId(url))
            if (file.isFile) {
                runCatching { decode(file.readBytes()) }.getOrNull()?.let { bitmap ->
                    file.setLastModified(System.currentTimeMillis())
                    memory.put(url, bitmap)
                    return@withLock bitmap
                }
                file.delete()
            }
            try {
                val bytes = network.withPermit {
                    val connection = FeedNetwork.connection(url)
                    try {
                        require(connection.responseCode in 200..299)
                        connection.inputStream.use { input ->
                            val output = ByteArrayOutputStream()
                            val buffer = ByteArray(8192)
                            while (true) {
                                ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                require(output.size() + count <= 5 * 1024 * 1024)
                                output.write(buffer, 0, count)
                            }
                            output.toByteArray()
                        }
                    } finally { connection.disconnect() }
                }
                val bitmap = decode(bytes) ?: return@withLock null
                diskWrites.withLock {
                    // Persistence is best effort; a storage error must not hide a usable bitmap.
                    runCatching {
                        directory.mkdirs()
                        val partial = File(directory, "${file.name}.part")
                        try {
                            partial.writeBytes(bytes)
                            check(partial.renameTo(file))
                        } finally { partial.delete() }
                        val retained = retainedUrls().map { stableId(it) }.toSet() + file.name
                        val files = directory.listFiles().orEmpty().filter { it.extension != "part" }
                        var size = files.sumOf { it.length() }
                        for (old in files.sortedBy { it.lastModified() }) {
                            if (size <= 32 * 1024 * 1024) break
                            if (old.name !in retained) {
                                val length = old.length()
                                if (old.delete()) size -= length
                            }
                        }
                    }
                }
                memory.put(url, bitmap)
                bitmap
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > 600) inSampleSize *= 2
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
