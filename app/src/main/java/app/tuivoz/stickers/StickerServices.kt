/** Imgur album import + pik.vn image preparation/upload. */
package app.tuivoz.stickers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import app.tuivoz.data.TuiVozApi
import app.tuivoz.core.arr
import app.tuivoz.core.bool
import app.tuivoz.core.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.max

object ImgurImport {
    suspend fun fetchAlbumImages(api: TuiVozApi, albumId: String): List<String> {
        val payload = api.imgurAlbum(albumId)
        val data = payload.arr("data")
        if (!payload.bool("success") || data.length() == 0) throw IllegalStateException("Album không được tìm thấy hoặc trống.")
        val links = ArrayList<String>()
        for (i in 0 until data.length()) {
            val link = data.optJSONObject(i)?.str("link").orEmpty()
            if (link.contains("imgur.com")) links.add(link)
        }
        if (links.isEmpty()) throw IllegalStateException("Album không có hình ảnh hợp lệ để hiển thị.")
        return links
    }

    private fun stickerDataUrl(bytes: ByteArray): String? {
        val bitmap = ImageCodec.decodeScaled(bytes, 400) ?: return null
        return try {
            ImageCodec.webpDataUrl(bitmap, 80, StickerRules.MAX_BASE64)
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun importAlbum(api: TuiVozApi, name: String, link: String): StickerAlbum {
        val albumId = StickerRules.extractAlbumId(link)
            ?: throw IllegalArgumentException("Định dạng URL album imgur không hợp lệ. Ví dụ: https://imgur.com/a/ALBUMID")
        val links = fetchAlbumImages(api, albumId)
        val images = ArrayList<StickerImage>()
        for (batch in links.chunked(5)) {
            val results = coroutineScope {
                batch.map { imageUrl ->
                    async {
                        try {
                            val dl = api.imageDownload(imageUrl)
                            val data = stickerDataUrl(dl.bytes)
                            StickerImage(imageUrl, data)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            StickerImage(imageUrl)
                        }
                    }
                }.awaitAll()
            }
            images.addAll(results)
        }
        return StickerAlbum(
            id = StickerRules.makeId(),
            name = name.trim().take(StickerRules.MAX_NAME).ifBlank { "Imgur $albumId" },
            type = "imgur",
            preview = images.firstOrNull()?.base64 ?: images.first().url,
            images = images,
            link = link,
            albumId = albumId,
            savedAt = System.currentTimeMillis().toString()
        )
    }
}

data class PikUploadResult(val url: String, val deleteUrl: String, val exists: Boolean)

object StickerLocal {
    fun imageFileToBase64(context: Context, uri: Uri, maxSize: Int = 400, quality: Int = 80): String {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty()
        val maxRawBytes = 16L * 1024L * 1024L
        val bytes = resolver.openInputStream(uri)?.use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxRawBytes) throw IllegalStateException("Ảnh quá lớn.")
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        } ?: throw IllegalStateException("Không đọc được tệp")
        if (mime == "image/gif") {
            val data = "data:image/gif;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
            if (data.length > StickerRules.MAX_BASE64) throw IllegalStateException("Ảnh GIF quá lớn.")
            return data
        }
        val bitmap = ImageCodec.decodeScaled(bytes, maxSize)
            ?: throw IllegalStateException("Không đọc được hình ảnh")
        return try {
            ImageCodec.webpDataUrl(bitmap, quality, StickerRules.MAX_BASE64)
                ?: throw IllegalStateException("Ảnh quá lớn.")
        } finally {
            bitmap.recycle()
        }
    }
}

object PikUploader {
    private const val MAX_SIZE = 1920
    private const val ORIGINAL_MAX = 16384
    private const val MAX_BYTES = 12L * 1024L * 1024L

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xff) }
    }

    fun prepare(context: Context, uri: Uri): Triple<ByteArray, String, String> {
        val resolver = context.contentResolver
        val bytes = resolver.openInputStream(uri)?.use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                total += read
                if (total > MAX_BYTES) throw IllegalStateException("Ảnh quá lớn (tối đa 12 MB).")
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        } ?: throw IllegalStateException("Không đọc được ảnh.")
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) throw IllegalStateException("Ảnh quá lớn (tối đa 12 MB).")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalStateException("Ảnh không hợp lệ.")
        if (max(bounds.outWidth, bounds.outHeight) > ORIGINAL_MAX) throw IllegalStateException("Ảnh vượt quá 16384px.")
        val bitmap = ImageCodec.decodeScaled(bytes, MAX_SIZE)
            ?: throw IllegalStateException("Không đọc được ảnh.")
        val mime = resolver.getType(uri).orEmpty()
        val out = ByteArrayOutputStream()
        val format = if (mime == "image/png" || mime == "image/webp" || mime == "image/gif") "webp" else "jpeg"
        try {
            if (format == "webp") {
                bitmap.compress(Bitmap.CompressFormat.WEBP, 85, out)
            } else {
                val flattened = ImageCodec.flattenOnWhite(bitmap)
                try {
                    flattened.compress(Bitmap.CompressFormat.JPEG, 85, out)
                } finally {
                    flattened.recycle()
                }
            }
        } finally {
            bitmap.recycle()
        }
        val ext = if (format == "jpeg") "jpg" else format
        return Triple(out.toByteArray(), format, "image.$ext")
    }

    suspend fun upload(api: TuiVozApi, bytes: ByteArray, format: String, filename: String): PikUploadResult {
        val hash = sha256Hex(bytes)
        val payload = api.pikUpload(bytes, filename, hash, format)
        val url = payload.str("url")
        if (url.isBlank()) throw IllegalStateException("Tải ảnh lên pik.vn thất bại.")
        return PikUploadResult(url, payload.str("deleteUrl"), payload.bool("exists"))
    }
}
