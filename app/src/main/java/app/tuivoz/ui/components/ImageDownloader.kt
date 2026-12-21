/** Saves post images to Downloads, mirroring TuiVoz web imageDownload.js. */
package app.tuivoz.ui.components

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import app.tuivoz.TuiVozApp
import app.tuivoz.core.Fmt
import app.tuivoz.data.DownloadedImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

object ImageDownloader {
    private val EXTENSIONS = mapOf(
        "image/jpeg" to "jpg",
        "image/png" to "png",
        "image/gif" to "gif",
        "image/webp" to "webp",
        "image/avif" to "avif",
        "image/bmp" to "bmp",
        "image/svg+xml" to "svg"
    )

    private val ILLEGAL_NAME = Regex("[<>:\"/\\\\|?*\\x00-\\x1f]")
    private val EXT_NAME = Regex("[a-z0-9]{2,5}", RegexOption.IGNORE_CASE)
    private val DOT_EXT = Regex("\\.[^.]+$")
    private val WEBP_URL = Regex("\\.webp(?:$|[?#])", RegexOption.IGNORE_CASE)

    fun isAnimatedWebp(bytes: ByteArray): Boolean {
        val len = minOf(bytes.size, 65_536)
        if (len < 12) return false
        val header = String(bytes, 0, len, Charsets.ISO_8859_1)
        return header.contains("ANIM") && header.contains("ANMF")
    }

    fun fileName(sourceUrl: String, type: String, forceJpg: Boolean, attachmentName: String = ""): String {
        var base = attachmentName.takeIf { it.isNotBlank() } ?: try {
            if (sourceUrl.startsWith("data:", ignoreCase = true)) null
            else Uri.parse(sourceUrl).path.orEmpty().split('/').lastOrNull { it.isNotBlank() }
        } catch (_: Exception) {
            null
        } ?: "voz-image"
        base = base.replace(ILLEGAL_NAME, "-").take(120).ifBlank { "voz-image" }
        val ext = when {
            forceJpg -> "jpg"
            else -> EXTENSIONS[type.substringBefore(';').trim().lowercase()]
                ?: base.substringAfterLast('.', "").takeIf { EXT_NAME.matches(it) }
                ?: "jpg"
        }
        return "${base.replace(DOT_EXT, "")}.$ext"
    }

    private fun webpToJpeg(bytes: ByteArray): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        if (bounds.outWidth.toLong() * bounds.outHeight > 16_000_000L) return null
        val source = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        ) ?: return null
        val flattened = try {
            Bitmap.createBitmap(source.width, source.height, Bitmap.Config.RGB_565).also { out ->
                val canvas = Canvas(out)
                canvas.drawColor(android.graphics.Color.WHITE)
                canvas.drawBitmap(source, 0f, 0f, null)
            }
        } catch (_: Exception) {
            source.recycle()
            return null
        }
        return try {
            val out = ByteArrayOutputStream()
            if (!flattened.compress(Bitmap.CompressFormat.JPEG, 92, out)) null else out.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            if (flattened !== source) flattened.recycle()
            source.recycle()
        }
    }

    data class Prepared(val bytes: ByteArray, val mime: String, val name: String)

    fun prepare(download: DownloadedImage, sourceUrl: String): Prepared {
        val mime = download.contentType.substringBefore(';').trim().lowercase().ifBlank { "image/jpeg" }
        val isWebp = mime == "image/webp" || WEBP_URL.containsMatchIn(sourceUrl)
        val convert = isWebp && !isAnimatedWebp(download.bytes)
        if (convert) {
            val jpg = webpToJpeg(download.bytes)
            if (jpg != null) {
                val name = fileName(sourceUrl, "image/jpeg", forceJpg = true, attachmentName = download.filename)
                return Prepared(jpg, "image/jpeg", name)
            }
        }
        val name = fileName(sourceUrl, mime, forceJpg = false, attachmentName = download.filename)
        return Prepared(download.bytes, mime, name)
    }

    fun save(context: Context, bytes: ByteArray, mime: String, name: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/TuiVoz")
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
                resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
            } else {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                File(dir, name).writeBytes(bytes)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun load(source: String): Prepared? = withContext(Dispatchers.IO) {
        try {
            val download = if (Fmt.isDataImage(source)) {
                if (source.length > 16 * 1024 * 1024) return@withContext null
                val subtype = Fmt.dataImageSubtype(source)
                val mime = if (subtype == "jpg") "image/jpeg" else "image/$subtype"
                DownloadedImage(Base64.decode(Fmt.dataImageBase64(source), Base64.DEFAULT), mime)
            } else {
                TuiVozApp.graph.api.imageDownload(source)
            }
            prepare(download, source)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun downloadToDownloads(context: Context, source: String): Boolean = withContext(Dispatchers.IO) {
        val prepared = load(source) ?: return@withContext false
        save(context, prepared.bytes, prepared.mime, prepared.name)
    }
}
