/** Shared bitmap decode/scale/compress helpers for stickers and image uploads. */
package app.tuivoz.stickers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

object ImageCodec {
    fun decodeScaled(bytes: ByteArray, maxDim: Int): Bitmap? {
        if (bytes.isEmpty() || maxDim <= 0) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxDim * 2) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null
        if (decoded.byteCount > 48 * 1024 * 1024) {
            decoded.recycle()
            return null
        }
        val largest = max(decoded.width, decoded.height)
        if (largest <= maxDim) return decoded
        val ratio = maxDim.toFloat() / largest
        val targetW = max(1, (decoded.width * ratio).roundToInt())
        val targetH = max(1, (decoded.height * ratio).roundToInt())
        return try {
            val scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
            if (scaled !== decoded) decoded.recycle()
            scaled
        } catch (_: Exception) {
            decoded.recycle()
            null
        }
    }

    @Suppress("DEPRECATION")
    fun webpFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
        else Bitmap.CompressFormat.WEBP

    fun compressWebp(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(webpFormat(), quality, out)
        return out.toByteArray()
    }

    fun webpDataUrl(bitmap: Bitmap, quality: Int, maxLength: Int = Int.MAX_VALUE): String? {
        val data = "data:image/webp;base64," + Base64.encodeToString(compressWebp(bitmap, quality), Base64.NO_WRAP)
        return data.takeIf { it.length <= maxLength }
    }

    fun flattenOnWhite(bitmap: Bitmap): Bitmap {
        val flattened = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(flattened)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(bitmap, 0f, 0f, null)
        return flattened
    }
}
