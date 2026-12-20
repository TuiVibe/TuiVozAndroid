/** PNG export helpers for post screenshots. */
package app.tuivoz.ui.components

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File

object PostScreenshot {
    fun fileName(postId: Long): String = "voz-post-$postId.png"

    fun encodePng(bitmap: Bitmap): ByteArray? {
        val safe: Bitmap = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else (bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null)
        return try {
            val out = ByteArrayOutputStream()
            if (!safe.compress(Bitmap.CompressFormat.PNG, 100, out)) return null
            out.toByteArray().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        } finally {
            if (safe !== bitmap) safe.recycle()
        }
    }

    private fun cacheFile(context: Context, bytes: ByteArray, name: String): File {
        val dir = File(context.cacheDir, "post_screenshots").apply { mkdirs() }
        val file = File(dir, name)
        file.writeBytes(bytes)
        val keepName = file.name
        dir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.drop(20)
            ?.forEach { old -> if (old.name != keepName) runCatching { old.delete() } }
        return file
    }

    private fun contentUri(context: Context, file: File) =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    fun copyImage(context: Context, bytes: ByteArray, name: String): Boolean {
        return try {
            val file = cacheFile(context, bytes, name)
            val uri = contentUri(context, file)
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(ClipData.newUri(context.contentResolver, "post-screenshot", uri))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun copyText(context: Context, text: String): Boolean {
        if (text.isBlank()) return false
        return try {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(ClipData.newPlainText("tuivoz-link", text))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun shareImage(context: Context, bytes: ByteArray, name: String, title: String): Boolean {
        return try {
            val file = cacheFile(context, bytes, name)
            val uri = contentUri(context, file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                if (title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "Chia sẻ ảnh bài viết")
            if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun downloadImage(context: Context, bytes: ByteArray, name: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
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
}
