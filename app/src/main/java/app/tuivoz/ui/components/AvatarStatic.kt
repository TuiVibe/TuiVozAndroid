/** Freezes animated avatars to first frame, mirroring TuiVoz web avatarStatic.js. */
package app.tuivoz.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.tuivoz.TuiVozApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

object AvatarStatic {
    private const val SNIFF_BYTES = 65_536
    private val NONE = Any()
    private val cache = ConcurrentHashMap<String, Any>()
    private val inflight = ConcurrentHashMap<String, CompletableDeferred<Bitmap?>>()

    private fun ascii(bytes: ByteArray, start: Int, length: Int): String {
        if (start < 0 || start >= bytes.size) return ""
        val end = minOf(start + length, bytes.size)
        return String(bytes, start, end - start, Charsets.ISO_8859_1)
    }

    private fun gifFrameCount(bytes: ByteArray): Int {
        if (ascii(bytes, 0, 3) != "GIF" || bytes.size < 13) return 0
        var i = 6
        val packed = bytes[i + 4].toInt() and 0xFF
        i += 7
        if (packed and 0x80 != 0) i += 3 * (1 shl ((packed and 0x07) + 1))
        var frames = 0
        fun skipSubBlocks() {
            while (i < bytes.size) {
                val size = bytes[i].toInt() and 0xFF
                i += 1
                if (size == 0) return
                i += size
            }
        }
        while (i < bytes.size) {
            val marker = bytes[i].toInt() and 0xFF
            if (marker == 0x3b) break
            if (marker == 0x21) {
                i += 2
                skipSubBlocks()
            } else if (marker == 0x2c) {
                frames += 1
                if (i + 9 >= bytes.size) break
                val flags = bytes[i + 9].toInt() and 0xFF
                i += 10
                if (flags and 0x80 != 0) i += 3 * (1 shl ((flags and 0x07) + 1))
                i += 1
                skipSubBlocks()
            } else {
                break
            }
        }
        return frames
    }

    private fun isAnimatedWebp(bytes: ByteArray): Boolean {
        if (ascii(bytes, 0, 4) != "RIFF" || ascii(bytes, 8, 4) != "WEBP") return false
        val header = ascii(bytes, 12, minOf(SNIFF_BYTES, bytes.size - 12))
        return header.contains("ANIM") && header.contains("ANMF")
    }

    private fun isApng(bytes: ByteArray): Boolean {
        if (bytes.size < 8 || (bytes[0].toInt() and 0xFF) != 0x89 || ascii(bytes, 1, 3) != "PNG") return false
        val text = ascii(bytes, 8, minOf(SNIFF_BYTES, bytes.size - 8))
        val control = text.indexOf("acTL")
        val data = text.indexOf("IDAT")
        return control >= 0 && (data < 0 || control < data)
    }

    private fun isAnimated(bytes: ByteArray): Boolean {
        if (bytes.size >= 3 && (bytes[0].toInt() and 0xFF) == 0x47 && bytes[1].toInt() == 0x49 && bytes[2].toInt() == 0x46) {
            return gifFrameCount(bytes) > 1
        }
        if (isAnimatedWebp(bytes)) return true
        return isApng(bytes)
    }

    private fun decodeFirstFrame(bytes: ByteArray): Bitmap? {
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()?.let { return it }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            return runCatching {
                val source = android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))
                android.graphics.ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                    decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }.getOrNull()
        }
        return null
    }

    private suspend fun resolve(source: String): Bitmap? {
        val api = TuiVozApp.graph.api
        val head = api.imageDownload(source, limit = SNIFF_BYTES)
        val undecided = head.totalBytes > head.bytes.size && ascii(head.bytes, 0, 3) == "GIF"
        if (!isAnimated(head.bytes) && !undecided) return null
        val full = if (undecided || head.totalBytes > head.bytes.size) api.imageDownload(source) else head
        if (!isAnimated(full.bytes)) return null
        return decodeFirstFrame(full.bytes)
    }

    /** Returns first-frame bitmap for animated avatars, or null for static/undecodable. */
    suspend fun stillFor(source: String): Bitmap? {
        val hit = cache[source]
        if (hit != null) return hit as? Bitmap
        val deferred = CompletableDeferred<Bitmap?>()
        val existing = inflight.putIfAbsent(source, deferred)
        if (existing != null) return existing.await()
        try {
            val result = withContext(Dispatchers.IO) {
                runCatching { resolve(source) }.getOrNull()
            }
            cache[source] = result ?: NONE
            deferred.complete(result)
            return result
        } catch (e: CancellationException) {
            deferred.cancel()
            throw e
        } finally {
            inflight.remove(source)
        }
    }
}
