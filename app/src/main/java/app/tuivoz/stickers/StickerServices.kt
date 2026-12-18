/** Imgur album import + pik.vn image preparation/upload. */
package app.tuivoz.stickers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.webkit.MimeTypeMap
import app.tuivoz.data.TuiVozApi
import app.tuivoz.core.arr
import app.tuivoz.core.bool
import app.tuivoz.core.str
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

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

    suspend fun importAlbum(api: TuiVozApi, name: String, link: String): StickerAlbum {
        val albumId = StickerRules.extractAlbumId(link)
            ?: throw IllegalArgumentException("Định dạng URL album imgur không hợp lệ. Ví dụ: https://imgur.com/a/ALBUMID")
        val links = fetchAlbumImages(api, albumId)
        val images = links.map { StickerImage(it) }
        return StickerAlbum(
            id = StickerRules.makeId(),
            name = name.trim().take(StickerRules.MAX_NAME).ifBlank { "Imgur $albumId" },
            type = "imgur",
            preview = images.first().url,
            images = images,
            link = link,
            albumId = albumId,
            savedAt = System.currentTimeMillis().toString()
        )
    }
}

data class PikUploadResult(val url: String, val deleteUrl: String, val exists: Boolean)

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
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Không đọc được ảnh.")
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) throw IllegalStateException("Ảnh quá lớn (tối đa 12 MB).")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalStateException("Ảnh không hợp lệ.")
        if (max(bounds.outWidth, bounds.outHeight) > ORIGINAL_MAX) throw IllegalStateException("Ảnh vượt quá 16384px.")
        val sample = if (max(bounds.outWidth, bounds.outHeight) > MAX_SIZE * 2) 2 else 1
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IllegalStateException("Không đọc được ảnh.")
        val scale = minOf(1f, MAX_SIZE.toFloat() / max(decoded.width, decoded.height))
        val targetW = max(1, (decoded.width * scale).roundToInt())
        val targetH = max(1, (decoded.height * scale).roundToInt())
        val bitmap = if (decoded.width == targetW && decoded.height == targetH) decoded else Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
        val mime = resolver.getType(uri).orEmpty()
        val out = ByteArrayOutputStream()
        val format: String
        if (mime == "image/png" || mime == "image/webp" || mime == "image/gif") {
            format = "webp"
            bitmap.compress(Bitmap.CompressFormat.WEBP, 85, out)
        } else {
            format = "jpeg"
            val flattened = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(flattened)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(bitmap, 0f, 0f, null)
            flattened.compress(Bitmap.CompressFormat.JPEG, 85, out)
        }
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime).orEmpty().ifBlank { format }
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
