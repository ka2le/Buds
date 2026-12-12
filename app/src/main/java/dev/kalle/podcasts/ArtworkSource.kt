package dev.kalle.podcasts

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Publishers can serve large originals even when their URL asks for a smaller cover. */
object ArtworkSource {
    const val MAX_BYTES = 16 * 1024 * 1024
    fun read(input: InputStream, checkActive: () -> Unit = {}): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            checkActive()
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= MAX_BYTES) { uiText("This cover image is larger than 16 MB.", "Omslagsbilden är större än 16 MB.") }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
}
