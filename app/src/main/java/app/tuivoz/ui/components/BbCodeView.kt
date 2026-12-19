/** HTML/BBCode post body renderer using TextView + Coil image getter. */
package app.tuivoz.ui.components

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.text.Html
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.URLSpan
import android.util.Base64
import android.widget.TextView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.tuivoz.R
import app.tuivoz.TuiVozApp
import app.tuivoz.bbcode.BbCode
import app.tuivoz.core.Attachment
import app.tuivoz.core.Fmt
import app.tuivoz.core.dataSavingSafeImageSrc
import app.tuivoz.data.DownloadedImage
import app.tuivoz.settings.LocalPostScale
import app.tuivoz.settings.LocalTuiVozFontName
import app.tuivoz.settings.typefaceFor
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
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

private val LocalDataSaving = staticCompositionLocalOf { false }
private val LocalAttachmentThumbs = staticCompositionLocalOf<Map<Long, Attachment>> { emptyMap() }
private val LocalAllowImageDownload = staticCompositionLocalOf { true }

private class HtmlImageGetter(
    private val context: android.content.Context,
    private val apiBase: String,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val textView: TextView,
    private val cache: ConcurrentHashMap<String, Drawable>,
    private val dataSaving: Boolean,
    private val attachmentThumbs: Map<Long, Attachment>,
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
        if (Fmt.isDataImage(raw)) {
            return try {
                val bytes = Base64.decode(Fmt.dataImageBase64(raw), Base64.DEFAULT)
                val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                val holder = RemoteDrawable(48, 48)
                holder.setLoaded(BitmapDrawable(context.resources, bmp))
                holder.fit(maxWidth, density)
                cache[raw] = holder
                holder
            } catch (_: Exception) { null }
        }
        val resolved = dataSavingSafeImageSrc(
            apiBase,
            raw,
            TuiVozApp.graph.settings.settings.value.proxyImages,
            dataSaving,
            attachmentThumbs
        )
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
}

private class TvLinkSpan(url: String, private val color: Int) : URLSpan(url) {
    override fun updateDrawState(ds: TextPaint) {
        super.updateDrawState(ds)
        ds.color = color
        ds.linkColor = color
        ds.isUnderlineText = false
    }
}

private data class UnfurlData(
    val url: String,
    val title: String,
    val snippet: String,
    val host: String,
    val imageUrl: String,
    val faviconUrl: String
)

private data class HtmlBlock(
    val textHtml: String? = null,
    val imageUrl: String = "",
    val imageHref: String = "",
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
    val unfurl: UnfurlData? = null,
    val quoteName: String = "",
    val quoteSourceText: String = "",
    val quoteSourceHref: String = "",
    val quoteHtml: String = "",
    val isQuote: Boolean = false,
    val spoilerTitle: String = "",
    val spoilerHtml: String = "",
    val isSpoiler: Boolean = false
)

private val unfurlOpenRe = Regex("<div\\b[^>]*\\bclass\\s*=\\s*\"[^\"]*bbCodeBlock--unfurl[^\"]*\"[^>]*>", RegexOption.IGNORE_CASE)
private val anchorImgRe = Regex("<a\\b([^>]*)>\\s*<img\\b([^>]*)>\\s*</a>", RegexOption.IGNORE_CASE)
private val imgTagRe = Regex("<img\\b([^>]*)>", RegexOption.IGNORE_CASE)
private val divTagRe = Regex("(?i)<(/?)div\\b[^>]*>")
private val spoilerOpenRe = Regex("<details\\b[^>]*\\bclass\\s*=\\s*\"[^\"]*post-spoiler[^\"]*\"[^>]*>", RegexOption.IGNORE_CASE)
private val detailsTagRe = Regex("(?i)<(/?)details\\b[^>]*>")
private val summaryTagRe = Regex("(?is)<summary\\b[^>]*>([\\s\\S]*?)</summary>")

private fun indexOfTag(html: String, tag: String, start: Int): Int =
    html.indexOf(tag, start, ignoreCase = true)

private fun attrValue(tag: String, name: String): String {
    val m = Regex("(?i)\\b${Regex.escape(name)}\\s*=\\s*\"([^\"]*)\"").find(tag) ?: return ""
    return Html.fromHtml(m.groupValues[1], Html.FROM_HTML_MODE_LEGACY).toString()
}

private fun attrInt(tag: String, name: String): Int? = attrValue(tag, name).toIntOrNull()?.takeIf { it > 0 }

private data class BbImageSize(val width: Int?, val height: Int?)

private fun normalizeImgKey(src: String): String {
    val raw = src.trim()
    Fmt.attachmentIdFromUrl(raw)?.let { return "attach:$it" }
    return raw
        .replace(Regex("^https?://voz\\.vn", RegexOption.IGNORE_CASE), "")
        .replace(Regex("[?#].*$"), "")
        .trimEnd('/')
}

private fun bbcodeImageSizes(bbcode: String): Map<String, BbImageSize> {
    val sizes = HashMap<String, BbImageSize>()
    val re = Regex("\\[(IMG|ATTACH)([^\\]]*)\\]([\\s\\S]*?)\\[/\\1\\]", RegexOption.IGNORE_CASE)
    for (match in re.findAll(bbcode)) {
        val tag = match.groupValues[1].uppercase()
        val attrs = match.groupValues[2]
        val inner = match.groupValues[3].trim()
        val key = if (tag == "IMG") {
            normalizeImgKey(inner)
        } else {
            val id = inner.filter { it.isDigit() }
            if (id.isEmpty()) continue
            "attach:$id"
        }
        if (key.isEmpty()) continue
        val size = Regex("(?i)size\\s*=\\s*\"?(\\d+)\\s*x\\s*(\\d+)\"?").find(attrs)
        val widthAttr = Regex("(?i)\\bwidth\\s*=\\s*\"?(\\d+)").find(attrs)
        val heightAttr = Regex("(?i)\\bheight\\s*=\\s*\"?(\\d+)").find(attrs)
        val width = size?.groupValues?.get(1)?.toIntOrNull() ?: widthAttr?.groupValues?.get(1)?.toIntOrNull()
        val height = size?.groupValues?.get(2)?.toIntOrNull() ?: heightAttr?.groupValues?.get(1)?.toIntOrNull()
        if (width != null && width > 0 || height != null && height > 0) {
            sizes[key] = BbImageSize(width?.takeIf { it > 0 }, height?.takeIf { it > 0 })
        }
    }
    return sizes
}

private fun applyBbcodeImageSizes(html: String, bbcode: String): String {
    if (bbcode.isBlank()) return html
    val sizes = bbcodeImageSizes(bbcode)
    if (sizes.isEmpty()) return html
    return imgTagRe.replace(html) { match ->
        val tag = match.value
        val src = attrValue(tag, "src")
        val spec = sizes[normalizeImgKey(src)] ?: return@replace tag
        val extra = StringBuilder()
        if (spec.width != null && attrInt(tag, "data-bb-width") == null && attrInt(tag, "width") == null) {
            extra.append(" data-bb-width=\"${spec.width}\"")
        }
        if (spec.height != null && attrInt(tag, "data-bb-height") == null && attrInt(tag, "height") == null) {
            extra.append(" data-bb-height=\"${spec.height}\"")
        }
        if (extra.isEmpty()) return@replace tag
        val close = if (tag.endsWith("/>")) "/>" else ">"
        tag.removeSuffix(close) + extra + close
    }
}

private sealed interface SpoilerNode
private data class SpoilerText(val text: String) : SpoilerNode
private class SpoilerTag(
    val tag: String,
    val arg: String,
    val children: MutableList<SpoilerNode> = mutableListOf()
) : SpoilerNode

private val spoilerTokenRe = Regex("\\[(\\/?)([a-z*]+)([^\\]]*)\\]", RegexOption.IGNORE_CASE)
private val spoilerAtomicTags = setOf("code", "icode", "php", "html")
private val spoilerColorRe = Regex("^(?:#[0-9a-fA-F]{3,8}|rgba?\\([0-9\\s.,%]+\\)|[a-zA-Z]+)$")

private fun spoilerArgument(value: String): String {
    var v = value.trim()
    if (v.startsWith("=")) v = v.substring(1).trim()
    if (v.length >= 2 && ((v.first() == '"' && v.last() == '"') || (v.first() == '\'' && v.last() == '\''))) {
        v = v.substring(1, v.length - 1)
    }
    return v
}

private fun parseSpoilerTree(source: String): SpoilerTag {
    val root = SpoilerTag("root", "")
    val stack = mutableListOf(root)
    var last = 0
    var search = 0
    while (search < source.length) {
        val match = spoilerTokenRe.find(source, search) ?: break
        if (match.range.first > last) stack.last().children.add(SpoilerText(source.substring(last, match.range.first)))
        last = match.range.last + 1
        search = last
        val closing = match.groupValues[1].isNotEmpty()
        val tag = match.groupValues[2].lowercase()
        if (closing) {
            val index = stack.indexOfLast { it.tag == tag }
            if (index > 0) {
                while (stack.size > index) stack.removeAt(stack.lastIndex)
            } else {
                stack.last().children.add(SpoilerText(match.value))
            }
            continue
        }
        if (tag in spoilerAtomicTags) {
            val closeRe = Regex("\\[/${Regex.escape(tag)}\\]", RegexOption.IGNORE_CASE)
            val close = closeRe.find(source, last)
            if (close != null) {
                val node = SpoilerTag(tag, "", mutableListOf(SpoilerText(source.substring(last, close.range.first))))
                stack.last().children.add(node)
                last = close.range.last + 1
                search = last
                continue
            }
        }
        if (tag == "*" && stack.last().tag == "*") stack.removeAt(stack.lastIndex)
        val node = SpoilerTag(tag, spoilerArgument(match.groupValues[3]))
        stack.last().children.add(node)
        stack.add(node)
    }
    if (last < source.length) stack.last().children.add(SpoilerText(source.substring(last)))
    return root
}

private fun collectSpoilers(node: SpoilerNode, out: MutableList<SpoilerTag>) {
    if (node !is SpoilerTag) return
    if (node.tag == "spoiler") {
        out.add(node)
        return
    }
    node.children.forEach { collectSpoilers(it, out) }
}

private fun spoilerPlain(node: SpoilerNode): String = when (node) {
    is SpoilerText -> node.text
    is SpoilerTag -> node.children.joinToString("") { spoilerPlain(it) }
}

private fun htmlEscape(value: String): String = value
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("'", "&#39;")

private fun spoilerSafeUrl(value: String): String? {
    val raw = value.trim()
    if (raw.isEmpty()) return null
    return try {
        val uri = if (raw.startsWith("//")) Uri.parse("https:$raw") else Uri.parse(raw)
        val scheme = uri.scheme?.lowercase()
        if (scheme == "http" || scheme == "https") uri.toString()
        else if (scheme == null) {
            if (raw.startsWith("/")) "https://voz.vn$raw" else "https://voz.vn/$raw"
        } else null
    } catch (_: Exception) {
        null
    }
}

private fun renderSpoilerNode(node: SpoilerNode): String = when (node) {
    is SpoilerText -> htmlEscape(node.text).replace("\n", "<br />")
    is SpoilerTag -> renderSpoilerTag(node)
}

private fun renderSpoilerTag(node: SpoilerTag): String {
    val tag = node.tag
    if (tag == "spoiler") {
        val title = node.arg.ifBlank { "Spoiler" }
        return buildString {
            append("<details class=\"post-spoiler\"><summary>")
            append(htmlEscape(title))
            append("</summary>")
            node.children.forEach { append(renderSpoilerNode(it)) }
            append("</details>")
        }
    }
    if (tag == "img") {
        val url = spoilerSafeUrl(spoilerPlain(node))
        return if (url != null) "<img src=\"${htmlEscape(url)}\" alt=\"\" />" else ""
    }
    if (tag == "attach") {
        val id = spoilerPlain(node).trim()
        return if (Regex("^\\d+$").matches(id)) {
            "<img src=\"https://voz.vn/attachments/$id/\" alt=\"Ảnh đính kèm\" />"
        } else ""
    }
    if (tag == "embed") {
        val url = spoilerSafeUrl(spoilerPlain(node).trim())
        return if (url != null) "<a href=\"${htmlEscape(url)}\">${htmlEscape(url)}</a>" else ""
    }
    val mapped = when (tag) {
        "b" -> "b"
        "i" -> "i"
        "u" -> "u"
        "s" -> "s"
        "list" -> "ul"
        "*" -> "li"
        "quote" -> "blockquote"
        "code", "php", "html" -> "pre"
        "icode" -> "code"
        "url", "user" -> "a"
        else -> "span"
    }
    val attrs = StringBuilder()
    if (tag == "quote") {
        val name = node.arg.split(Regex(",\\s*(?:post|member):", RegexOption.IGNORE_CASE)).firstOrNull().orEmpty()
        attrs.append(" class=\"xfBb-quote\" data-name=\"${htmlEscape(name)}\"")
    } else if (tag == "url" || tag == "user") {
        val href = if (tag == "user" && Regex("^\\d+$").matches(node.arg)) {
            "/u/${node.arg}/"
        } else {
            spoilerSafeUrl(node.arg.ifBlank { spoilerPlain(node) })
        }
        if (href != null) attrs.append(" href=\"${htmlEscape(href)}\"")
    } else if (tag == "color" && spoilerColorRe.matches(node.arg)) {
        attrs.append(" style=\"color: ${htmlEscape(node.arg)}\"")
    } else if (tag == "size") {
        val m = Regex("^(\\d+)(px)?$").matchEntire(node.arg)
        if (m != null) {
            val rawSize = m.groupValues[1].toIntOrNull() ?: 0
            val px = if (m.groupValues[2].isNotEmpty()) rawSize else 8 + rawSize * 2
            attrs.append(" style=\"font-size: ${px.coerceIn(10, 36)}px\"")
        }
    } else if (tag == "center" || tag == "left" || tag == "right") {
        attrs.append(" style=\"display: block; text-align: $tag\"")
    }
    return buildString {
        append("<").append(mapped).append(attrs).append(">")
        node.children.forEach { append(renderSpoilerNode(it)) }
        append("</").append(mapped).append(">")
    }
}

private fun restoreSpoilersHtml(html: String, bbcode: String): String {
    if (!Regex("\\[spoiler[=\\]]", RegexOption.IGNORE_CASE).containsMatchIn(bbcode)) return html
    val tree = parseSpoilerTree(bbcode)
    val spoilers = ArrayList<SpoilerTag>()
    collectSpoilers(tree, spoilers)
    val placeholderRe = Regex("<div\\b[^>]*>([^<]*)</div>", RegexOption.IGNORE_CASE)
    val matches = placeholderRe.findAll(html).filter { m ->
        val text = Html.fromHtml(m.groupValues[1], Html.FROM_HTML_MODE_LEGACY).toString().trim()
        text.length < 200 && text.contains("spoiler", ignoreCase = true)
    }.toList()
    if (matches.size != spoilers.size) return html
    val out = StringBuilder(html.length)
    var last = 0
    matches.forEachIndexed { index, match ->
        out.append(html, last, match.range.first)
        out.append(renderSpoilerNode(spoilers[index]))
        last = match.range.last + 1
    }
    out.append(html, last, html.length)
    return out.toString()
}

private fun findDetailsRange(html: String, contentStart: Int): Pair<Int, Int>? {
    var depth = 1
    var scan = contentStart
    var closeStart = -1
    var closeEnd = -1
    while (scan < html.length && depth > 0) {
        val m = detailsTagRe.find(html, scan) ?: break
        val closing = m.groupValues[1] == "/"
        if (closing) {
            depth--
            if (depth == 0) {
                closeStart = m.range.first
                closeEnd = m.range.last + 1
            }
        } else if (!m.value.trimEnd().endsWith("/>")) {
            depth++
        }
        scan = m.range.last + 1
    }
    return if (closeStart >= 0) closeStart to closeEnd else null
}

private fun findDivElementEnd(html: String, openStart: Int, openEnd: Int): Int {
    var depth = 1
    var scan = openEnd
    while (scan < html.length) {
        val m = divTagRe.find(html, scan) ?: return -1
        val closing = m.groupValues[1] == "/"
        if (closing) {
            depth--
            if (depth == 0) return m.range.last + 1
        } else if (!m.value.trimEnd().endsWith("/>")) {
            depth++
        }
        scan = m.range.last + 1
    }
    return -1
}

private fun parseUnfurl(fragment: String, openTag: String): UnfurlData? {
    val titleMatch = Regex("(?is)<h3\\b[^>]*contentRow-header[^>]*>[\\s\\S]*?<a\\b([^>]*)>([\\s\\S]*?)</a>").find(fragment)
        ?: Regex("(?is)<a\\b([^>]*)>([\\s\\S]*?)</a>").find(fragment)
    val titleHref = titleMatch?.let { attrValue("<a ${it.groupValues[1]}>", "href") }.orEmpty()
    val title = titleMatch?.let { stripHtmlText(it.groupValues[2]) }.orEmpty()
    val url = attrValue(openTag, "data-url").ifBlank { titleHref }
    val snippet = Regex("(?is)<div\\b[^>]*class\\s*=\\s*\"[^\"]*contentRow-snippet[^\"]*\"[^>]*>([\\s\\S]*?)</div>")
        .find(fragment)?.let { stripHtmlText(it.groupValues[1]) }.orEmpty()
    val imageUrl = Regex("(?is)<img\\b[^>]*bbCodeBlockUnfurl-image[^>]*>")
        .find(fragment)?.let { attrValue(it.value, "src") }.orEmpty()
    val faviconUrl = Regex("(?is)<img\\b[^>]*bbCodeBlockUnfurl-icon[^>]*>")
        .find(fragment)?.let { attrValue(it.value, "src") }.orEmpty()
    val host = attrValue(openTag, "data-host").ifBlank {
        try { Uri.parse(url).host.orEmpty() } catch (_: Exception) { "" }
    }
    if (url.isBlank() && title.isBlank() && snippet.isBlank() && imageUrl.isBlank()) return null
    return UnfurlData(
        url = url,
        title = title,
        snippet = snippet,
        host = host,
        imageUrl = imageUrl,
        faviconUrl = faviconUrl
    )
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
    fun addContent(segment: String) {
        var pos = 0
        while (pos < segment.length) {
            val unfurlMatch = unfurlOpenRe.find(segment, pos)
            val anchorMatch = anchorImgRe.find(segment, pos)
            val imgMatch = imgTagRe.find(segment, pos)
            var kind = 0
            var start = Int.MAX_VALUE
            if (unfurlMatch != null && unfurlMatch.range.first < start) {
                kind = 1
                start = unfurlMatch.range.first
            }
            if (anchorMatch != null && anchorMatch.range.first < start) {
                kind = 2
                start = anchorMatch.range.first
            }
            if (imgMatch != null && imgMatch.range.first < start) {
                kind = 3
                start = imgMatch.range.first
            }
            if (kind == 0) {
                addText(segment.substring(pos))
                break
            }
            if (start > pos) addText(segment.substring(pos, start))
            when (kind) {
                1 -> {
                    val m = unfurlMatch!!
                    val openEnd = m.range.last + 1
                    val end = findDivElementEnd(segment, start, openEnd)
                    if (end < 0) {
                        addText(segment.substring(start))
                        break
                    }
                    val fragment = segment.substring(start, end)
                    val openTag = segment.substring(start, openEnd)
                    parseUnfurl(fragment, openTag)?.let { blocks.add(HtmlBlock(unfurl = it)) }
                    pos = end
                }
                2 -> {
                    val m = anchorMatch!!
                    val href = attrValue("<a ${m.groupValues[1]}>", "href")
                    val imgTag = "<img ${m.groupValues[2]}>"
                    val src = attrValue(imgTag, "src")
                    if (src.isNotBlank()) blocks.add(
                        HtmlBlock(
                            imageUrl = src,
                            imageHref = href,
                            imageWidth = attrInt(imgTag, "data-bb-width") ?: attrInt(imgTag, "width"),
                            imageHeight = attrInt(imgTag, "data-bb-height") ?: attrInt(imgTag, "height")
                        )
                    )
                    pos = m.range.last + 1
                }
                else -> {
                    val m = imgMatch!!
                    val imgTag = "<img ${m.groupValues[1]}>"
                    val src = attrValue(imgTag, "src")
                    if (src.isNotBlank()) blocks.add(
                        HtmlBlock(
                            imageUrl = src,
                            imageWidth = attrInt(imgTag, "data-bb-width") ?: attrInt(imgTag, "width"),
                            imageHeight = attrInt(imgTag, "data-bb-height") ?: attrInt(imgTag, "height")
                        )
                    )
                    pos = m.range.last + 1
                }
            }
        }
    }
    var pos = 0
    val html = rawHtml
    while (pos < html.length) {
        val quoteOpen = indexOfTag(html, "<blockquote", pos)
        val spoilerMatch = spoilerOpenRe.find(html, pos)
        val spoilerStart = spoilerMatch?.range?.first ?: -1
        val quoteFirst = quoteOpen >= 0 && (spoilerStart < 0 || quoteOpen < spoilerStart)
        if (!quoteFirst && spoilerStart >= 0) {
            addContent(html.substring(pos, spoilerStart))
            val openEnd = spoilerMatch!!.range.last + 1
            val range = findDetailsRange(html, openEnd)
            if (range == null) {
                addText(html.substring(spoilerStart))
                break
            }
            val inner = html.substring(openEnd, range.first)
            val summary = summaryTagRe.find(inner)
            val title = if (summary != null) stripHtmlText(summary.groupValues[1]) else "Spoiler"
            val content = if (summary != null) inner.substring(summary.range.last + 1) else inner
            blocks.add(HtmlBlock(spoilerTitle = title, spoilerHtml = content, isSpoiler = true))
            pos = range.second
            continue
        }
        if (quoteOpen < 0) {
            addContent(html.substring(pos))
            break
        }
        addContent(html.substring(pos, quoteOpen))
        val openEnd = html.indexOf('>', quoteOpen)
        if (openEnd < 0) {
            addText(html.substring(quoteOpen))
            break
        }
        val openTag = html.substring(quoteOpen, openEnd + 1)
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
            addText(html.substring(quoteOpen))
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
private fun PostImageBlock(
    rawUrl: String,
    href: String,
    widthPx: Int? = null,
    heightPx: Int? = null,
    onClick: (() -> Unit)? = null,
    showDownload: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by TuiVozApp.graph.settings.settings.collectAsState()
    val config = LocalConfiguration.current
    val apiBase = TuiVozApp.graph.api.baseUrl
    val dataSaving = LocalDataSaving.current
    val attachmentThumbs = LocalAttachmentThumbs.current
    val allowDownload = LocalAllowImageDownload.current
    var downloading by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    val maxWidthDp = remember(config.screenWidthDp, settings.imageOptimize) {
        val available = (config.screenWidthDp - 20).coerceAtLeast(120).dp
        if (settings.imageOptimize) minOf(available, 500.dp) else available
    }
    val finalSrc = remember(rawUrl, settings.proxyImages, apiBase, dataSaving, attachmentThumbs) {
        dataSavingSafeImageSrc(apiBase, rawUrl, settings.proxyImages, dataSaving, attachmentThumbs)
    }
    val isData = Fmt.isDataImage(finalSrc)
    val model by produceState<Any?>(initialValue = if (isData) null else finalSrc, finalSrc) {
        value = if (isData) {
            withContext(Dispatchers.IO) {
                runCatching {
                    ByteBuffer.wrap(Base64.decode(Fmt.dataImageBase64(finalSrc), Base64.DEFAULT))
                }.getOrNull()
            }
        } else {
            finalSrc
        }
    }
    val ready = model ?: return
    val widthDp = widthPx?.takeIf { it > 0 }?.dp
    val heightDp = heightPx?.takeIf { it > 0 }?.dp
    val sizeModifier = when {
        widthDp != null -> Modifier.width(widthDp)
        heightDp != null -> Modifier.height(heightDp)
        else -> Modifier
    }
    val baseModifier = modifier.then(sizeModifier)
    val clickModifier = when {
        onClick != null -> baseModifier.clickable { onClick() }
        href.isNotBlank() -> baseModifier.clickable { openUrl(context, href) }
        else -> baseModifier
    }
    val downloader: (() -> Unit)? = if (showDownload && allowDownload && settings.imageDownload) {
        {
            if (!downloading) {
                downloading = true
                scope.launch {
                    try {
                        val source = if (isData) rawUrl else Fmt.normalizeImageUrl(apiBase, rawUrl)
                        val ok = withContext(Dispatchers.IO) {
                            val download = if (Fmt.isDataImage(source)) {
                                val subtype = Fmt.dataImageSubtype(source)
                                val mime = if (subtype == "jpg") "image/jpeg" else "image/$subtype"
                                DownloadedImage(Base64.decode(Fmt.dataImageBase64(source), Base64.DEFAULT), mime)
                            } else {
                                TuiVozApp.graph.api.imageDownload(source)
                            }
                            val prepared = ImageDownloader.prepare(download, source)
                            ImageDownloader.save(context, prepared.bytes, prepared.mime, prepared.name)
                        }
                        if (ok) {
                            saved = true
                            toast(context, "Đã tải ảnh.")
                            delay(1600)
                            saved = false
                        } else {
                            toast(context, "Không tải được ảnh.")
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        toast(context, "Không tải được ảnh.")
                    } finally {
                        downloading = false
                    }
                }
            }
        }
    } else null
    Box(contentAlignment = Alignment.Center) {
        SubcomposeAsyncImage(
            model = ImageRequest.Builder(context).data(ready).crossfade(false).build(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = clickModifier
        ) {
            val state = painter.state
            if (state is AsyncImagePainter.State.Success) {
                val intrinsic = state.painter.intrinsicSize
                val ratio = if (intrinsic.width > 0f && intrinsic.height > 0f &&
                    intrinsic.width.isFinite() && intrinsic.height.isFinite()
                ) intrinsic.width / intrinsic.height else 1.5f
                val imageModifier = when {
                    widthDp != null -> Modifier.fillMaxWidth().aspectRatio(ratio)
                    heightDp != null -> Modifier.fillMaxHeight().aspectRatio(ratio)
                    else -> {
                        // Web CSS: natural image pixels as CSS px (dp), capped by available width.
                        val naturalWidth = intrinsic.width.coerceAtLeast(1f)
                        val targetWidth = minOf(naturalWidth, maxWidthDp.value).dp
                        Modifier.width(targetWidth).aspectRatio(ratio)
                    }
                }
                Box {
                    Image(
                        painter = state.painter,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = imageModifier.clip(RoundedCornerShape(3.dp))
                    )
                    val action = downloader
                    val large = intrinsic.width > 0f && intrinsic.height > 0f &&
                        (minOf(intrinsic.width, intrinsic.height) >= 96f || intrinsic.width * intrinsic.height >= 20_000f)
                    if (action != null && large) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(5.dp)
                                .size(26.dp)
                                .alpha(if (downloading) 0.35f else 1f)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (saved) Color(0xE6168043) else Color(0x80102138),
                                    RoundedCornerShape(4.dp)
                                )
                                .border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(4.dp))
                                .clickable(enabled = !downloading) { action() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(if (saved) R.drawable.ic_check else R.drawable.ic_download),
                                contentDescription = if (saved) "Đã tải ảnh" else "Tải ảnh",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnfurlCard(
    unfurl: UnfurlData,
    modifier: Modifier = Modifier
) {
    val tv = tvColors()
    val context = LocalContext.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(tv.quoteBg)
            .border(0.67.dp, tv.border, RoundedCornerShape(4.dp))
            .padding(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (unfurl.imageUrl.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(tv.surfaceSunken)
                ) {
                    TvImage(
                        url = unfurl.imageUrl,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
            }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                if (unfurl.title.isNotBlank()) {
                    Text(
                        text = unfurl.title,
                        color = tv.link,
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = unfurl.url.isNotBlank()) {
                                if (unfurl.url.isNotBlank()) openUrl(context, unfurl.url)
                            }
                            .padding(bottom = 4.dp)
                    )
                }
                if (unfurl.snippet.isNotBlank()) {
                    Text(
                        text = unfurl.snippet,
                        color = tv.text,
                        fontSize = 14.sp,
                        lineHeight = 19.6f.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(vertical = 3.5.dp)
                    )
                }
                if (unfurl.host.isNotBlank() || unfurl.faviconUrl.isNotBlank()) {
                    Row(
                        modifier = Modifier.padding(top = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (unfurl.faviconUrl.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(tv.surfaceSunken)
                            ) {
                                TvImage(
                                    url = unfurl.faviconUrl,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit
                                )
                            }
                            if (unfurl.host.isNotBlank()) Spacer(Modifier.width(4.dp))
                        }
                        if (unfurl.host.isNotBlank()) {
                            Text(
                                text = unfurl.host,
                                color = tv.dimmed,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun TextView.applyExactLineHeight(multiplier: Float) {
    val fm = paint.fontMetrics
    val base = fm.descent - fm.ascent
    val desired = textSize * multiplier
    setLineSpacing((desired - base).coerceAtLeast(0f), 1f)
}

@Composable
private fun HtmlTextView(
    html: String,
    fontSizeSp: Float,
    imageCache: ConcurrentHashMap<String, Drawable>,
    modifier: Modifier = Modifier,
    textColorOverride: Color? = null
) {
    val tv = tvColors()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val apiBase = TuiVozApp.graph.api.baseUrl
    val dataSaving = LocalDataSaving.current
    val attachmentThumbs = LocalAttachmentThumbs.current
    val fontName = LocalTuiVozFontName.current
    val baseTypeface = remember(context, fontName) {
        typefaceFor(context, fontName) ?: Typeface.DEFAULT
    }
    val textColor = (textColorOverride ?: tv.text).toArgb()
    val linkColor = tv.link.toArgb()
    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { ctx ->
            TextView(ctx).apply {
                setTextColor(textColor)
                textSize = fontSizeSp
                movementMethod = LinkMovementMethod.getInstance()
                setLinkTextColor(linkColor)
                setPadding(0, 0, 0, 0)
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                includeFontPadding = false
                typeface = baseTypeface
                applyExactLineHeight(1.5f)
            }
        },
        update = { view ->
            view.typeface = baseTypeface
            view.setTextColor(textColor)
            view.textSize = fontSizeSp
            view.setLinkTextColor(linkColor)
            view.applyExactLineHeight(1.5f)
            fun render() {
                val getter = HtmlImageGetter(context, apiBase, scope, view, imageCache, dataSaving, attachmentThumbs) {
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
    modifier: Modifier = Modifier,
    textColorOverride: Color? = null,
    showDownload: Boolean = true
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
            imageCache = imageCache,
            textColorOverride = textColorOverride,
            showDownload = showDownload
        )
    }
}

@Composable
private fun SpoilerBlock(
    block: HtmlBlock,
    fontSizeSp: Float,
    imageCache: ConcurrentHashMap<String, Drawable>,
    textColorOverride: Color? = null,
    indent: Boolean = false,
    showDownload: Boolean = true
) {
    val tv = tvColors()
    val postScale = LocalPostScale.current
    var open by remember(block.spoilerTitle, block.spoilerHtml) { mutableStateOf(false) }
    val title = block.spoilerTitle.ifBlank { "Spoiler" }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (indent) Modifier.padding(start = 10.dp) else Modifier)
            .padding(top = 4.dp, bottom = if (open) 8.dp else 4.dp)
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(3.dp))
                .background(tv.quoteBg)
                .border(1.dp, tv.border, RoundedCornerShape(3.dp))
                .clickable { open = !open }
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (open) "▾" else "▸",
                color = tv.link,
                fontSize = (13 * postScale).sp,
                lineHeight = (18 * postScale).sp
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = title,
                color = tv.link,
                fontSize = (13 * postScale).sp,
                lineHeight = (18 * postScale).sp
            )
        }
        if (open) {
            Spacer(Modifier.height(10.dp))
            HtmlBlocksContent(
                html = block.spoilerHtml,
                fontSizeSp = fontSizeSp,
                imageCache = imageCache,
                textColorOverride = textColorOverride,
                spoilerIndent = true,
                showDownload = showDownload
            )
        }
    }
}

@Composable
private fun HtmlBlocksContent(
    html: String,
    fontSizeSp: Float,
    imageCache: ConcurrentHashMap<String, Drawable>,
    modifier: Modifier = Modifier,
    textColorOverride: Color? = null,
    onImageClick: ((String) -> Unit)? = null,
    spoilerIndent: Boolean = false,
    showDownload: Boolean = true
) {
    val blocks = remember(html) { parseBlocks(html) }
    Column(modifier = modifier.fillMaxWidth()) {
        blocks.forEach { block ->
            val unfurl = block.unfurl
            when {
                block.isSpoiler -> SpoilerBlock(
                    block = block,
                    fontSizeSp = fontSizeSp,
                    imageCache = imageCache,
                    textColorOverride = textColorOverride,
                    indent = spoilerIndent,
                    showDownload = showDownload
                )
                unfurl != null -> UnfurlCard(unfurl = unfurl)
                block.imageUrl.isNotBlank() -> PostImageBlock(
                    rawUrl = block.imageUrl,
                    href = block.imageHref,
                    widthPx = block.imageWidth,
                    heightPx = block.imageHeight,
                    onClick = onImageClick?.let { callback -> { callback(block.imageUrl) } },
                    showDownload = showDownload
                )
                block.isQuote -> QuoteBlock(
                    block = block,
                    postScale = LocalPostScale.current,
                    imageCache = imageCache,
                    textColorOverride = textColorOverride,
                    showDownload = showDownload
                )
                block.textHtml != null -> HtmlTextView(
                    html = block.textHtml,
                    fontSizeSp = fontSizeSp,
                    imageCache = imageCache,
                    textColorOverride = textColorOverride
                )
            }
        }
    }
}

@Composable
fun BbCodeView(
    html: String?,
    bbcode: String? = null,
    modifier: Modifier = Modifier,
    baseFontSizeSp: Float = 16f,
    textColorOverride: Color? = null,
    onImageClick: ((String) -> Unit)? = null,
    dataSaving: Boolean = false,
    attachmentThumbs: Map<Long, Attachment> = emptyMap(),
    allowImageDownload: Boolean = true
) {
    val postScale = LocalPostScale.current
    val apiBase = TuiVozApp.graph.api.baseUrl
    val imageCache = remember { ConcurrentHashMap<String, Drawable>() }
    val sourceHtml = remember(html, bbcode, apiBase) {
        val raw = html?.takeIf { it.isNotBlank() } ?: BbCode.fallbackHtml(bbcode.orEmpty())
        val normalized = normalizeHtml(raw, apiBase)
        val restored = restoreSpoilersHtml(normalized, bbcode.orEmpty())
        applyBbcodeImageSizes(restored, bbcode.orEmpty())
    }
    CompositionLocalProvider(
        LocalDataSaving provides dataSaving,
        LocalAttachmentThumbs provides attachmentThumbs,
        LocalAllowImageDownload provides allowImageDownload
    ) {
        HtmlBlocksContent(
            html = sourceHtml,
            fontSizeSp = baseFontSizeSp * postScale,
            imageCache = imageCache,
            modifier = modifier,
            textColorOverride = textColorOverride,
            onImageClick = onImageClick
        )
    }
}
