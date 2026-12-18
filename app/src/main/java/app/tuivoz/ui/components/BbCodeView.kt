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
    private var targetWidth = placeholderWidth
    private var targetHeight = placeholderHeight
    private var alphaValue = 255
    private var colorFilterValue: ColorFilter? = null

    fun setLoaded(drawable: Drawable) {
        loaded = drawable
    }

    fun fit(maxWidthPx: Int, density: Float) {
        val d = loaded
        if (d == null) {
            targetWidth = placeholderWidth
            targetHeight = placeholderHeight
        } else {
            val w = maxOf(1, d.intrinsicWidth)
            val h = maxOf(1, d.intrinsicHeight)
            // Treat image pixels like web CSS pixels; scale to density and cap at available width.
            val naturalWidth = (w * density).toInt().coerceAtLeast(1)
            val naturalHeight = (h * density).toInt().coerceAtLeast(1)
            if (naturalWidth > maxWidthPx) {
                targetWidth = maxWidthPx.coerceAtLeast(1)
                targetHeight = maxOf(1, (h.toDouble() * targetWidth / w).toInt())
            } else {
                targetWidth = naturalWidth
                targetHeight = naturalHeight
            }
            d.setBounds(0, 0, targetWidth, targetHeight)
        }
        setBounds(0, 0, targetWidth, targetHeight)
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
    override fun getIntrinsicWidth(): Int = targetWidth
    override fun getIntrinsicHeight(): Int = targetHeight
}

private class HtmlImageGetter(
    private val context: android.content.Context,
    private val apiBase: String,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val textView: TextView,
    private val cache: ConcurrentHashMap<String, Drawable>,
    private val onImageLoaded: () -> Unit
) : Html.ImageGetter {
    private val density: Float get() = textView.resources.displayMetrics.density

    private fun maxImageWidth(): Int {
        val metrics = textView.resources.displayMetrics
        val fallback = metrics.widthPixels - (20f * metrics.density).toInt()
        val measured = if (textView.width > 0) {
            textView.width - textView.paddingLeft - textView.paddingRight
        } else {
            fallback
        }
        val capped = if (TuiVozApp.graph.settings.settings.value.imageOptimize) {
            minOf(measured, (500f * metrics.density).toInt())
        } else {
            measured
        }
        return maxOf((120f * metrics.density).toInt(), capped)
    }

    override fun getDrawable(source: String?): Drawable? {
        val raw = source?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val maxWidth = maxImageWidth()
        cache[raw]?.let { drawable ->
            (drawable as? RemoteDrawable)?.fit(maxWidth, density)
            return drawable
        }
        if (raw.startsWith("data:image/")) {
            return try {
                val data = raw.substringAfter(",")
                val bytes = Base64.decode(data, Base64.DEFAULT)
                val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                val holder = RemoteDrawable(48, 48)
                holder.setLoaded(BitmapDrawable(context.resources, bmp))
                holder.fit(maxWidth, density)
                cache[raw] = holder
                holder
            } catch (_: Exception) { null }
        }
        val resolved = resolveImageUrl(raw, apiBase)
        val placeholder = RemoteDrawable(48, 48)
        placeholder.fit(maxWidth, density)
        cache[raw] = placeholder
        scope.launch(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(context).data(resolved).crossfade(false).build()
                val result = context.imageLoader.execute(request)
                val drawable = (result as? coil.request.SuccessResult)?.drawable
                if (drawable != null) {
                    val copy = drawable.constantState?.newDrawable() ?: drawable
                    scope.launch(Dispatchers.Main) {
                        placeholder.setLoaded(copy)
                        placeholder.fit(maxImageWidth(), density)
                        onImageLoaded()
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
            fun render() {
                val getter = HtmlImageGetter(context, apiBase, scope, view, cache) {
                    view.post { render() }
                }
                val parsed = try {
                    Html.fromHtml(sourceHtml, Html.FROM_HTML_MODE_LEGACY, getter, null)
                } catch (_: Exception) {
                    Html.fromHtml(sourceHtml, Html.FROM_HTML_MODE_LEGACY)
                }
                view.text = parsed
            }
            render()
        }
    )
}
