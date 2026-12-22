/** HTML/BBCode post body renderer using TextView + Coil image getter. */
package app.tuivoz.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.text.Editable
import android.text.Html
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.RelativeSizeSpan
import android.text.style.URLSpan
import android.util.Base64
import android.util.LruCache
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.tuivoz.R
import app.tuivoz.TuiVozApp
import app.tuivoz.bbcode.BbCode
import app.tuivoz.bbcode.SmilieHtml
import app.tuivoz.bbcode.sigSafeColor
import app.tuivoz.bbcode.sigSafeSize
import app.tuivoz.core.Attachment
import app.tuivoz.core.Fmt
import app.tuivoz.core.Smilie
import app.tuivoz.core.dataSavingSafeImageSrc
import app.tuivoz.core.str
import app.tuivoz.settings.LocalPostScale
import app.tuivoz.settings.LocalTuiVozFontName
import app.tuivoz.settings.rememberEmbedPlayback
import app.tuivoz.settings.rememberImageDownload
import app.tuivoz.settings.rememberImageOptimize
import app.tuivoz.settings.rememberProxyImages
import app.tuivoz.settings.typefaceFor
import app.tuivoz.stickers.ImageCodec
import app.tuivoz.webview.EmbedWebView
import coil3.asDrawable
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.crossfade
import coil3.size.Dimension
import coil3.size.Size as CoilSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xml.sax.XMLReader
import java.util.ArrayDeque
import java.util.Locale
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

private class SmilieDrawable(
    private var bitmap: Bitmap?,
    private val cacheKeys: List<String>,
    logicalWidthDp: Int,
    logicalHeightDp: Int,
    density: Float
) : Drawable() {
    private var alphaValue = 255
    private var colorFilterValue: ColorFilter? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dst = Rect()
    private val targetWidth = maxOf(1, (logicalWidthDp * density).toInt())
    private val targetHeight = maxOf(1, (logicalHeightDp * density).toInt())

    init {
        setBounds(0, 0, targetWidth, targetHeight)
    }

    fun setBitmap(value: Bitmap?) {
        bitmap = value
        invalidateSelf()
    }

    private fun resolveBitmap(): Bitmap? {
        val current = bitmap
        if (current != null && !current.isRecycled) return current
        for (key in cacheKeys) {
            val cached = SmilieCache.cached(key)
            if (cached != null) {
                bitmap = cached
                return cached
            }
        }
        return null
    }

    override fun draw(canvas: Canvas) {
        val b = resolveBitmap() ?: return
        dst.set(bounds)
        paint.alpha = alphaValue
        paint.colorFilter = colorFilterValue
        canvas.drawBitmap(b, null, dst, paint)
    }

    override fun setAlpha(alpha: Int) { alphaValue = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { colorFilterValue = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth(): Int = targetWidth
    override fun getIntrinsicHeight(): Int = targetHeight
}

private val smilieImgTagRe = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
private val smilieSrcAttrRe = Regex("(?i)\\bsrc\\s*=\\s*\"([^\"]*)\"")

private fun stripSmilieSizeMarker(html: String): String {
    if (!html.contains("#tv=")) return html
    return smilieImgTagRe.replace(html) { match ->
        val tag = match.value
        if (!isSmilieImg(tag)) {
            tag
        } else {
            smilieSrcAttrRe.replace(tag) { src ->
                val value = src.groupValues[1]
                if (value.contains("#tv=")) "src=\"${value.substringBefore("#tv=")}\"" else src.value
            }
        }
    }
}

private val LocalDataSaving = staticCompositionLocalOf { false }
private val LocalAttachmentThumbs = staticCompositionLocalOf<Map<Long, Attachment>> { emptyMap() }
private val LocalAllowImageDownload = staticCompositionLocalOf { true }
private const val MAX_HTML_IMAGE_CACHE = 96

private fun cacheHtmlImage(
    cache: ConcurrentHashMap<String, Drawable>,
    key: String,
    drawable: Drawable
) {
    if (cache.size >= MAX_HTML_IMAGE_CACHE) cache.clear()
    cache[key] = drawable
}

private fun collectImageBlocks(blocks: List<HtmlBlock>, out: MutableList<HtmlBlock>) {
    for (block in blocks) {
        if (block.imageUrl.isNotBlank()) out.add(block)
        if (block.isQuote && block.quoteHtml.isNotBlank()) collectImageBlocks(parseBlocks(block.quoteHtml), out)
        if (block.isSpoiler && block.spoilerHtml.isNotBlank()) collectImageBlocks(parseBlocks(block.spoilerHtml), out)
    }
}

private fun galleryItemsFromBlocks(
    blocks: List<HtmlBlock>,
    attachmentThumbs: Map<Long, Attachment>
): List<GalleryItem> {
    val images = ArrayList<HtmlBlock>()
    collectImageBlocks(blocks, images)
    return images.map { block ->
        val id = Fmt.attachmentIdFromUrl(block.imageUrl) ?: 0L
        val att = attachmentThumbs[id]
        GalleryItem(
            url = block.imageUrl,
            filename = att?.filename.orEmpty(),
            attachmentId = id,
            width = block.imageWidth ?: att?.width ?: 0,
            height = block.imageHeight ?: att?.height ?: 0
        )
    }
}

internal fun galleryItemsFromHtml(
    html: String,
    attachmentThumbs: Map<Long, Attachment> = emptyMap()
): List<GalleryItem> = galleryItemsFromBlocks(parseBlocks(html), attachmentThumbs)

/** Prepares post HTML once so callers can share it with [BbCodeView]. */
internal fun preparePostHtml(html: String?, bbcode: String?, apiBase: String): String {
    val raw = html?.takeIf { it.isNotBlank() } ?: BbCode.fallbackHtml(bbcode.orEmpty())
    val normalized = normalizeHtml(raw, apiBase)
    val restored = restoreSpoilersHtml(normalized, bbcode.orEmpty())
    val withQuoteLinks = restoreQuoteLinksHtml(restored, bbcode.orEmpty())
    return applyBbcodeImageSizes(withQuoteLinks, bbcode.orEmpty())
}

private data class QuoteLinkMeta(val name: String, val postId: Long)

/**
 * Mirrors TuiVoz web `restoreQuoteLinks`: XenForo's `message_parsed` drops the
 * `post:` target from `[QUOTE="name, post: id"]`, so rebuild the source link
 * from the raw BBCode and prepend it to the matching blockquote.
 */
private fun restoreQuoteLinksHtml(html: String, bbcode: String): String {
    if (bbcode.isBlank() || html.isBlank()) return html
    if (!bbcode.contains("[quote", ignoreCase = true)) return html
    if (!html.contains("xfBb-quote", ignoreCase = true)) return html

    val source = quoteCodeBlockRe.replace(bbcode, "")
    val metas = quoteBbcodeRe.findAll(source).map { match ->
        val raw = match.groupValues[1].trim().trim('"', '\'')
        val postId = quotePostIdRe.find(raw)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
        val name = raw.split(quoteAuthorSplitRe).firstOrNull().orEmpty().trim()
        QuoteLinkMeta(name, postId)
    }.toList()
    if (metas.none { it.postId > 0L }) return html

    val out = StringBuilder(html.length + 128)
    var last = 0
    var quoteIndex = 0
    var changed = false
    for (match in blockquoteOpenRe.findAll(html)) {
        val openTag = match.value
        if (!attrValue(openTag, "class").contains("xfBb-quote", ignoreCase = true)) continue
        if (quoteIndex >= metas.size) break
        val meta = metas[quoteIndex++]
        val dataName = attrValue(openTag, "data-name")
        if (meta.postId <= 0L || meta.name != dataName) continue
        val insertAt = match.range.last + 1
        if (hasQuoteSourceLink(html, insertAt)) continue
        out.append(html, last, insertAt)
        out.append("<a class=\"quote-source\" href=\"/p/")
            .append(meta.postId)
            .append("/\">")
            .append(htmlEscape(meta.name))
            .append(" đã viết: ↑</a>")
        last = insertAt
        changed = true
    }
    if (!changed) return html
    out.append(html, last, html.length)
    return out.toString()
}

private fun hasQuoteSourceLink(html: String, start: Int): Boolean {
    var i = start
    while (i < html.length && html[i].isWhitespace()) i++
    if (!html.startsWith("<a", i, ignoreCase = true)) return false
    val end = html.indexOf('>', i)
    if (end < 0) return false
    val attrs = html.substring(i + 2, end)
    return attrs.contains("quote-source", ignoreCase = true)
}

private class HtmlImageGetter(
    rawContext: android.content.Context,
    private val apiBase: String,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val textView: TextView,
    private val cache: ConcurrentHashMap<String, Drawable>,
    private val dataSaving: Boolean,
    private val attachmentThumbs: Map<Long, Attachment>,
    private val inFlight: ConcurrentHashMap<String, RemoteDrawable>
) : Html.ImageGetter {
    private val context = rawContext.applicationContext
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
                if (raw.length > 8 * 1024 * 1024) return null
            return try {
                val bytes = Base64.decode(Fmt.dataImageBase64(raw), Base64.DEFAULT)
                val bmp = ImageCodec.decodeScaled(bytes, 1280) ?: return null
                val holder = RemoteDrawable(48, 48)
                holder.setLoaded(BitmapDrawable(context.resources, bmp))
                holder.fit(maxWidth, density)
                cacheHtmlImage(cache, raw, holder)
                holder
            } catch (_: Exception) { null }
        }
        val proxy = TuiVozApp.graph.settings.settings.value.proxyImages
        val smilieSize = smilieSizeSuffixRe.find(raw)
        val cleanSmilie = raw.substringBefore("#tv=").trim()
        val knownSmilieSize = SmilieCache.logicalSize(cleanSmilie)
        if (smilieSize != null || knownSmilieSize != null) {
            return smilieDrawable(raw, smilieSize, knownSmilieSize)
        }
        val resolved = dataSavingSafeImageSrc(
            apiBase,
            raw,
            proxy,
            dataSaving,
            attachmentThumbs
        )
        val candidate = RemoteDrawable(48, 48)
        candidate.fit(maxWidth, density)
        val placeholder = inFlight.putIfAbsent(raw, candidate) ?: candidate
        cacheHtmlImage(cache, raw, placeholder)
        if (placeholder !== candidate) return placeholder
        val appContext = context
        scope.launch(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(appContext)
                    .data(resolved)
                    .crossfade(false)
                    .size(CoilSize(maxWidth, Dimension.Undefined))
                    .build()
                val result = appContext.imageLoader.execute(request)
                val drawable = (result as? SuccessResult)?.image?.asDrawable(appContext.resources)
                if (drawable != null) {
                    val copy = drawable.constantState?.newDrawable() ?: drawable
                    withContext(Dispatchers.Main) {
                        if (!textView.isAttachedToWindow) return@withContext
                        placeholder.setLoaded(copy)
                        placeholder.fit(maxImageWidth(), density)
                        inFlight.remove(raw, placeholder)
                        val current = textView.text
                        if (current != null) {
                            textView.setText(SpannableStringBuilder(current), TextView.BufferType.SPANNABLE)
                        }
                        textView.requestLayout()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep transparent placeholder.
            } finally {
                inFlight.remove(raw, placeholder)
            }
        }
        return placeholder
    }

    private fun smilieDrawable(
        raw: String,
        marker: MatchResult?,
        knownSize: Pair<Int, Int>?
    ): Drawable {
        val logicalWidth = marker?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 }
            ?: knownSize?.first ?: 24
        val logicalHeight = marker?.groupValues?.getOrNull(2)?.toIntOrNull()?.takeIf { it > 0 }
            ?: knownSize?.second ?: 24
        val cleanUrl = raw.substringBefore("#tv=").trim()
        val targetUrl = SmilieCache.sharpUrl(cleanUrl)
        val cachedBitmap = SmilieCache.cached(targetUrl) ?: SmilieCache.cached(cleanUrl)
        val holder = SmilieDrawable(
            cachedBitmap,
            listOf(targetUrl, cleanUrl),
            logicalWidth,
            logicalHeight,
            density
        )
        cacheHtmlImage(cache, raw, holder)
        if (cachedBitmap != null) return holder
        val fallbackUrl = if (targetUrl != cleanUrl) cleanUrl else SmilieCache.fallbackFor(targetUrl)
        val proxy = TuiVozApp.graph.settings.settings.value.proxyImages
        scope.launch(Dispatchers.IO) {
            val bitmap = SmilieCache.load(context, apiBase, targetUrl, fallbackUrl, proxy)
            if (bitmap != null) {
                withContext(Dispatchers.Main) {
                    holder.setBitmap(bitmap)
                    textView.invalidate()
                }
            }
        }
        return holder
    }
}

private class TvLinkSpan(
    private val targetUrl: String,
    private val color: Int,
    private val onClick: ((String) -> Unit)? = null
) : URLSpan(targetUrl) {
    override fun updateDrawState(ds: TextPaint) {
        super.updateDrawState(ds)
        ds.color = color
        ds.linkColor = color
        ds.isUnderlineText = false
    }

    override fun onClick(widget: android.view.View) {
        val handler = onClick
        if (handler != null) handler(targetUrl) else super.onClick(widget)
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

private data class MediaEmbed(
    val site: String = "",
    val key: String = "",
    val src: String = "",
    val href: String = "",
    val label: String = "",
    val ratio: Float? = null,
    val fixedHeightDp: Int? = null,
    val maxWidthDp: Int = 560,
    val videoSite: Boolean = false,
    val oembed: Boolean = false,
    val resolveDouyin: Boolean = false
)

private data class HtmlBlock(
    val textHtml: String? = null,
    val imageUrl: String = "",
    val imageHref: String = "",
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
    val unfurl: UnfurlData? = null,
    val embed: MediaEmbed? = null,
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
private val mediaDivOpenRe = Regex("<div\\b[^>]*(?:bbMediaWrapper|data-media-site-id\\s*=)[^>]*>", RegexOption.IGNORE_CASE)
private val iframeOpenRe = Regex("<iframe\\b[^>]*>", RegexOption.IGNORE_CASE)
private val iframeCloseRe = Regex("</iframe\\s*>", RegexOption.IGNORE_CASE)
private val fbVideoOpenRe = Regex("<div\\b[^>]*\\bclass\\s*=\\s*\"[^\"]*fb-video[^\"]*\"[^>]*>", RegexOption.IGNORE_CASE)
private val anchorAllRe = Regex("<a\\b([^>]*)>([\\s\\S]*?)</a>", RegexOption.IGNORE_CASE)
private val anchorImgRe = Regex("<a\\b([^>]*)>\\s*<img\\b([^>]*)>\\s*</a>", RegexOption.IGNORE_CASE)
private val imgTagRe = Regex("<img\\b([^>]*)>", RegexOption.IGNORE_CASE)
private val smilieImgRe = Regex("(?i)\\bclass\\s*=\\s*\"[^\"]*\\bsmilie\\b[^\"]*\"|\\bdata-smilie\\b")
private val smilieSizeSuffixRe = Regex("#tv=(\\d+)x(\\d+)$")
private val divTagRe = Regex("(?i)<(/?)div\\b[^>]*>")
private val spoilerOpenRe = Regex("<details\\b[^>]*\\bclass\\s*=\\s*\"[^\"]*post-spoiler[^\"]*\"[^>]*>", RegexOption.IGNORE_CASE)
private val detailsTagRe = Regex("(?i)<(/?)details\\b[^>]*>")
private val summaryTagRe = Regex("(?is)<summary\\b[^>]*>([\\s\\S]*?)</summary>")
private val tagScanRe2 = Regex("<[^>]+>")
private val whitespaceRe = Regex("\\s+")
private val imgVozPrefixRe = Regex("^https?://voz\\.vn", RegexOption.IGNORE_CASE)
private val urlFragmentRe = Regex("[?#].*$")
private val bbImgAttachRe = Regex("\\[(IMG|ATTACH)([^\\]]*)\\]([\\s\\S]*?)\\[/\\1\\]", RegexOption.IGNORE_CASE)
private val bbImgSizeRe = Regex("(?i)size\\s*=\\s*\"?(\\d+)\\s*x\\s*(\\d+)\"?")
private val bbImgWidthRe = Regex("(?i)\\bwidth\\s*=\\s*\"?(\\d+)")
private val bbImgHeightRe = Regex("(?i)\\bheight\\s*=\\s*\"?(\\d+)")
private val digitsOnlyRe = Regex("^\\d+$")
private val quoteAuthorSplitRe = Regex(",\\s*(?:post|member):", RegexOption.IGNORE_CASE)
private val usernameSafeRe = Regex("^[A-Za-z0-9._-]+$")
private val spoilerTagCheckRe = Regex("\\[spoiler[=\\]]", RegexOption.IGNORE_CASE)
private val spoilerPlaceholderRe = Regex("<div\\b[^>]*>([^<]*)</div>", RegexOption.IGNORE_CASE)
private val unfurlTitleH3Re = Regex("(?is)<h3\\b[^>]*contentRow-header[^>]*>[\\s\\S]*?<a\\b([^>]*)>([\\s\\S]*?)</a>")
private val unfurlAnchorRe = Regex("(?is)<a\\b([^>]*)>([\\s\\S]*?)</a>")
private val unfurlSnippetRe = Regex("(?is)<div\\b[^>]*class\\s*=\\s*\"[^\"]*contentRow-snippet[^\"]*\"[^>]*>([\\s\\S]*?)</div>")
private val unfurlImageRe = Regex("(?is)<img\\b[^>]*bbCodeBlockUnfurl-image[^>]*>")
private val unfurlIconRe = Regex("(?is)<img\\b[^>]*bbCodeBlockUnfurl-icon[^>]*>")
private val leadingBrRe = Regex("^(?:<br\\s*/?>\\s*)+", RegexOption.IGNORE_CASE)
private val trailingBrRe = Regex("(?:\\s*<br\\s*/?>)+$", RegexOption.IGNORE_CASE)
private val frameYoutubePathRe = Regex("^/embed/[\\w-]+/?$")
private val frameVimeoPathRe = Regex("^/video/\\d+/?$")
private val frameDailymotionPathRe = Regex("^/embed/video/[\\w-]+/?$")
private val frameFacebookPathRe = Regex("^/plugins/(?:video|post)\\.php$")
private val frameSpotifyPathRe = Regex("^/embed/(?:track|album|playlist|episode|show)/[\\w-]+/?$")
private val frameTiktokPathRe = Regex("^/(?:player/v1|embed/v2)/\\d+/?$")
private val frameDouyinPathRe = Regex("^/player/video/?$")
private val frameTwitterPathRe = Regex("^/embed/Tweet\\.html$")
private val frameImgurPathRe = Regex("^/[\\w-]+/embed/?$")
private val frameRedditPathRe = Regex("^/r/[\\w]+/comments/[a-z0-9]+(?:/[\\w-]*)?/?$", RegexOption.IGNORE_CASE)
private val keyYoutubeRe = Regex("^[\\w-]{11}$")
private val keyVimeoRe = Regex("^\\d+$")
private val keyDailymotionRe = Regex("^[\\w-]+$")
private val keyHttpRe = Regex("^https?://", RegexOption.IGNORE_CASE)
private val keyLongIdRe = Regex("^\\d{6,25}$")
private val keyRedditRe = Regex("^\\w+/comments/[a-z0-9]+(?:/[\\w-]*)?/?$", RegexOption.IGNORE_CASE)
private val keyImgurRe = Regex("^[\\w-]{5,12}$")
private val keyFlickrRe = Regex("^[\\w-]{3,32}$")
private val facebookDataHrefRe = Regex("(?i)\\bdata-href\\s*=\\s*\"([^\"]+)\"")
private val facebookHostRe = Regex("^https://(?:www\\.|m\\.)?facebook\\.com/", RegexOption.IGNORE_CASE)
private val douyinVideoPathRe = Regex("/(?:share/)?video/(\\d{6,25})(?:[/?#]|$)")
private val douyinShortPathRe = Regex("^/[\\w-]{4,32}/?$")
private val hrefProtocolRelativeRe = Regex("(?i)href=\"//([^\"]+)\"")
private val hrefRootRelativeRe = Regex("(?i)href=\"/(?!/)([^\"]*)\"")
private val anchorOpenSpaceRe = Regex("(<a\\b[^>]*>)\\s+")
private val anchorCloseSpaceRe = Regex("\\s+(</a>)")
private val blockOpenSpaceRe = Regex(">\\s+<(?=/?(?:div|p|br|blockquote|table|tbody|tr|td|ul|ol|li|h[1-6])\\b)", RegexOption.IGNORE_CASE)
private val blockTagSpaceRe = Regex("(<(?:div|p|blockquote|table|tbody|tr|td|ul|ol|li|h[1-6])\\b[^>]*>)\\s+", RegexOption.IGNORE_CASE)
private val quoteCodeBlockRe = Regex("\\[(code|php|html)(?:=[^\\]]*)?\\][\\s\\S]*?\\[/\\1\\]", RegexOption.IGNORE_CASE)
private val quoteBbcodeRe = Regex("\\[quote(?:=([^\\]]*))?\\]", RegexOption.IGNORE_CASE)
private val quotePostIdRe = Regex(",\\s*post:\\s*(\\d+)", RegexOption.IGNORE_CASE)
private val blockquoteOpenRe = Regex("<blockquote\\b[^>]*>", RegexOption.IGNORE_CASE)
private val quoteSourceRe = Regex("^\\s*<a\\b([^>]*)>([\\s\\S]*?)</a>\\s*", RegexOption.IGNORE_CASE)
private val flickrHostRe = Regex("^(?:live\\.staticflickr\\.com|staticflickr\\.com|farm(?:[1-6]|[89])\\.staticflickr\\.com)$")
private val attrReCache = ConcurrentHashMap<String, Regex>()
private fun attrRegex(name: String): Regex =
    attrReCache.getOrPut(name) { Regex("(?i)\\b${Regex.escape(name)}\\s*=\\s*\"([^\"]*)\"") }
private val tagOpenCache = ConcurrentHashMap<String, Regex>()
private fun tagCloseRegex(tag: String): Regex =
    tagOpenCache.getOrPut(tag) { Regex("\\[/${Regex.escape(tag)}\\]", RegexOption.IGNORE_CASE) }

private fun indexOfTag(html: String, tag: String, start: Int): Int =
    html.indexOf(tag, start, ignoreCase = true)

private fun isSmilieImg(tag: String): Boolean = smilieImgRe.containsMatchIn(tag)

private fun attrValue(tag: String, name: String): String {
    val m = attrRegex(name).find(tag) ?: return ""
    return Html.fromHtml(m.groupValues[1], Html.FROM_HTML_MODE_LEGACY).toString()
}

private fun attrInt(tag: String, name: String): Int? = attrValue(tag, name).toIntOrNull()?.takeIf { it > 0 }

private data class BbImageSize(val width: Int?, val height: Int?)

private fun normalizeImgKey(src: String): String {
    val raw = src.trim()
    Fmt.attachmentIdFromUrl(raw)?.let { return "attach:$it" }
    return raw
        .replace(imgVozPrefixRe, "")
        .replace(urlFragmentRe, "")
        .trimEnd('/')
}

private fun bbcodeImageSizes(bbcode: String): Map<String, BbImageSize> {
    val sizes = HashMap<String, BbImageSize>()
    for (match in bbImgAttachRe.findAll(bbcode)) {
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
        val size = bbImgSizeRe.find(attrs)
        val widthAttr = bbImgWidthRe.find(attrs)
        val heightAttr = bbImgHeightRe.find(attrs)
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
private val spoilerAtomicTags = setOf("code", "icode", "php", "html", "plain")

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
            val closeRe = tagCloseRegex(tag)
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
        return if (digitsOnlyRe.matches(id)) {
            "<img src=\"https://voz.vn/attachments/$id/\" alt=\"Ảnh đính kèm\" />"
        } else ""
    }
    if (tag == "media") {
        val site = node.arg.trim().lowercase()
        val key = spoilerPlain(node).trim()
        if (site.isNotBlank() && key.isNotBlank()) {
            return "<div data-media-site-id=\"${htmlEscape(site)}\" data-media-key=\"${htmlEscape(key)}\"></div>"
        }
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
        "list" -> if (node.arg.trim() == "1") "ol" else "ul"
        "*" -> "li"
        "quote" -> "blockquote"
        "code", "php", "html" -> "pre"
        "icode", "plain" -> "code"
        "url", "user" -> "a"
        "center", "left", "right", "justify" -> "div"
        "heading" -> "h" + (node.arg.trim().toIntOrNull()?.plus(1) ?: 3).coerceIn(1, 6)
        "h1", "h2", "h3", "h4", "h5", "h6" -> tag
        else -> "span"
    }
    val attrs = StringBuilder()
    if (tag == "quote") {
        val name = node.arg.split(quoteAuthorSplitRe).firstOrNull().orEmpty()
        attrs.append(" class=\"xfBb-quote\" data-name=\"${htmlEscape(name)}\"")
    } else if (tag == "user") {
        val id = node.arg.trim()
        val href = if (usernameSafeRe.matches(id)) "https://voz.vn/u/$id/" else null
        if (href != null) attrs.append(" href=\"${htmlEscape(href)}\"")
    } else if (tag == "url") {
        val href = spoilerSafeUrl(node.arg.ifBlank { spoilerPlain(node) })
        if (href != null) attrs.append(" href=\"${htmlEscape(href)}\"")
    } else if (tag == "color") {
        val color = sigSafeColor(node.arg)
        if (color != null) attrs.append(" style=\"color: ${htmlEscape(color)}\"")
    } else if (tag == "size") {
        val size = sigSafeSize(node.arg)
        if (size != null) attrs.append(" style=\"font-size: $size\"")
    } else if (tag == "center" || tag == "left" || tag == "right" || tag == "justify") {
        val align = when (tag) {
            "left" -> "start"
            "right" -> "end"
            "center" -> "center"
            else -> "start"
        }
        attrs.append(" style=\"text-align: $align\"")
    }
    return buildString {
        append("<").append(mapped).append(attrs).append(">")
        node.children.forEach { append(renderSpoilerNode(it)) }
        append("</").append(mapped).append(">")
    }
}

private fun restoreSpoilersHtml(html: String, bbcode: String): String {
    if (!spoilerTagCheckRe.containsMatchIn(bbcode)) return html
    val tree = parseSpoilerTree(bbcode)
    val spoilers = ArrayList<SpoilerTag>()
    collectSpoilers(tree, spoilers)
    val matches = spoilerPlaceholderRe.findAll(html).filter { m ->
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
    val titleMatch = unfurlTitleH3Re.find(fragment)
        ?: unfurlAnchorRe.find(fragment)
    val titleHref = titleMatch?.let { attrValue("<a ${it.groupValues[1]}>", "href") }.orEmpty()
    val title = titleMatch?.let { stripHtmlText(it.groupValues[2]) }.orEmpty()
    val url = attrValue(openTag, "data-url").ifBlank { titleHref }
    val snippet = unfurlSnippetRe
        .find(fragment)?.let { stripHtmlText(it.groupValues[1]) }.orEmpty()
    val imageUrl = unfurlImageRe
        .find(fragment)?.let { attrValue(it.value, "src") }.orEmpty()
    val faviconUrl = unfurlIconRe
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
        Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString().replace(whitespaceRe, " ").trim()
    } catch (_: Exception) {
        html.replace(tagScanRe2, " ").replace(whitespaceRe, " ").trim()
    }

private fun cleanSegment(html: String): String {
    var s = html.trim()
    s = s.replace(leadingBrRe, "")
    s = s.replace(trailingBrRe, "")
    return s.trim()
}

private fun safeFrameSrc(raw: String): String? {
    val value = raw.trim()
    if (value.isEmpty()) return null
    val uri = try { Uri.parse(value) } catch (_: Exception) { return null }
    if (uri.scheme?.lowercase() != "https") return null
    if (uri.userInfo != null || (uri.port > 0 && uri.port != 443)) return null
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path.orEmpty()
    val allowed = when (host) {
        "youtube.com", "www.youtube.com", "www.youtube-nocookie.com" ->
            frameYoutubePathRe.matches(path)
        "player.vimeo.com" -> frameVimeoPathRe.matches(path)
        "www.dailymotion.com" -> frameDailymotionPathRe.matches(path)
        "www.facebook.com" -> frameFacebookPathRe.matches(path)
        "open.spotify.com" -> frameSpotifyPathRe.matches(path)
        "w.soundcloud.com" -> path == "/player" || path == "/player/"
        "www.tiktok.com" -> frameTiktokPathRe.matches(path)
        "open.douyin.com" -> frameDouyinPathRe.matches(path)
        "platform.twitter.com" -> frameTwitterPathRe.matches(path)
        "imgur.com" -> frameImgurPathRe.matches(path)
        "www.redditmedia.com", "embed.reddit.com" ->
            frameRedditPathRe.matches(path)
        else -> false
    }
    return if (allowed) value else null
}

private fun mediaSiteLabel(site: String): String = when (site.lowercase()) {
    "twitter", "x" -> "X"
    "youtube" -> "YouTube"
    "vimeo" -> "Vimeo"
    "tiktok" -> "TikTok"
    "facebook" -> "Facebook"
    "dailymotion" -> "Dailymotion"
    "spotify" -> "Spotify"
    "soundcloud" -> "SoundCloud"
    "douyin" -> "Douyin"
    "imgur" -> "Imgur"
    "reddit" -> "Reddit"
    "flickr" -> "Flickr"
    else -> site.replaceFirstChar { it.uppercase() }
}

private fun buildMediaEmbed(siteRaw: String, keyRaw: String, iframeSrcRaw: String?): MediaEmbed? {
    val site = siteRaw.trim().lowercase()
    val key = keyRaw.trim()
    val iframe = iframeSrcRaw?.let { safeFrameSrc(it) }
    if (site.isEmpty()) {
        if (iframe == null) return null
        val host = Uri.parse(iframe).host.orEmpty()
        val label = host.removePrefix("www.")
        return MediaEmbed(
            src = iframe,
            href = iframe,
            label = label,
            ratio = 16f / 9f,
            maxWidthDp = 560
        )
    }
    val videoSite = site in setOf("youtube", "vimeo", "tiktok", "facebook", "twitter")
    val siteLabel = mediaSiteLabel(site)
    when (site) {
        "youtube" -> {
            val id = if (keyYoutubeRe.matches(key)) key else null
            val src = iframe ?: id?.let { "https://www.youtube.com/embed/$it" } ?: return null
            val href = id?.let { "https://www.youtube.com/watch?v=$it" } ?: src
            return MediaEmbed(site, id ?: key, src, href, siteLabel, 16f / 9f, null, 560, true)
        }
        "vimeo" -> {
            val id = key.takeIf { keyVimeoRe.matches(it) }
            val src = iframe ?: id?.let { "https://player.vimeo.com/video/$it" } ?: return null
            val href = id?.let { "https://vimeo.com/$it" } ?: src
            return MediaEmbed(site, id ?: key, src, href, siteLabel, 16f / 9f, null, 560, true)
        }
        "dailymotion" -> {
            val src = iframe ?: key.takeIf { keyDailymotionRe.matches(it) }
                ?.let { "https://www.dailymotion.com/embed/video/$it" } ?: return null
            val href = key.takeIf { it.isNotBlank() }?.let { "https://www.dailymotion.com/video/$it" } ?: src
            return MediaEmbed(site, key, src, href, siteLabel, 16f / 9f, null, 560, false)
        }
        "facebook" -> {
            val src = iframe ?: return null
            val href = if (keyHttpRe.containsMatchIn(key)) key else src
            return MediaEmbed(site, key, src, href, siteLabel, 16f / 9f, null, 560, true)
        }
        "spotify" -> {
            val src = iframe ?: return null
            return MediaEmbed(site, key, src, src, siteLabel, 16f / 9f, null, 560, false)
        }
        "soundcloud" -> {
            val src = iframe ?: return null
            return MediaEmbed(site, key, src, src, siteLabel, 16f / 9f, null, 560, false)
        }
        "tiktok" -> {
            val id = key.takeIf { keyLongIdRe.matches(it) }
            val src = iframe ?: id?.let { "https://www.tiktok.com/player/v1/$it" } ?: return null
            val href = id?.let { "https://www.tiktok.com/@_/video/$it" } ?: src
            return MediaEmbed(site, id ?: key, src, href, siteLabel, 9f / 16f, null, 325, true)
        }
        "douyin" -> {
            val id = key.takeIf { keyLongIdRe.matches(it) }
            val src = iframe ?: id?.let { "https://open.douyin.com/player/video?vid=$it&autoplay=0" } ?: return null
            val href = id?.let { "https://www.douyin.com/video/$it" } ?: src
            return MediaEmbed(site, id ?: key, src, href, siteLabel, 325f / 735f, null, 325, true)
        }
        "twitter", "x" -> {
            val id = key.takeIf { keyVimeoRe.matches(it) }
            val src = iframe ?: id?.let { "https://platform.twitter.com/embed/Tweet.html?id=$it&dnt=true" } ?: return null
            val href = id?.let { "https://x.com/i/status/$it" } ?: src
            return MediaEmbed(site, id ?: key, src, href, siteLabel, null, 650, 550, site == "twitter")
        }
        "reddit" -> {
            val path = key.takeIf { keyRedditRe.matches(it) }
            val src = iframe ?: path?.let {
                "https://www.redditmedia.com/r/$it?ref_source=embed&ref=share&embed=true"
            } ?: return null
            val href = path?.let { "https://www.reddit.com/r/$it" } ?: src
            return MediaEmbed(site, path ?: key, src, href, siteLabel, null, 650, 550, false)
        }
        "imgur" -> {
            val id = key.takeIf { keyImgurRe.matches(it) }
            val src = iframe ?: id?.let { "https://imgur.com/$it/embed" } ?: return null
            val href = id?.let { "https://imgur.com/$it" } ?: src
            return MediaEmbed(site, id ?: key, src, href, siteLabel, null, 500, 560, false)
        }
        "flickr" -> {
            if (!keyFlickrRe.matches(key)) return null
            if (iframe != null) return MediaEmbed(site, key, iframe, "https://flic.kr/p/$key", siteLabel)
            return MediaEmbed(site, key, "", "https://flic.kr/p/$key", siteLabel, oembed = true)
        }
    }
    if (iframe != null) {
        val host = Uri.parse(iframe).host.orEmpty().removePrefix("www.")
        return MediaEmbed(site, key, iframe, iframe, if (site == "") host else siteLabel, 16f / 9f, null, 560, videoSite)
    }
    return null
}

private fun parseMediaDiv(fragment: String, openTag: String): MediaEmbed? {
    val site = attrValue(openTag, "data-media-site-id").lowercase()
    val key = attrValue(openTag, "data-media-key").ifBlank { attrValue(openTag, "data-id") }
    val iframeMatch = iframeOpenRe.find(fragment)
    val iframeSrc = iframeMatch?.let { attrValue(it.value, "src") }
    if (site == "facebook" && iframeSrc == null) {
        parseFacebookDiv(fragment, openTag)?.let { return it }
    }
    buildMediaEmbed(site, key, iframeSrc)?.let { return it }
    val fallbackHref = mediaFallbackHref(site, key)
    if (fallbackHref.isBlank()) return null
    return MediaEmbed(
        site = site,
        key = key,
        href = fallbackHref,
        label = mediaSiteLabel(site.ifBlank { Uri.parse(fallbackHref).host.orEmpty().removePrefix("www.") })
    )
}

private fun mediaFallbackHref(siteRaw: String, keyRaw: String): String {
    val site = siteRaw.trim().lowercase()
    val key = keyRaw.trim()
    if (key.isBlank()) return ""
    if (keyHttpRe.containsMatchIn(key)) return key
    return when (site) {
        "youtube" -> key.takeIf { keyYoutubeRe.matches(it) }?.let { "https://www.youtube.com/watch?v=$it" }
        "vimeo" -> key.takeIf { keyVimeoRe.matches(it) }?.let { "https://vimeo.com/$it" }
        "twitter", "x" -> key.takeIf { keyVimeoRe.matches(it) }?.let { "https://x.com/i/status/$it" }
        "tiktok" -> key.takeIf { keyLongIdRe.matches(it) }?.let { "https://www.tiktok.com/@_/video/$it" }
        "douyin" -> key.takeIf { keyLongIdRe.matches(it) }?.let { "https://www.douyin.com/video/$it" }
        "facebook" -> key.takeIf { keyVimeoRe.matches(it) }?.let { "https://www.facebook.com/watch/?v=$it" }
        "dailymotion" -> key.takeIf { keyDailymotionRe.matches(it) }?.let { "https://www.dailymotion.com/video/$it" }
        "reddit" -> key.takeIf { keyRedditRe.matches(it) }
            ?.let { "https://www.reddit.com/r/$it" }
        "imgur" -> key.takeIf { keyImgurRe.matches(it) }?.let { "https://imgur.com/$it" }
        "flickr" -> key.takeIf { keyFlickrRe.matches(it) }?.let { "https://flic.kr/p/$it" }
        else -> ""
    }.orEmpty()
}

private fun parseFacebookDiv(fragment: String, openTag: String): MediaEmbed? {
    val href = attrValue(openTag, "data-href").trim()
        .ifBlank { facebookDataHrefRe.find(fragment)?.groupValues?.getOrNull(1).orEmpty() }
    if (!facebookHostRe.containsMatchIn(href)) return null
    val encoded = Uri.encode(href)
    return buildMediaEmbed(
        "facebook",
        href,
        "https://www.facebook.com/plugins/video.php?href=$encoded&show_text=false"
    )
}

private fun douyinDirectId(href: String): String? {
    val uri = runCatching { Uri.parse(href) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() != "https") return null
    if (uri.userInfo != null || (uri.port > 0 && uri.port != 443)) return null
    val host = uri.host?.lowercase().orEmpty()
    val allowed = host in setOf("www.douyin.com", "douyin.com", "www.iesdouyin.com", "iesdouyin.com")
    if (!allowed) return null
    return douyinVideoPathRe
        .find(uri.path.orEmpty())
        ?.groupValues
        ?.getOrNull(1)
}

private fun isDouyinShortLink(href: String): Boolean {
    val uri = runCatching { Uri.parse(href) }.getOrNull() ?: return false
    if (uri.scheme?.lowercase() != "https") return false
    if (uri.userInfo != null || (uri.port > 0 && uri.port != 443)) return false
    return uri.host?.equals("v.douyin.com", ignoreCase = true) == true &&
        douyinShortPathRe.matches(uri.path.orEmpty())
}

private fun douyinMediaEmbed(id: String): MediaEmbed = MediaEmbed(
    site = "douyin",
    key = id,
    src = "https://open.douyin.com/player/video?vid=$id&autoplay=0",
    href = "https://www.douyin.com/video/$id",
    label = "Douyin",
    ratio = 325f / 735f,
    maxWidthDp = 325,
    videoSite = true
)

private fun normalizeHtml(raw: String, baseUrl: String): String {
    val base = baseUrl.trimEnd('/')
    var html = raw
    html = html.replace(hrefProtocolRelativeRe, "href=\"https://$1\"")
    html = html.replace(hrefRootRelativeRe, "href=\"$base/$1\"")

    val out = StringBuilder(html.length)
    var last = 0
    var preDepth = 0
    for (m in tagScanRe2.findAll(html)) {
        val text = html.substring(last, m.range.first)
        out.append(if (preDepth > 0) text else text.replace(whitespaceRe, " "))
        val tag = m.value
        val lower = tag.lowercase()
        if (lower.startsWith("<pre")) preDepth++
        else if (lower.startsWith("</pre")) preDepth = (preDepth - 1).coerceAtLeast(0)
        out.append(tag)
        last = m.range.last + 1
    }
    val tail = html.substring(last)
    out.append(if (preDepth > 0) tail else tail.replace(whitespaceRe, " "))
    var result = out.toString()
    result = result.replace(anchorOpenSpaceRe, "$1")
    result = result.replace(anchorCloseSpaceRe, "$1")
    result = result.replace(blockOpenSpaceRe, "><")
    result = result.replace(blockTagSpaceRe, "$1")
    return result
}

private val parsedBlocksCache = object : LruCache<String, List<HtmlBlock>>(4 * 1024 * 1024) {
    override fun sizeOf(key: String, value: List<HtmlBlock>): Int {
        val parsedChars = value.sumOf { block ->
            (block.textHtml?.length ?: 0).toLong() + block.imageUrl.length + block.imageHref.length +
                block.quoteName.length + block.quoteSourceText.length + block.quoteSourceHref.length +
                block.quoteHtml.length + block.spoilerTitle.length + block.spoilerHtml.length + 160L
        }
        return ((key.length.toLong() + parsedChars) * 2L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(1)
    }
}

private fun parseBlocks(rawHtml: String): List<HtmlBlock> {
    if (rawHtml.length > 1_000_000) return parseBlocksUncached(rawHtml)
    synchronized(parsedBlocksCache) {
        parsedBlocksCache.get(rawHtml)?.let { return it }
    }
    val parsed = parseBlocksUncached(rawHtml)
    synchronized(parsedBlocksCache) {
        parsedBlocksCache.put(rawHtml, parsed)
    }
    return parsed
}

private fun parseBlocksUncached(rawHtml: String): List<HtmlBlock> {
    val blocks = ArrayList<HtmlBlock>()
    fun addText(segment: String) {
        val cleaned = cleanSegment(segment)
        if (cleaned.isNotBlank()) blocks.add(HtmlBlock(textHtml = cleaned))
    }
    fun addContent(segment: String) {
        var pos = 0
        while (pos < segment.length) {
            val unfurlMatch = unfurlOpenRe.find(segment, pos)
            val mediaDivMatch = mediaDivOpenRe.find(segment, pos)
            val iframeMatch = iframeOpenRe.find(segment, pos)
            val fbVideoMatch = fbVideoOpenRe.find(segment, pos)
            var douyinAnchorMatch: MatchResult? = null
            var douyinAnchorStart = Int.MAX_VALUE
            for (candidate in anchorAllRe.findAll(segment, pos)) {
                val href = attrValue("<a ${candidate.groupValues[1]}>", "href")
                if (href.isBlank()) continue
                if (douyinDirectId(href) == null && !isDouyinShortLink(href)) continue
                if (mediaDivMatch != null && candidate.range.first in mediaDivMatch.range.first..mediaDivMatch.range.last) continue
                if (iframeMatch != null && candidate.range.first in iframeMatch.range.first..iframeMatch.range.last) continue
                if (fbVideoMatch != null && candidate.range.first in fbVideoMatch.range.first..fbVideoMatch.range.last) continue
                douyinAnchorMatch = candidate
                douyinAnchorStart = candidate.range.first
                break
            }
            var anchorMatch: MatchResult? = null
            var anchorStart = Int.MAX_VALUE
            for (candidate in anchorImgRe.findAll(segment, pos)) {
                val innerTag = "<img ${candidate.groupValues[2]}>"
                if (isSmilieImg(innerTag)) continue
                if (mediaDivMatch != null && candidate.range.first in mediaDivMatch.range.first..mediaDivMatch.range.last) continue
                anchorMatch = candidate
                anchorStart = candidate.range.first
                break
            }
            var bestImg: MatchResult? = null
            var bestImgStart = Int.MAX_VALUE
            for (candidate in imgTagRe.findAll(segment, pos)) {
                val tag = "<img ${candidate.groupValues[1]}>"
                if (isSmilieImg(tag)) continue
                if (anchorMatch != null && candidate.range.first in anchorStart..anchorMatch.range.last) continue
                if (mediaDivMatch != null && candidate.range.first in mediaDivMatch.range.first..mediaDivMatch.range.last) continue
                if (iframeMatch != null && candidate.range.first in iframeMatch.range.first..iframeMatch.range.last) continue
                if (fbVideoMatch != null && candidate.range.first in fbVideoMatch.range.first..fbVideoMatch.range.last) continue
                bestImg = candidate
                bestImgStart = candidate.range.first
                break
            }
            var kind = 0
            var start = Int.MAX_VALUE
            if (unfurlMatch != null && unfurlMatch.range.first < start) {
                kind = 1
                start = unfurlMatch.range.first
            }
            if (anchorMatch != null && anchorStart < start) {
                kind = 2
                start = anchorStart
            }
            if (bestImg != null && bestImgStart < start) {
                kind = 3
                start = bestImgStart
            }
            if (mediaDivMatch != null && mediaDivMatch.range.first < start) {
                kind = 4
                start = mediaDivMatch.range.first
            }
            if (iframeMatch != null && iframeMatch.range.first < start) {
                kind = 5
                start = iframeMatch.range.first
            }
            if (fbVideoMatch != null && fbVideoMatch.range.first < start) {
                kind = 6
                start = fbVideoMatch.range.first
            }
            if (douyinAnchorMatch != null && douyinAnchorStart < start) {
                kind = 7
                start = douyinAnchorStart
            }
            val imgMatch = bestImg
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
                3 -> {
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
                4 -> {
                    val m = mediaDivMatch!!
                    val openEnd = m.range.last + 1
                    val end = findDivElementEnd(segment, start, openEnd)
                    val tag = segment.substring(m.range)
                    if (end < 0) {
                        val parsed = parseMediaDiv(tag, tag)
                        if (parsed != null) {
                            blocks.add(HtmlBlock(embed = parsed))
                            pos = openEnd
                        } else {
                            addText(segment.substring(start))
                            break
                        }
                    } else {
                        val fragment = segment.substring(start, end)
                        val parsed = parseMediaDiv(fragment, tag)
                        if (parsed != null) blocks.add(HtmlBlock(embed = parsed)) else addText(fragment)
                        pos = end
                    }
                }
                5 -> {
                    val m = iframeMatch!!
                    val src = attrValue(m.value, "src")
                    buildMediaEmbed("", "", src)?.let { blocks.add(HtmlBlock(embed = it)) }
                    val close = iframeCloseRe.find(segment, m.range.last + 1)
                    pos = close?.range?.last?.plus(1) ?: (m.range.last + 1)
                }
                6 -> {
                    val m = fbVideoMatch!!
                    val openEnd = m.range.last + 1
                    val end = findDivElementEnd(segment, start, openEnd)
                    val tag = segment.substring(m.range)
                    if (end < 0) {
                        val parsed = parseFacebookDiv(segment.substring(start), tag)
                        if (parsed != null) {
                            blocks.add(HtmlBlock(embed = parsed))
                            pos = openEnd
                        } else {
                            addText(segment.substring(start))
                            break
                        }
                    } else {
                        val fragment = segment.substring(start, end)
                        val parsed = parseFacebookDiv(fragment, tag)
                        if (parsed != null) blocks.add(HtmlBlock(embed = parsed)) else addText(fragment)
                        pos = end
                    }
                }
                else -> {
                    val m = douyinAnchorMatch!!
                    val href = attrValue("<a ${m.groupValues[1]}>", "href")
                    val directId = douyinDirectId(href)
                    val embed = if (directId != null) {
                        douyinMediaEmbed(directId)
                    } else {
                        MediaEmbed(
                            site = "douyin",
                            href = href,
                            label = "Douyin",
                            videoSite = true,
                            resolveDouyin = true
                        )
                    }
                    blocks.add(HtmlBlock(embed = embed))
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
        val sourceMatch = quoteSourceRe.find(content)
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

private fun styleLinks(parsed: Spanned, linkColor: Int, onClick: ((String) -> Unit)? = null): Spanned {
    val builder = SpannableStringBuilder(parsed)
    val spans = builder.getSpans(0, builder.length, URLSpan::class.java)
    for (span in spans) {
        val start = builder.getSpanStart(span)
        val end = builder.getSpanEnd(span)
        val flags = builder.getSpanFlags(span)
        if (start >= 0 && end >= 0) {
            builder.removeSpan(span)
            builder.setSpan(TvLinkSpan(span.url, linkColor, onClick), start, end, flags)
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
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val openLink = rememberLinkHandler()
    val imageOptimize = rememberImageOptimize()
    val proxyImages = rememberProxyImages()
    val imageDownload = rememberImageDownload()
    val config = LocalConfiguration.current
    val apiBase = TuiVozApp.graph.api.baseUrl
    val dataSaving = LocalDataSaving.current
    val attachmentThumbs = LocalAttachmentThumbs.current
    val allowDownload = LocalAllowImageDownload.current
    var saved by remember { mutableStateOf(false) }
    var downloadMenu by remember { mutableStateOf(false) }
    val maxWidthDp = remember(config.screenWidthDp, imageOptimize) {
        val available = (config.screenWidthDp - 20).coerceAtLeast(120).dp
        if (imageOptimize) minOf(available, 500.dp) else available
    }
    val finalSrc = remember(rawUrl, proxyImages, apiBase, dataSaving, attachmentThumbs) {
        dataSavingSafeImageSrc(apiBase, rawUrl, proxyImages, dataSaving, attachmentThumbs)
    }
    val isData = Fmt.isDataImage(finalSrc)
    val model by produceState<Any?>(initialValue = if (isData) null else finalSrc, finalSrc) {
        value = if (isData) {
            withContext(Dispatchers.IO) {
                try {
                    if (finalSrc.length <= 8 * 1024 * 1024) {
                        ImageCodec.decodeScaled(Base64.decode(Fmt.dataImageBase64(finalSrc), Base64.DEFAULT), 1280)
                    } else null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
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
        href.isNotBlank() -> baseModifier.clickable { openLink(href) }
        else -> baseModifier
    }
    val sourceUrl = if (isData) rawUrl else Fmt.normalizeImageUrl(apiBase, rawUrl)
    val density = LocalDensity.current
    val maxWidthPx = with(density) { maxWidthDp.roundToPx().coerceAtLeast(1) }
    val request = remember(context, ready, maxWidthPx, isData) {
        ImageRequest.Builder(context)
            .data(ready)
            .crossfade(false)
            .apply {
                if (!isData) size(CoilSize(maxWidthPx, Dimension.Undefined))
            }
            .build()
    }
    val imagePainter = rememberAsyncImagePainter(model = request, contentScale = ContentScale.Fit)
    val imageState by imagePainter.state.collectAsState()
    val current = imageState
    if (current is AsyncImagePainter.State.Success) {
        Box(modifier = clickModifier, contentAlignment = Alignment.Center) {
            val intrinsic = current.painter.intrinsicSize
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
                    painter = current.painter,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = imageModifier.clip(RoundedCornerShape(3.dp))
                )
                val action = showDownload && allowDownload && imageDownload
                val large = intrinsic.width > 0f && intrinsic.height > 0f &&
                    (minOf(intrinsic.width, intrinsic.height) >= 96f || intrinsic.width * intrinsic.height >= 20_000f)
                if (action && large) {
                    Box(Modifier.align(Alignment.TopEnd)) {
                        Box(
                            modifier = Modifier
                                .padding(5.dp)
                                .size(26.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (saved) Color(0xE6168043) else Color(0x80102138),
                                    RoundedCornerShape(4.dp)
                                )
                                .border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(4.dp))
                                .clickable { downloadMenu = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(if (saved) R.drawable.ic_check else R.drawable.ic_download),
                                contentDescription = if (saved) "Đã tải ảnh" else "Tải ảnh",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        ImageActionsMenu(
                            expanded = downloadMenu,
                            onDismiss = { downloadMenu = false },
                            sourceUrl = sourceUrl
                        ) {
                            saved = true
                            scope.launch {
                                delay(1600)
                                saved = false
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaEmbedBlock(
    embed: MediaEmbed,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    forceAuto: Boolean = false
) {
    val tv = tvColors()
    if (embed.oembed) {
        OEmbedBlock(embed = embed, modifier = modifier, active = active)
        return
    }
    if (embed.resolveDouyin) {
        DouyinLinkBlock(embed = embed, modifier = modifier, active = active)
        return
    }
    if (embed.src.isBlank()) {
        if (embed.href.isBlank()) return
        val openLink = rememberLinkHandler()
        Text(
            text = "Mở trên ${embed.label.ifBlank { "nguồn gốc" }}",
            color = tv.link,
            fontSize = 12.sp,
            modifier = modifier
                .padding(vertical = 8.dp)
                .clickable { openLink(embed.href) }
        )
        return
    }
    val openLink = rememberLinkHandler()
    val apiBase = TuiVozApp.graph.api.baseUrl
    val embedPlayback = rememberEmbedPlayback()
    val screenActive = LocalScreenActive.current
    val clickToLoad = !forceAuto && embedPlayback != "auto"
    var activated by remember(embed.src) { mutableStateOf(!clickToLoad) }
    val canRunEmbed = active && screenActive
    LaunchedEffect(canRunEmbed, clickToLoad) {
        if (!canRunEmbed || clickToLoad) activated = false else activated = true
    }
    val frameModifier = if (embed.ratio != null) {
        Modifier.fillMaxWidth().aspectRatio(embed.ratio)
    } else {
        Modifier.fillMaxWidth().height((embed.fixedHeightDp ?: 500).dp)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = embed.maxWidthDp.dp)
                .then(frameModifier)
                .clip(RoundedCornerShape(4.dp))
                .background(tv.contentBg)
                .border(1.dp, tv.border, RoundedCornerShape(4.dp))
        ) {
            if (activated && canRunEmbed) {
                EmbedWebView(
                    src = embed.src,
                    modifier = Modifier.fillMaxSize(),
                    baseUrl = apiBase,
                    backgroundColor = tv.contentBg.toArgb(),
                    active = canRunEmbed
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(enabled = canRunEmbed) { activated = true }
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Bấm để tải embed",
                        color = tv.link,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
        if (embed.href.isNotBlank()) {
            Text(
                text = "Mở trên ${embed.label.ifBlank { "nguồn gốc" }}",
                color = tv.link,
                fontSize = 12.sp,
                modifier = Modifier
                    .padding(top = 5.dp)
                    .clickable { openLink(embed.href) }
            )
        }
    }
}

@Composable
private fun DouyinLinkBlock(
    embed: MediaEmbed,
    modifier: Modifier = Modifier,
    active: Boolean = true
) {
    val tv = tvColors()
    val openLink = rememberLinkHandler()
    val embedPlayback = rememberEmbedPlayback()
    val clickToLoad = embedPlayback != "auto"
    var started by remember(embed.href) { mutableStateOf(!clickToLoad) }
    LaunchedEffect(clickToLoad) {
        if (clickToLoad) started = false else started = true
    }
    var resolved by remember(embed.href) { mutableStateOf<MediaEmbed?>(null) }
    var failed by remember(embed.href) { mutableStateOf(false) }
    LaunchedEffect(embed.href, started, active) {
        if (!active || !started || resolved != null) return@LaunchedEffect
        failed = false
        try {
            val data = TuiVozApp.graph.api.douyin(embed.href)
            val id = data.str("id")
            if (keyLongIdRe.matches(id)) {
                resolved = douyinMediaEmbed(id)
            } else {
                failed = true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val target = resolved
    if (target != null) {
        MediaEmbedBlock(embed = target, modifier = modifier, active = active, forceAuto = started)
        return
    }
    if (!started) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .widthIn(max = 325.dp)
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(tv.contentBg)
                    .border(1.dp, tv.border, RoundedCornerShape(4.dp))
                    .clickable { started = true }
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Bấm để tải embed",
                    color = tv.link,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
            }
            if (embed.href.isNotBlank()) {
                Text(
                    text = "Mở trên Douyin",
                    color = tv.link,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .padding(top = 5.dp)
                        .clickable { openLink(embed.href) }
                )
            }
        }
        return
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Text(
            text = if (failed) "Không tải được video Douyin." else "Đang tải video Douyin…",
            color = tv.dimmed,
            fontSize = 13.sp,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        Text(
            text = "Mở trên Douyin",
            color = tv.link,
            fontSize = 12.sp,
            modifier = Modifier.clickable { openLink(embed.href) }
        )
    }
}

private fun safeOembedImage(value: String): String? {
    val uri = runCatching { Uri.parse(value) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() != "https") return null
    if (uri.userInfo != null || (uri.port > 0 && uri.port != 443)) return null
    val host = uri.host?.lowercase().orEmpty()
    val allowed = flickrHostRe
        .matches(host)
    return if (allowed) value else null
}

@Composable
private fun OEmbedBlock(
    embed: MediaEmbed,
    modifier: Modifier = Modifier,
    active: Boolean = true
) {
    val tv = tvColors()
    val openLink = rememberLinkHandler()
    var imageUrl by remember(embed.site, embed.key) { mutableStateOf("") }
    var title by remember(embed.site, embed.key) { mutableStateOf("") }
    var webPage by remember(embed.site, embed.key) { mutableStateOf("") }
    LaunchedEffect(embed.site, embed.key, active) {
        if (!active || imageUrl.isNotBlank()) return@LaunchedEffect
        try {
            val data = TuiVozApp.graph.api.oembed(embed.site, embed.key)
            val candidate = safeOembedImage(data.str("url").ifBlank { data.str("thumbnail_url") })
            if (candidate != null) {
                imageUrl = candidate
                title = data.str("title")
                data.str("web_page").takeIf { it.startsWith("https://www.flickr.com/") }?.let { webPage = it }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }
    val targetHref = webPage.ifBlank { embed.href }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
    ) {
        if (imageUrl.isNotBlank()) {
            TvImage(
                url = imageUrl,
                contentDescription = title.ifBlank { "Flickr" },
                modifier = Modifier
                    .widthIn(max = 683.dp)
                    .fillMaxWidth()
                    .clickable { openLink(targetHref) },
                contentScale = ContentScale.Fit
            )
        }
        if (targetHref.isNotBlank()) {
            Text(
                text = if (embed.site == "flickr") "Xem trên Flickr" else "Mở trên ${embed.label.ifBlank { "nguồn gốc" }}",
                color = tv.link,
                fontSize = 12.sp,
                modifier = Modifier
                    .padding(top = 5.dp)
                    .clickable { openLink(targetHref) }
            )
        }
    }
}

@Composable
private fun UnfurlCard(
    unfurl: UnfurlData,
    modifier: Modifier = Modifier
) {
    val tv = tvColors()
    val openLink = rememberLinkHandler()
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
                                if (unfurl.url.isNotBlank()) openLink(unfurl.url)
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

private fun hexArgb(rgb: Int): String = String.format(Locale.US, "#%06X", rgb and 0xFFFFFF)

private val cssStyleRe = Regex("(?i)(?<![a-zA-Z-])style\\s*=\\s*\"([^\"]*)\"")
private val cssColorDeclRe = Regex("(?i)(^|;)\\s*(background-color|background|color)\\s*:\\s*([^;]+)")
private val fontColorAttrRe = Regex("(?i)(?<![a-zA-Z-])color\\s*=\\s*\"?\\s*(rgba?\\([^)\"]*\\))\\s*\"?")
private val tagScanRe = Regex("<[^>]+>")

private fun fixCssColors(html: String): String {
    if (!html.contains("rgb(", ignoreCase = true) &&
        !html.contains("rgba(", ignoreCase = true) &&
        !html.contains("style=", ignoreCase = true) &&
        !html.contains("color=", ignoreCase = true)
    ) return html
    return tagScanRe.replace(html) { tagMatch ->
        var tag = tagMatch.value
        if (tag.contains("style=", ignoreCase = true)) {
            tag = cssStyleRe.replace(tag) { m ->
                val decls = m.groupValues[1]
                val fixed = cssColorDeclRe.replace(decls) { c ->
                    val sep = c.groupValues[1]
                    val prop = c.groupValues[2]
                    val raw = c.groupValues[3].trim()
                    val safe = colorValueForHtml(raw)
                    if (safe != null) "$sep$prop: $safe" else c.value
                }
                "style=\"$fixed\""
            }
        }
        if (tag.trimStart().startsWith("<font", ignoreCase = true) && tag.contains("color=", ignoreCase = true)) {
            tag = fontColorAttrRe.replace(tag) { m ->
                val safe = colorValueForHtml(m.groupValues[1])
                if (safe != null) "color=\"$safe\"" else m.value
            }
        }
        tag
    }
}

private fun colorValueForHtml(raw: String): String? {
    val value = raw.trim()
    if (value.isEmpty()) return null
    val first = value.first()
    if (!(first == '#' || first.isLetter() || first == '+' || first == '-' || first.isDigit())) return null
    if (value.startsWith("var(", ignoreCase = true) || value.startsWith("inherit", ignoreCase = true) ||
        value.startsWith("transparent", ignoreCase = true) || value.startsWith("current", ignoreCase = true)
    ) return null
    return sigSafeColor(value)
}

private fun preserveCodeWhitespace(text: String): String {
    if (text.isEmpty()) return text
    val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
    val out = StringBuilder(normalized.length + 16)
    for (ch in normalized) {
        when (ch) {
            '\n' -> out.append("<br/>")
            '\t' -> out.append("\u00A0\u00A0\u00A0\u00A0")
            ' ' -> out.append('\u00A0')
            else -> out.append(ch)
        }
    }
    return out.toString()
}

private fun androidifyCodeBlocks(html: String, codeBg: String, preBg: String, preFg: String): String {
    if (!html.contains("<pre", ignoreCase = true) && !html.contains("<code", ignoreCase = true)) return html
    val out = StringBuilder(html.length + 64)
    var last = 0
    var preDepth = 0
    var codeDepth = 0
    var skipPreNewline = false
    for (m in tagScanRe2.findAll(html)) {
        var text = html.substring(last, m.range.first)
        if (skipPreNewline) {
            skipPreNewline = false
            text = text.removePrefix("\r\n").removePrefix("\n")
        }
        out.append(if (preDepth > 0) preserveCodeWhitespace(text) else text)
        val whole = m.value
        val lower = whole.lowercase()
        val selfClosing = lower.endsWith("/>")
        when {
            lower.startsWith("<pre") && !lower.startsWith("</pre") && !selfClosing -> {
                preDepth++
                skipPreNewline = true
                out.append("<p><span style=\"background-color: $preBg; color: $preFg\"><tt>")
            }
            lower.startsWith("</pre") -> {
                preDepth = (preDepth - 1).coerceAtLeast(0)
                out.append("</tt></span></p>")
            }
            lower.startsWith("<code") && !lower.startsWith("</code") && !selfClosing -> {
                codeDepth++
                out.append(if (preDepth > 0) "" else "<span style=\"background-color: $codeBg\"><tt>")
            }
            lower.startsWith("</code") -> {
                val inPre = preDepth > 0
                codeDepth = (codeDepth - 1).coerceAtLeast(0)
                out.append(if (inPre) "" else "</tt></span>")
            }
            else -> out.append(whole)
        }
        last = m.range.last + 1
    }
    var tail = html.substring(last)
    if (skipPreNewline) tail = tail.removePrefix("\r\n").removePrefix("\n")
    out.append(if (preDepth > 0) preserveCodeWhitespace(tail) else tail)
    return out.toString()
}

private val fontSizeRe = Regex("(?i)font-size\\s*:\\s*([0-9]*\\.?[0-9]+)\\s*(px|pt|%)?")

private fun rewriteFontSizeSpans(html: String, baseSize: Float): String {
    if (!html.contains("font-size", ignoreCase = true) || baseSize <= 0f) return html
    val out = StringBuilder(html.length + 32)
    val stack = ArrayDeque<Pair<String, Boolean>>()
    var last = 0
    for (m in tagScanRe.findAll(html)) {
        out.append(html, last, m.range.first)
        val whole = m.value
        val lower = whole.lowercase()
        when {
            lower.startsWith("<span") && !lower.startsWith("</span") && !lower.endsWith("/>") -> {
                val styleMatch = cssStyleRe.find(whole)
                val sizeMatch = styleMatch?.let { fontSizeRe.find(it.groupValues[1]) }
                if (styleMatch != null && sizeMatch != null) {
                    val value = sizeMatch.groupValues[1].toFloatOrNull()
                    val unit = sizeMatch.groupValues[2].lowercase()
                    val ratio = when {
                        value == null -> null
                        unit == "%" -> value / 100f
                        unit == "pt" -> value * 1.3333f / baseSize
                        else -> value / baseSize
                    }
                    if (ratio != null) {
                        val pct = Math.round(ratio.coerceIn(0.4f, 3.5f) * 100f)
                        val tagName = "tvs$pct"
                        val remaining = styleMatch.groupValues[1].replace(fontSizeRe, "").trim().trim(';').trim()
                        out.append('<').append(tagName).append('>')
                        if (remaining.isNotEmpty()) {
                            out.append("<span style=\"").append(remaining).append("\">")
                            stack.addLast(tagName to true)
                        } else {
                            stack.addLast(tagName to false)
                        }
                    } else {
                        out.append(whole)
                        stack.addLast("span" to false)
                    }
                } else {
                    out.append(whole)
                    stack.addLast("span" to false)
                }
            }
            lower.startsWith("</span") -> {
                val top = if (stack.isEmpty()) null else stack.removeLast()
                if (top != null && top.first != "span") {
                    if (top.second) out.append("</span>")
                    out.append("</").append(top.first).append('>')
                } else {
                    out.append(whole)
                }
            }
            else -> out.append(whole)
        }
        last = m.range.last + 1
    }
    out.append(html, last, html.length)
    return out.toString()
}

private class FontSizeMark(val ratio: Float)

private class TvHtmlTagHandler : Html.TagHandler {
    override fun handleTag(opening: Boolean, tag: String, output: Editable, xmlReader: XMLReader?) {
        val lower = tag.lowercase()
        if (!lower.startsWith("tvs")) return
        val pct = lower.removePrefix("tvs").toIntOrNull() ?: return
        val ratio = (pct / 100f).coerceIn(0.4f, 3.5f)
        if (opening) {
            output.setSpan(FontSizeMark(ratio), output.length, output.length, Spanned.SPAN_MARK_MARK)
        } else {
            val marks = output.getSpans(0, output.length, FontSizeMark::class.java)
            val mark = marks.lastOrNull() ?: return
            val start = output.getSpanStart(mark)
            output.removeSpan(mark)
            if (start >= 0 && start < output.length) {
                output.setSpan(
                    RelativeSizeSpan(mark.ratio),
                    start,
                    output.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
    }
}

private fun androidifyHtml(
    html: String,
    baseSize: Float,
    codeBg: Int,
    preBg: Int,
    preFg: Int
): String {
    val colored = fixCssColors(html)
    val sized = rewriteFontSizeSpans(colored, baseSize)
    return androidifyCodeBlocks(
        sized,
        hexArgb(codeBg),
        hexArgb(preBg),
        hexArgb(preFg)
    )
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
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val openLink = rememberLinkHandler()
    val apiBase = TuiVozApp.graph.api.baseUrl
    val dataSaving = LocalDataSaving.current
    val attachmentThumbs = LocalAttachmentThumbs.current
    val imageLoadsInFlight = remember { ConcurrentHashMap<String, RemoteDrawable>() }
    DisposableEffect(imageLoadsInFlight) {
        onDispose { imageLoadsInFlight.clear() }
    }
    val fontName = LocalTuiVozFontName.current
    val baseTypeface = remember(context, fontName) {
        typefaceFor(context, fontName) ?: Typeface.DEFAULT
    }
    val textColor = (textColorOverride ?: tv.text).toArgb()
    val linkColor = tv.link.toArgb()
    val androidHtml = remember(html, fontSizeSp, tv.surfaceRaised, tv.chipBg, tv.chipFg) {
        androidifyHtml(
            html = html,
            baseSize = fontSizeSp,
            codeBg = tv.surfaceRaised.toArgb(),
            preBg = tv.chipBg.toArgb(),
            preFg = tv.chipFg.toArgb()
        )
    }
    val tagHandler = remember { TvHtmlTagHandler() }
    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { ctx ->
            PostTextView(ctx).apply {
                setTextIsSelectable(true)
                setCursorVisible(false)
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
            val renderKey = HtmlRenderKey(androidHtml, linkColor, apiBase, dataSaving, attachmentThumbs.hashCode())
            fun render() {
                if (view.renderedKey == renderKey) return
                val getter = HtmlImageGetter(context, apiBase, scope, view, imageCache, dataSaving, attachmentThumbs, imageLoadsInFlight)
                val parsed = try {
                    Html.fromHtml(androidHtml, Html.FROM_HTML_MODE_LEGACY, getter, tagHandler)
                } catch (_: Exception) {
                    Html.fromHtml(androidHtml, Html.FROM_HTML_MODE_LEGACY)
                }
                view.renderedKey = renderKey
                view.setText(styleLinks(parsed, linkColor, openLink), TextView.BufferType.SPANNABLE)
                view.requestLayout()
            }
            render()
        }
    )
}

/**
 * TextView that never keeps a layout built for a different width.
 * TextView can derive its measured width from a previously built layout and
 * setText() reuses the previous layout's width, so a layout created while the
 * view had a wrong width can survive and be drawn as a one-character column
 * clipped to the old height. Always measure with the explicit width, and when
 * the layout width disagrees, re-set the text (which drops the stale layout)
 * and measure again.
 */
private data class HtmlRenderKey(
    val html: String,
    val linkColor: Int,
    val apiBase: String,
    val dataSaving: Boolean,
    val attachmentThumbsHash: Int
)

private class PostTextView(context: Context) : TextView(context) {
    var renderedKey: HtmlRenderKey? = null
    private var repairing = false
    private var layoutRepairPending = false
    private var lastRepairWidth = -1

    private fun layoutMismatch(viewWidth: Int): Boolean {
        val want = viewWidth - compoundPaddingLeft - compoundPaddingRight
        val current = layout ?: return false
        return want > 0 && current.width != want
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = MeasureSpec.getSize(widthMeasureSpec)
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        if (mode == MeasureSpec.UNSPECIFIED || size <= 0) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        val exact = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
        super.onMeasure(exact, heightMeasureSpec)
        if (!repairing && layoutMismatch(measuredWidth)) {
            repairing = true
            setText(text, TextView.BufferType.SPANNABLE)
            super.onMeasure(exact, heightMeasureSpec)
            repairing = false
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val width = right - left
        if (!layoutMismatch(width) || width == lastRepairWidth || layoutRepairPending) return
        lastRepairWidth = width
        layoutRepairPending = true
        post {
            layoutRepairPending = false
            if (parent != null && layoutMismatch(width)) requestLayout()
        }
    }
}

@Composable
private fun QuoteBlock(
    block: HtmlBlock,
    postScale: Float,
    imageCache: ConcurrentHashMap<String, Drawable>,
    modifier: Modifier = Modifier,
    textColorOverride: Color? = null,
    onImageClick: ((String) -> Unit)? = null,
    showDownload: Boolean = true,
    active: Boolean = true
) {
    val tv = tvColors()
    val openLink = rememberLinkHandler()
    val quoteBlocks = remember(block.quoteHtml) { parseBlocks(block.quoteHtml) }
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
                sourceModifier = sourceModifier.clickable { openLink(block.quoteSourceHref) }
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
            blocks = quoteBlocks,
            fontSizeSp = 15f * postScale,
            imageCache = imageCache,
            textColorOverride = textColorOverride,
            onImageClick = onImageClick,
            showDownload = showDownload,
            active = active
        )
    }
}

@Composable
private fun SpoilerBlock(
    block: HtmlBlock,
    fontSizeSp: Float,
    imageCache: ConcurrentHashMap<String, Drawable>,
    textColorOverride: Color? = null,
    onImageClick: ((String) -> Unit)? = null,
    indent: Boolean = false,
    showDownload: Boolean = true,
    active: Boolean = true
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
            val spoilerBlocks = remember(block.spoilerHtml) { parseBlocks(block.spoilerHtml) }
            HtmlBlocksContent(
                blocks = spoilerBlocks,
                fontSizeSp = fontSizeSp,
                imageCache = imageCache,
                textColorOverride = textColorOverride,
                onImageClick = onImageClick,
                spoilerIndent = true,
                showDownload = showDownload,
                active = active
            )
        }
    }
}

@Composable
private fun HtmlBlocksContent(
    blocks: List<HtmlBlock>,
    fontSizeSp: Float,
    imageCache: ConcurrentHashMap<String, Drawable>,
    modifier: Modifier = Modifier,
    textColorOverride: Color? = null,
    onImageClick: ((String) -> Unit)? = null,
    spoilerIndent: Boolean = false,
    showDownload: Boolean = true,
    active: Boolean = true
) {
    Column(modifier = modifier.fillMaxWidth()) {
        blocks.forEach { block ->
            val unfurl = block.unfurl
            when {
                block.isSpoiler -> SpoilerBlock(
                    block = block,
                    fontSizeSp = fontSizeSp,
                    imageCache = imageCache,
                    textColorOverride = textColorOverride,
                    onImageClick = onImageClick,
                    indent = spoilerIndent,
                    showDownload = showDownload,
                    active = active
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
                    onImageClick = onImageClick,
                    showDownload = showDownload,
                    active = active
                )
                block.embed != null -> MediaEmbedBlock(embed = block.embed, active = active)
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
    allowImageDownload: Boolean = true,
    enableGallery: Boolean = true,
    active: Boolean = true,
    preparedHtml: String? = null
) {
    val postScale = LocalPostScale.current
    val apiBase = TuiVozApp.graph.api.baseUrl
    val screenActive = LocalScreenActive.current
    val imageCache = remember { ConcurrentHashMap<String, Drawable>() }
    val imageLoadsInFlight = remember { ConcurrentHashMap<String, RemoteDrawable>() }
    DisposableEffect(Unit) {
        onDispose {
            imageCache.clear()
            imageLoadsInFlight.clear()
        }
    }
    var smilies by remember { mutableStateOf<List<Smilie>>(emptyList()) }
    LaunchedEffect(Unit) {
        try {
            val loaded = TuiVozApp.graph.catalogs.smilies()
            SmilieCache.register(loaded)
            smilies = loaded
        } catch (_: Exception) { }
    }
    val baseHtml = remember(preparedHtml, html, bbcode, apiBase) {
        preparedHtml ?: preparePostHtml(html, bbcode, apiBase)
    }
    val sourceHtml = remember(baseHtml, smilies) {
        stripSmilieSizeMarker(SmilieHtml.inject(baseHtml, smilies))
    }
    val blocks = remember(sourceHtml) { parseBlocks(sourceHtml) }
    val galleryItems = remember(blocks, attachmentThumbs, enableGallery) {
        if (enableGallery) galleryItemsFromBlocks(blocks, attachmentThumbs) else emptyList()
    }
    var localGalleryOpen by remember { mutableStateOf(false) }
    var localGalleryStart by remember { mutableStateOf(0) }
    val imageClick: ((String) -> Unit)? = remember(onImageClick, enableGallery, galleryItems) {
        when {
            onImageClick != null -> onImageClick
            !enableGallery || galleryItems.isEmpty() -> null
            else -> { url ->
                localGalleryStart = galleryItems.indexOfFirst { it.url == url }.coerceAtLeast(0)
                localGalleryOpen = true
            }
        }
    }
    CompositionLocalProvider(
        LocalDataSaving provides dataSaving,
        LocalAttachmentThumbs provides attachmentThumbs,
        LocalAllowImageDownload provides allowImageDownload
    ) {
        HtmlBlocksContent(
            blocks = blocks,
            fontSizeSp = baseFontSizeSp * postScale,
            imageCache = imageCache,
            modifier = modifier,
            textColorOverride = textColorOverride,
            onImageClick = imageClick,
            active = active && screenActive
        )
    }
    if (localGalleryOpen) {
        GalleryOverlay(
            items = galleryItems,
            startIndex = localGalleryStart,
            onDismiss = { localGalleryOpen = false }
        )
    }
}
