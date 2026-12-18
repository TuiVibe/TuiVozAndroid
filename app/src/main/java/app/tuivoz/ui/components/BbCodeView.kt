/** HTML/BBCode post body renderer using TextView + Coil image getter. */
package app.tuivoz.ui.components

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.Html
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.URLSpan
import android.util.Base64
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.tuivoz.TuiVozApp
import app.tuivoz.bbcode.BbCode
import app.tuivoz.core.Fmt
import app.tuivoz.settings.LocalPostScale
import app.tuivoz.settings.LocalTuiVozFontName
import app.tuivoz.settings.typefaceFor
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
        return Fmt.imageSrc(base, raw, TuiVozApp.graph.settings.settings.value.proxyImages)
    }
}

private class TvLinkSpan(url: String, private val color: Int) : URLSpan(url) {
    override fun updateDrawState(ds: TextPaint) {
        super.updateDrawState(ds)
        ds.color = color
        ds.linkColor = color
        ds.isUnderlineText = false
    }
}

private data class HtmlBlock(
    val textHtml: String? = null,
    val quoteName: String = "",
    val quoteSourceText: String = "",
    val quoteSourceHref: String = "",
    val quoteHtml: String = "",
    val isQuote: Boolean = false
)

private fun indexOfTag(html: String, tag: String, start: Int): Int =
    html.indexOf(tag, start, ignoreCase = true)

private fun attrValue(tag: String, name: String): String {
    val m = Regex("(?i)\\b${Regex.escape(name)}\\s*=\\s*\"([^\"]*)\"").find(tag) ?: return ""
    return Html.fromHtml(m.groupValues[1], Html.FROM_HTML_MODE_LEGACY).toString()
}

private fun stripHtmlText(html: String): String =
    try {
        Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()
    } catch (_: Exception) {
        html.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
    }

private fun cleanSegment(html: String): String {
    var s = html.trim()
    s = s.replace(Regex("^(?:<br\\s*/?>\\s*)+", RegexOption.IGNORE_CASE), "")
    s = s.replace(Regex("(?:\\s*<br\\s*/?>)+$", RegexOption.IGNORE_CASE), "")
    return s.trim()
}

private fun normalizeHtml(raw: String, baseUrl: String): String {
    val base = baseUrl.trimEnd('/')
    var html = raw
    html = html.replace(Regex("(?i)href=\"//([^\"]+)\""), "href=\"https://$1\"")
    html = html.replace(Regex("(?i)href=\"/(?!/)([^\"]*)\""), "href=\"$base/$1\"")

    val tagRe = Regex("<[^>]+>")
    val out = StringBuilder(html.length)
    var last = 0
    var inPre = false
    for (m in tagRe.findAll(html)) {
        val text = html.substring(last, m.range.first)
        out.append(if (inPre) text else text.replace(Regex("\\s+"), " "))
        val tag = m.value
        out.append(tag)
        val lower = tag.lowercase()
        if (lower.startsWith("<pre")) inPre = true else if (lower.startsWith("</pre")) inPre = false
        last = m.range.last + 1
    }
    val tail = html.substring(last)
    out.append(if (inPre) tail else tail.replace(Regex("\\s+"), " "))
    var result = out.toString()
    result = result.replace(Regex("(<a\\b[^>]*>)\\s+"), "$1")
    result = result.replace(Regex("\\s+(</a>)"), "$1")
    result = result.replace(Regex(">\\s+<(?=/?(?:div|p|br|blockquote|table|tbody|tr|td|ul|ol|li|h[1-6])\\b)", RegexOption.IGNORE_CASE), "><")
    result = result.replace(Regex("(<(?:div|p|blockquote|table|tbody|tr|td|ul|ol|li|h[1-6])\\b[^>]*>)\\s+", RegexOption.IGNORE_CASE), "$1")
    return result
}

private fun parseBlocks(rawHtml: String): List<HtmlBlock> {
    val blocks = ArrayList<HtmlBlock>()
    fun addText(segment: String) {
        val cleaned = cleanSegment(segment)
        if (cleaned.isNotBlank()) blocks.add(HtmlBlock(textHtml = cleaned))
    }
    var pos = 0
    val html = rawHtml
    while (pos < html.length) {
        val open = indexOfTag(html, "<blockquote", pos)
        if (open < 0) {
            addText(html.substring(pos))
            break
        }
        addText(html.substring(pos, open))
        val openEnd = html.indexOf('>', open)
        if (openEnd < 0) {
            addText(html.substring(open))
            break
        }
        val openTag = html.substring(open, openEnd + 1)
        val name = attrValue(openTag, "data-name")
        var depth = 1
        var scan = openEnd + 1
        var closeStart = -1
        var closeEnd = -1
        while (scan < html.length && depth > 0) {
            val nextOpen = indexOfTag(html, "<blockquote", scan)
            val nextClose = indexOfTag(html, "</blockquote", scan)
            if (nextClose < 0) break
            if (nextOpen >= 0 && nextOpen < nextClose) {
                depth++
                val e = html.indexOf('>', nextOpen)
                scan = if (e < 0) html.length else e + 1
            } else {
                depth--
                val e = html.indexOf('>', nextClose)
                val after = if (e < 0) html.length else e + 1
                if (depth == 0) {
                    closeStart = nextClose
                    closeEnd = after
                }
                scan = after
            }
        }
        if (closeStart < 0) {
            addText(html.substring(open))
            break
        }
        var content = html.substring(openEnd + 1, closeStart)
        var sourceText = ""
        var sourceHref = ""
        val sourceRe = Regex("^\\s*<a\\b([^>]*)>([\\s\\S]*?)</a>\\s*", RegexOption.IGNORE_CASE)
        val sourceMatch = sourceRe.find(content)
        if (sourceMatch != null) {
            val attrs = sourceMatch.groupValues[1]
            if (attrs.contains("quote-source", ignoreCase = true) || attrs.contains("/p/", ignoreCase = true)) {
                sourceHref = attrValue("<a $attrs>", "href")
                sourceText = stripHtmlText(sourceMatch.groupValues[2])
                content = content.substring(sourceMatch.range.last + 1)
            }
        }
        blocks.add(
            HtmlBlock(
                quoteName = name,
                quoteSourceText = sourceText,
                quoteSourceHref = sourceHref,
                quoteHtml = content,
                isQuote = true
            )
        )
        pos = closeEnd
    }
    return blocks
}

private fun styleLinks(parsed: Spanned, linkColor: Int): Spanned {
    val builder = SpannableStringBuilder(parsed)
    val spans = builder.getSpans(0, builder.length, URLSpan::class.java)
    for (span in spans) {
        val start = builder.getSpanStart(span)
        val end = builder.getSpanEnd(span)
        val flags = builder.getSpanFlags(span)
        if (start >= 0 && end >= 0) {
            builder.removeSpan(span)
            builder.setSpan(TvLinkSpan(span.url, linkColor), start, end, flags)
        }
    }
    return builder
}

@Composable
private fun HtmlTextView(
    html: String,
    fontSizeSp: Float,
    imageCache: ConcurrentHashMap<String, Drawable>,
    modifier: Modifier = Modifier
) {
    val tv = tvColors()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val apiBase = TuiVozApp.graph.api.baseUrl
    val fontName = LocalTuiVozFontName.current
    val baseTypeface = remember(context, fontName) {
        typefaceFor(context, fontName) ?: Typeface.DEFAULT
    }
    val textColor = tv.text.toArgb()
    val linkColor = tv.link.toArgb()
    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { ctx ->
            TextView(ctx).apply {
                setTextColor(textColor)
                textSize = fontSizeSp
                setLineSpacing(0f, 1.5f)
                movementMethod = LinkMovementMethod.getInstance()
                setLinkTextColor(linkColor)
                setPadding(0, 0, 0, 0)
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                includeFontPadding = false
                typeface = baseTypeface
            }
        },
        update = { view ->
            view.typeface = baseTypeface
            view.setTextColor(textColor)
            view.textSize = fontSizeSp
            view.setLinkTextColor(linkColor)
            fun render() {
                val getter = HtmlImageGetter(context, apiBase, scope, view, imageCache) {
                    view.post { render() }
                }
                val parsed = try {
                    Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY, getter, null)
                } catch (_: Exception) {
                    Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY)
                }
                view.text = styleLinks(parsed, linkColor)
            }
            render()
        }
    )
}

@Composable
private fun QuoteBlock(
    block: HtmlBlock,
    postScale: Float,
    imageCache: ConcurrentHashMap<String, Drawable>,
    modifier: Modifier = Modifier
) {
    val tv = tvColors()
    val context = LocalContext.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(topStart = 0.dp, topEnd = 3.dp, bottomEnd = 3.dp, bottomStart = 0.dp))
            .background(tv.quoteBg)
            .drawBehind {
                drawRect(color = tv.quoteBorder, size = Size(3.dp.toPx(), size.height))
            }
            .padding(start = 15.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
    ) {
        if (block.quoteSourceText.isNotBlank()) {
            var sourceModifier = Modifier.padding(bottom = 4.dp)
            if (block.quoteSourceHref.isNotBlank()) {
                sourceModifier = sourceModifier.clickable { openUrl(context, block.quoteSourceHref) }
            }
            Text(
                text = block.quoteSourceText,
                color = tv.link,
                fontSize = (12 * postScale).sp,
                lineHeight = (18 * postScale).sp,
                fontWeight = FontWeight.SemiBold,
                modifier = sourceModifier
            )
        } else if (block.quoteName.isNotBlank()) {
            Text(
                text = block.quoteName,
                color = tv.dimmed,
                fontSize = (12 * postScale).sp,
                lineHeight = (18 * postScale).sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        HtmlBlocksContent(
            html = block.quoteHtml,
            fontSizeSp = 15f * postScale,
            imageCache = imageCache
        )
    }
}

@Composable
private fun HtmlBlocksContent(
    html: String,
    fontSizeSp: Float,
    imageCache: ConcurrentHashMap<String, Drawable>,
    modifier: Modifier = Modifier
) {
    val blocks = remember(html) { parseBlocks(html) }
    Column(modifier = modifier.fillMaxWidth()) {
        blocks.forEach { block ->
            if (block.isQuote) {
                QuoteBlock(
                    block = block,
                    postScale = LocalPostScale.current,
                    imageCache = imageCache
                )
            } else {
                block.textHtml?.let { text ->
                    HtmlTextView(
                        html = text,
                        fontSizeSp = fontSizeSp,
                        imageCache = imageCache
                    )
                }
            }
        }
    }
}

@Composable
fun BbCodeView(
    html: String?,
    bbcode: String? = null,
    modifier: Modifier = Modifier
) {
    val postScale = LocalPostScale.current
    val apiBase = TuiVozApp.graph.api.baseUrl
    val imageCache = remember { ConcurrentHashMap<String, Drawable>() }
    val sourceHtml = remember(html, bbcode, apiBase) {
        val raw = html?.takeIf { it.isNotBlank() } ?: BbCode.fallbackHtml(bbcode.orEmpty())
        normalizeHtml(raw, apiBase)
    }
    HtmlBlocksContent(
        html = sourceHtml,
        fontSizeSp = 16f * postScale,
        imageCache = imageCache,
        modifier = modifier
    )
}
