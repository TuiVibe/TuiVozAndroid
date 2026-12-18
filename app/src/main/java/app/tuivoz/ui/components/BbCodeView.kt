/** HTML/BBCode post body renderer using TextView + Coil image getter. */
package app.tuivoz.ui.components

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.Html
import android.text.method.LinkMovementMethod
import android.util.Base64
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import app.tuivoz.TuiVozApp
import app.tuivoz.bbcode.BbCode
import app.tuivoz.core.Fmt
import app.tuivoz.settings.LocalPostScale
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

private class RemoteDrawable(
    private val placeholderWidth: Int,
    private val placeholderHeight: Int
) : Drawable() {
    private var loaded: Drawable? = null
    private var alphaValue = 255
    private var colorFilterValue: ColorFilter? = null

    fun setLoaded(drawable: Drawable) {
        loaded = drawable
        val w = maxOf(1, drawable.intrinsicWidth)
        val h = maxOf(1, drawable.intrinsicHeight)
        drawable.setBounds(0, 0, w, h)
        setBounds(0, 0, w, h)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val d = loaded ?: return
        d.alpha = alphaValue
        d.colorFilter = colorFilterValue
        d.draw(canvas)
    }

    override fun setAlpha(alpha: Int) { alphaValue = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { colorFilterValue = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth(): Int = loaded?.intrinsicWidth ?: placeholderWidth
    override fun getIntrinsicHeight(): Int = loaded?.intrinsicHeight ?: placeholderHeight
}

private class HtmlImageGetter(
    private val context: android.content.Context,
    private val apiBase: String,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val textView: TextView,
    private val cache: ConcurrentHashMap<String, Drawable>
) : Html.ImageGetter {
    override fun getDrawable(source: String?): Drawable? {
        val raw = source?.trim().orEmpty()
        if (raw.isEmpty()) return null
        cache[raw]?.let { return it }
        if (raw.startsWith("data:image/")) {
            return try {
                val data = raw.substringAfter(",")
                val bytes = Base64.decode(data, Base64.DEFAULT)
                val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                val drawable = BitmapDrawable(context.resources, bmp)
                drawable.setBounds(0, 0, maxOf(1, bmp.width), maxOf(1, bmp.height))
                cache[raw] = drawable
                drawable
            } catch (_: Exception) { null }
        }
        val resolved = resolveImageUrl(raw, apiBase)
        val placeholder = RemoteDrawable(48, 48)
        cache[raw] = placeholder
        scope.launch(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(context).data(resolved).crossfade(false).build()
                val result = context.imageLoader.execute(request)
                val drawable = (result as? coil.request.SuccessResult)?.drawable
                if (drawable != null) {
                    val maxWidth = maxOf(120, textView.width - textView.paddingLeft - textView.paddingRight)
                    val w = drawable.intrinsicWidth.coerceAtLeast(1)
                    val h = drawable.intrinsicHeight.coerceAtLeast(1)
                    val scale = if (w > maxWidth) maxWidth.toFloat() / w else 1f
                    val targetW = (w * scale).toInt().coerceAtLeast(1)
                    val targetH = (h * scale).toInt().coerceAtLeast(1)
                    val copy = drawable.constantState?.newDrawable() ?: drawable
                    copy.setBounds(0, 0, targetW, targetH)
                    scope.launch(Dispatchers.Main) {
                        placeholder.setLoaded(copy)
                        textView.invalidate()
                        textView.requestLayout()
                    }
                }
            } catch (_: Exception) {
                // Keep transparent placeholder.
            }
        }
        return placeholder
    }

    private fun resolveImageUrl(raw: String, apiBase: String): String {
        val base = apiBase.trimEnd('/')
        val attach = Regex("/attachments/(?:[^/?#]*\\.)?(\\d+)/?", RegexOption.IGNORE_CASE).find(raw)
        if (attach != null && !raw.contains("data.voz.vn")) {
            return "$base/api/attachment-download?id=${attach.groupValues[1]}&name=x"
        }
        return when {
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("/") -> "https://voz.vn$raw"
            raw.startsWith("http://") || raw.startsWith("https://") -> {
                if (TuiVozApp.graph.settings.settings.value.proxyImages) Fmt.imageProxyUrl(base, raw) else raw
            }
            else -> raw
        }
    }
}

@Composable
fun BbCodeView(
    html: String?,
    bbcode: String? = null,
    modifier: Modifier = Modifier
) {
    val tv = tvColors()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val postScale = LocalPostScale.current
    val apiBase = TuiVozApp.graph.api.baseUrl
    val cache = remember { ConcurrentHashMap<String, Drawable>() }
    val sourceHtml = remember(html, bbcode) {
        html?.takeIf { it.isNotBlank() } ?: BbCode.fallbackHtml(bbcode.orEmpty())
    }
    val textColor = tv.text.toArgb()
    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { ctx ->
            TextView(ctx).apply {
                setTextColor(textColor)
                textSize = 16f * postScale
                setLineSpacing(0f, 1.35f)
                movementMethod = LinkMovementMethod.getInstance()
                setLinkTextColor(tv.link.toArgb())
                setPadding(0, 0, 0, 0)
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                includeFontPadding = false
            }
        },
        update = { view ->
            view.setTextColor(textColor)
            view.textSize = 16f * postScale
            view.setLinkTextColor(tv.link.toArgb())
            val getter = HtmlImageGetter(context, apiBase, scope, view, cache)
            val parsed = try {
                Html.fromHtml(sourceHtml, Html.FROM_HTML_MODE_LEGACY, getter, null)
            } catch (_: Exception) {
                Html.fromHtml(sourceHtml, Html.FROM_HTML_MODE_LEGACY)
            }
            view.text = parsed
        }
    )
}
