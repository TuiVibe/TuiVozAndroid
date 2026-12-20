/** PNG export helpers for post screenshots. */
package app.tuivoz.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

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
}
