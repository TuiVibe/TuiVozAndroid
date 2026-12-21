/** Web-style visual BBCode editor with inline images and image resizer. */
package app.tuivoz.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.TextWatcher
import android.text.style.AlignmentSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.LineBackgroundSpan
import android.text.style.MetricAffectingSpan
import android.text.style.RelativeSizeSpan
import android.text.style.ReplacementSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.util.Base64
import android.util.LruCache
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.tuivoz.TuiVozApp
import app.tuivoz.bbcode.BbCode
import app.tuivoz.bbcode.BbMediaKind
import app.tuivoz.bbcode.BbMediaTag
import app.tuivoz.core.Attachment
import app.tuivoz.core.Fmt
import app.tuivoz.core.Smilie
import app.tuivoz.settings.LocalTuiVozFontName
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.settings.rememberProxyImages
import app.tuivoz.settings.typefaceFor
import app.tuivoz.stickers.ImageCodec
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val PLACEHOLDER_CHAR = '\uFFFC'
private const val MAX_PREVIEW_DIM = 1280
private const val MAX_INLINE_IMAGE_BYTES = 16L * 1024L * 1024L
private const val MAX_INLINE_IMAGE_PIXELS = 16_000_000L

private val visualImageClient: OkHttpClient by lazy { TuiVozApp.graph.networkClients.preview }
private val visualMainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
private val visualThreadPool: java.util.concurrent.ExecutorService by lazy {
    java.util.concurrent.Executors.newFixedThreadPool(3) { runnable ->
        Thread(runnable, "tuivoz-editor-images").apply { isDaemon = true }
    }
}
private val visualBitmapCache: LruCache<String, Bitmap> by lazy {
    val maxBytes = (Runtime.getRuntime().maxMemory() / 16L).coerceIn(8L * 1024 * 1024, 32L * 1024 * 1024).toInt()
    object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
}
private val visualEditorStates = java.util.Collections.synchronizedSet(mutableSetOf<Any>())

class VisualEditorController {
    var editText: EditText? = null
    var pendingCursorOffset: Int? = null
    var onGetBbcode: () -> String = { "" }
    var onReplace: (Int, Int, String, Int) -> Unit = { _, _, _, _ -> }

    fun selectionOffsets(): Pair<Int, Int> {
        val edit = editText ?: return 0 to 0
        val editable = edit.text ?: return 0 to 0
        val a = edit.selectionStart.coerceAtLeast(0)
        val b = edit.selectionEnd.coerceAtLeast(0)
        val start = min(a, b).coerceIn(0, editable.length)
        val end = max(a, b).coerceIn(start, editable.length)
        return bbcodeOffsetForVisualIndex(editable, start) to bbcodeOffsetForVisualIndex(editable, end)
    }

    fun insertAtCursor(text: String) {
        val (start, end) = selectionOffsets()
        onReplace(start, end, text, start + text.length)
    }

    fun wrap(open: String, close: String, hint: String) {
        val (start, end) = selectionOffsets()
        val code = onGetBbcode()
        val safeStart = start.coerceIn(0, code.length)
        val safeEnd = end.coerceIn(safeStart, code.length)
        val selected = code.substring(safeStart, safeEnd).ifBlank { hint }
        val replacement = open + selected + close
        onReplace(safeStart, safeEnd, replacement, safeStart + replacement.length)
    }

    fun clearSelectionFormat() {
        val (start, end) = selectionOffsets()
        if (start == end) return
        val code = onGetBbcode()
        val safeStart = start.coerceIn(0, code.length)
        val safeEnd = end.coerceIn(safeStart, code.length)
        val selected = code.substring(safeStart, safeEnd)
        val clean = selected.replace(editorStripTagsRe, "")
        onReplace(safeStart, safeEnd, clean, safeStart + clean.length)
    }
}

internal abstract class BbVisualSpan(protected val visualDrawable: Drawable) : ReplacementSpan() {
    abstract val rawTag: String

    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val b = visualDrawable.bounds
        val w = b.width().coerceAtLeast(1)
        val h = b.height().coerceAtLeast(1)
        if (fm != null) {
            fm.ascent = -h
            fm.top = -h
            fm.descent = 0
            fm.bottom = 0
            fm.leading = 0
        }
        return w
    }

    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        val d = visualDrawable
        val h = d.bounds.height()
        canvas.save()
        canvas.translate(x, y - h.toFloat())
        d.draw(canvas)
        canvas.restore()
    }

    override fun updateDrawState(ds: TextPaint) {}
    override fun updateMeasureState(paint: TextPaint) {}
}

private class BbHiddenTagSpan : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int = 0
    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {}
    override fun updateDrawState(ds: TextPaint) {}
    override fun updateMeasureState(paint: TextPaint) {}
}

private class BbBulletSpan(private val bulletColor: Int) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int =
        paint.measureText("• ").roundToInt()

    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        val oldColor = paint.color
        paint.color = bulletColor
        canvas.drawText("• ", x, y.toFloat(), paint)
        paint.color = oldColor
    }

    override fun updateDrawState(ds: TextPaint) {}
    override fun updateMeasureState(paint: TextPaint) {}
}

private class BbTypefaceSpan(private val typeface: Typeface) : MetricAffectingSpan() {
    override fun updateMeasureState(paint: TextPaint) {
        val style = paint.typeface?.style ?: Typeface.NORMAL
        paint.typeface = if (style == Typeface.NORMAL) typeface else Typeface.create(typeface, style)
    }

    override fun updateDrawState(tp: TextPaint) = updateMeasureState(tp)
}

private class BbBlockHeaderSpan(
    private val label: String,
    private val color: Int,
    private val textSizePx: Float,
    val skipNewline: Boolean = true
) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val oldSize = paint.textSize
        val oldTypeface = paint.typeface
        paint.textSize = textSizePx
        paint.typeface = Typeface.DEFAULT_BOLD
        val width = ceil(paint.measureText(label).toDouble()).toInt().coerceAtLeast(1)
        if (fm != null) {
            val metrics = paint.fontMetricsInt
            fm.ascent = metrics.ascent
            fm.descent = metrics.descent
            fm.top = metrics.top
            fm.bottom = metrics.bottom
            fm.leading = 0
        }
        paint.textSize = oldSize
        paint.typeface = oldTypeface
        return width
    }

    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        val oldColor = paint.color
        val oldSize = paint.textSize
        val oldTypeface = paint.typeface
        paint.color = color
        paint.textSize = textSizePx
        paint.typeface = Typeface.DEFAULT_BOLD
        canvas.drawText(label, x, y.toFloat(), paint)
        paint.color = oldColor
        paint.textSize = oldSize
        paint.typeface = oldTypeface
    }

    override fun updateDrawState(ds: TextPaint) {}
    override fun updateMeasureState(paint: TextPaint) {}
}

private class BbBlockBackgroundSpan(
    private val background: Int?,
    private val border: Int?,
    private val borderWidthPx: Float,
    private val dashedBorder: Boolean = false
) : LineBackgroundSpan {
    private val bgPaint = Paint().apply {
        style = Paint.Style.FILL
        color = background ?: 0
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = border ?: 0
        if (dashedBorder) {
            style = Paint.Style.STROKE
            strokeWidth = borderWidthPx
            pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
        } else {
            style = Paint.Style.FILL
        }
    }

    override fun drawBackground(
        c: Canvas,
        p: Paint,
        left: Int,
        right: Int,
        top: Int,
        baseline: Int,
        bottom: Int,
        text: CharSequence,
        start: Int,
        end: Int,
        lnum: Int
    ) {
        if (background != null) {
            c.drawRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(), bgPaint)
        }
        if (border != null) {
            if (dashedBorder) {
                val half = borderWidthPx / 2f
                c.drawLine(left + half, top.toFloat(), left + half, bottom.toFloat(), borderPaint)
                c.drawLine(right - half, top.toFloat(), right - half, bottom.toFloat(), borderPaint)
            } else {
                c.drawRect(left.toFloat(), top.toFloat(), left + borderWidthPx, bottom.toFloat(), borderPaint)
            }
        }
    }
}

private class BbHorizontalRuleSpan(
    private val color: Int,
    private val availableWidthPx: Int,
    private val heightPx: Float,
    private val strokePx: Float,
    val rawTag: String
) : ReplacementSpan() {
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = strokePx
    }

    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val h = heightPx.roundToInt().coerceAtLeast(1)
        if (fm != null) {
            fm.ascent = -h
            fm.top = -h
            fm.descent = 0
            fm.bottom = 0
            fm.leading = 0
        }
        return availableWidthPx.coerceAtLeast(1)
    }

    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        val cy = (top + bottom) / 2f
        canvas.drawLine(x, cy, x + availableWidthPx, cy, linePaint)
    }

    override fun updateDrawState(ds: TextPaint) {}
    override fun updateMeasureState(paint: TextPaint) {}
}

private data class SmilieToken(val range: IntRange, val code: String, val smilie: Smilie)

private data class VisualToken(
    val range: IntRange,
    val media: BbMediaTag? = null,
    val smilie: SmilieToken? = null,
    val raw: String
)

private val editorStripTagsRe = Regex("\\[/?[A-Za-z0-9*]+(?:=[^\\]]*|[ \\t]+[^\\]\\s]+=[^\\]]*|[ \\t]*/)?\\]")
private val editorHrRe = Regex("\\[hr(?:\\s[^\\]]*)?/?\\](?:\\s*\\[/hr\\])?", RegexOption.IGNORE_CASE)
private val editorArgLeadRe = Regex("^=\\s*")
private val editorQuoteSplitRe = Regex(",\\s*(?:post|member):", RegexOption.IGNORE_CASE)
private val editorHexRe = Regex("^[0-9a-fA-F]+$")
private val editorRgbaRe = Regex("^rgba?\\(([^)]*)\\)$", RegexOption.IGNORE_CASE)
private val editorRgbSplitRe = Regex("[,\\s/]+")
private val editorSizeRe = Regex("^(\\d+)(px)?$", RegexOption.IGNORE_CASE)
private val editorCloseTagCache = java.util.concurrent.ConcurrentHashMap<String, Regex>()
private fun editorCloseTagRe(tag: String): Regex =
    editorCloseTagCache.getOrPut(tag) { Regex("\\[/${Regex.escape(tag)}\\]", RegexOption.IGNORE_CASE) }

private val smilieMatcherLock = Any()
private var smilieMatcherSmilies: List<Smilie>? = null
private var smilieMatcherCached: SmilieMatcher? = null

private fun smilieMatcherFor(smilies: List<Smilie>): SmilieMatcher {
    synchronized(smilieMatcherLock) {
        val cached = smilieMatcherCached
        if (cached != null && smilieMatcherSmilies === smilies) return cached
        val created = SmilieMatcher(smilies)
        smilieMatcherSmilies = smilies
        smilieMatcherCached = created
        return created
    }
}

private class SmilieMatcher(smilies: List<Smilie>) {
    private val byCode: Map<String, Smilie>
    private val pattern: Regex?

    init {
        val map = HashMap<String, Smilie>()
        for (smilie in smilies) {
            if (!smilie.imageUrl.startsWith("https://data.voz.vn/")) continue
            for (code in smilie.codes) {
                if (code.isNotBlank()) map[code] = smilie
            }
        }
        byCode = map
        pattern = if (map.isEmpty()) null else Regex(
            map.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        )
    }

    fun find(text: String, start: Int, end: Int): List<SmilieToken> {
        val regex = pattern ?: return emptyList()
        if (start >= end) return emptyList()
        val segment = text.substring(start, end)
        val out = ArrayList<SmilieToken>()
        for (match in regex.findAll(segment)) {
            val code = match.value
            val smilie = byCode[code] ?: continue
            val a = match.range.first
            val b = match.range.last + 1
            if (!code.startsWith(":") || !code.endsWith(":")) {
                if (a > 0 && !segment[a - 1].isWhitespace()) continue
                if (b < segment.length) {
                    val next = segment[b]
                    if (!next.isWhitespace() && next != '.' && next != ',' && next != '!' && next != '?') continue
                }
            }
            out.add(SmilieToken((start + a)..(start + b - 1), code, smilie))
        }
        return out
    }
}

private val visualSkipTags = setOf("code", "pre", "script", "style", "url", "user")

private val bbcodeTokenRe = Regex("\\[(\\/?)([a-z*]+)([^\\]]*)\\]", RegexOption.IGNORE_CASE)

private fun visualTokens(bbcode: String, matcher: SmilieMatcher): List<VisualToken> {
    val media = BbCode.mediaTags(bbcode)
    val out = ArrayList<VisualToken>()
    var last = 0
    fun addSmilies(start: Int, end: Int) {
        if (start >= end) return
        matcher.find(bbcode, start, end).forEach { token ->
            out.add(VisualToken(token.range, smilie = token, raw = token.code))
        }
    }
    fun addRange(start: Int, end: Int) {
        if (start >= end) return
        var pos = start
        var skipTag: String? = null
        var skipDepth = 0
        for (match in bbcodeTokenRe.findAll(bbcode.substring(start, end))) {
            val tagStart = start + match.range.first
            val tagEnd = start + match.range.last + 1
            val closing = match.groupValues[1].isNotEmpty()
            val tag = match.groupValues[2].lowercase()
            if (skipTag != null) {
                if (tag == skipTag) {
                    if (closing) {
                        skipDepth--
                    } else if (!match.value.trimEnd().endsWith("/]")) {
                        skipDepth++
                    }
                    if (skipDepth <= 0) skipTag = null
                }
                pos = tagEnd
                continue
            }
            addSmilies(pos, tagStart)
            if (tag in visualSkipTags && !closing && !match.value.trimEnd().endsWith("/]")) {
                skipTag = tag
                skipDepth = 1
            }
            pos = tagEnd
        }
        addSmilies(pos, end)
    }
    for (tag in media) {
        addRange(last, tag.range.first)
        out.add(VisualToken(tag.range, media = tag, raw = tag.raw))
        last = tag.range.last + 1
    }
    addRange(last, bbcode.length)
    for (match in editorHrRe.findAll(bbcode)) {
        val range = match.range
        if (out.none { it.range.first <= range.last && it.range.last >= range.first }) {
            out.add(VisualToken(range, raw = match.value))
        }
    }
    return out.sortedBy { it.range.first }
}

private fun bbcodeOffsetForVisualIndex(editable: Editable, index: Int): Int {
    var offset = 0
    var i = 0
    val limit = index.coerceIn(0, editable.length)
    while (i < limit) {
        val span = editable.getSpans(i, i + 1, BbVisualSpan::class.java).firstOrNull()
        val rule = editable.getSpans(i, i + 1, BbHorizontalRuleSpan::class.java).firstOrNull()
        val header = editable.getSpans(i, i + 1, BbBlockHeaderSpan::class.java).firstOrNull()
        if (header != null && editable.getSpanStart(header) == i) {
            i = editable.getSpanEnd(header)
            if (header.skipNewline && i < limit && editable[i] == '\n') i++
        } else if (rule != null && editable[i] == PLACEHOLDER_CHAR) {
            offset += rule.rawTag.length
            i++
        } else if (span != null && editable[i] == PLACEHOLDER_CHAR) {
            offset += span.rawTag.length
            i++
        } else {
            offset += 1
            i++
        }
    }
    return offset
}

private fun visualIndexForBbcodeOffset(bbcode: String, offset: Int, smilies: List<Smilie>): Int {
    val target = offset.coerceIn(0, bbcode.length)
    val matcher = smilieMatcherFor(smilies)
    var visual = 0
    var last = 0
    for (tag in visualTokens(bbcode, matcher)) {
        if (tag.range.first >= target) break
        visual += tag.range.first - last
        if (target <= tag.range.last + 1) return visual + 1
        visual += 1
        last = tag.range.last + 1
    }
    visual += (target - last).coerceAtLeast(0)
    return visual
}

private fun serializeVisual(editable: Editable): String {
    val out = StringBuilder()
    var i = 0
    while (i < editable.length) {
        val headers = editable.getSpans(i, i + 1, BbBlockHeaderSpan::class.java)
        if (headers.isNotEmpty() && editable.getSpanStart(headers[0]) == i) {
            val header = headers[0]
            i = editable.getSpanEnd(header)
            if (header.skipNewline && i < editable.length && editable[i] == '\n') i++
            continue
        }
        val spans = editable.getSpans(i, i + 1, BbVisualSpan::class.java)
        val rules = editable.getSpans(i, i + 1, BbHorizontalRuleSpan::class.java)
        if (rules.isNotEmpty() && editable[i] == PLACEHOLDER_CHAR) {
            out.append(rules[0].rawTag)
        } else if (editable[i] == PLACEHOLDER_CHAR && spans.isNotEmpty()) {
            out.append(spans[0].rawTag)
        } else {
            out.append(editable[i])
        }
        i++
    }
    return out.toString()
}

internal class VisualImageDrawable(
    private val context: Context,
    private val url: String,
    private val apiBase: String,
    private val proxy: Boolean,
    private val placeholderColor: Int,
    private var onChanged: () -> Unit,
    initialWidthDp: Int?,
    initialHeightDp: Int?,
    private var disposed: () -> Boolean = { false }
) : Drawable() {
    private var targetWidthDp: Int? = initialWidthDp
    private var targetHeightDp: Int? = initialHeightDp
    private var loaded: Drawable? = null
    @Volatile private var released = false
    @Volatile private var activeCall: okhttp3.Call? = null
    private var alphaValue = 255
    private var colorFilterValue: ColorFilter? = null
    private val density = context.resources.displayMetrics.density
    private val placeholderPaint = Paint().apply {
        color = placeholderColor
        style = Paint.Style.FILL
    }

    var aspect: Float = 1f
        private set
    var displayWidthDp: Int = initialWidthDp ?: 80
        private set
    var displayHeightDp: Int = initialHeightDp ?: 80
        private set

    init {
        updateBounds()
        load()
    }

    fun release() {
        released = true
        loaded = null
        onChanged = {}
        disposed = { false }
        activeCall?.cancel()
        activeCall = null
        invalidateSelf()
    }

    fun setTargetSize(widthDp: Int?, heightDp: Int?) {
        if (released) return
        targetWidthDp = widthDp
        targetHeightDp = heightDp
        updateBounds()
        onChanged()
    }

    private fun updateBounds() {
        val iw = loaded?.intrinsicWidth ?: 0
        val ih = loaded?.intrinsicHeight ?: 0
        if (iw > 0 && ih > 0) aspect = ih.toFloat() / iw.toFloat()
        val maxWidthDp = (context.resources.displayMetrics.widthPixels / density).toInt().coerceAtLeast(120) - 56
        val wDp: Int
        val hDp: Int
        when {
            targetWidthDp != null && targetHeightDp != null -> {
                val rawW = targetWidthDp!!.coerceAtLeast(16)
                val rawH = targetHeightDp!!.coerceAtLeast(1)
                if (rawW > maxWidthDp) {
                    val scale = maxWidthDp.toFloat() / rawW.toFloat()
                    wDp = maxWidthDp.coerceAtLeast(16)
                    hDp = max(1, (rawH * scale).roundToInt())
                } else {
                    wDp = rawW
                    hDp = rawH
                }
            }
            targetWidthDp != null -> {
                wDp = targetWidthDp!!.coerceIn(16, maxWidthDp)
                hDp = max(1, (wDp * aspect).roundToInt())
            }
            targetHeightDp != null -> {
                hDp = targetHeightDp!!.coerceAtLeast(1)
                wDp = max(1, (hDp / aspect).roundToInt())
            }
            iw > 0 && ih > 0 -> {
                wDp = min(iw, maxWidthDp).coerceAtLeast(16)
                hDp = max(1, (wDp * aspect).roundToInt())
            }
            else -> {
                wDp = min(120, maxWidthDp).coerceAtLeast(16)
                hDp = max(1, (wDp * aspect).roundToInt())
            }
        }
        displayWidthDp = wDp
        displayHeightDp = hDp
        val w = max(1, (wDp * density).roundToInt())
        val h = max(1, (hDp * density).roundToInt())
        setBounds(0, 0, w, h)
    }

    private fun load() {
        val key = if (Fmt.isDataImage(url)) url else Fmt.postImageUrl(apiBase, url, proxy)
        val cached = visualBitmapCache.get(key)
        if (cached != null && !cached.isRecycled) {
            loaded = BitmapDrawable(context.resources, cached)
            updateBounds()
            return
        }
        visualThreadPool.execute {
            if (released || disposed()) return@execute
            val bitmap = decodeBitmap(key)
            if (bitmap != null) {
                if (released || disposed()) {
                    bitmap.recycle()
                    return@execute
                }
                visualBitmapCache.put(key, bitmap)
                visualMainHandler.post {
                    if (released || disposed()) return@post
                    loaded = BitmapDrawable(context.resources, bitmap)
                    updateBounds()
                    onChanged()
                }
            }
        }
    }

    private fun decodeBitmap(key: String): Bitmap? {
        val bytes = try {
            if (Fmt.isDataImage(url)) {
                if (url.length > MAX_INLINE_IMAGE_BYTES * 4L / 3L + 64L) return null
                Base64.decode(Fmt.dataImageBase64(url), Base64.DEFAULT).also {
                    if (it.size > MAX_INLINE_IMAGE_BYTES) return null
                }
            } else {
                val builder = Request.Builder().url(key).header("Accept", "image/*").header("User-Agent", app.tuivoz.data.TuiVozApi.BROWSER_UA)
                val isLocalApi = key.startsWith(apiBase.trimEnd('/') + "/")
                if (isLocalApi) {
                    TuiVozApp.graph.api.token?.takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }
                }
                val request = builder.build()
                val call = visualImageClient.newCall(request)
                activeCall = call
                if (released || disposed()) {
                    call.cancel()
                    if (activeCall === call) activeCall = null
                    return null
                }
                try {
                    call.execute().use { response ->
                        if (!response.isSuccessful) return null
                        response.body.byteStream().use { stream ->
                            val maxBytes = MAX_INLINE_IMAGE_BYTES
                            val out = java.io.ByteArrayOutputStream()
                            val buffer = ByteArray(16 * 1024)
                            var total = 0L
                            while (true) {
                                val read = stream.read(buffer)
                                if (read <= 0) break
                                total += read
                                if (total > maxBytes) return null
                                out.write(buffer, 0, read)
                            }
                            out.toByteArray()
                        }
                    }
                } finally {
                    if (activeCall === call) activeCall = null
                }
            }
        } catch (_: Exception) {
            return null
        }
        if (bytes.isEmpty()) return null
        return ImageCodec.decodeScaled(bytes, MAX_PREVIEW_DIM)
    }

    override fun draw(canvas: Canvas) {
        if (released) return
        val b = bounds
        val d = loaded
        if (d == null) {
            canvas.drawRect(b, placeholderPaint)
            return
        }
        d.alpha = alphaValue
        d.colorFilter = colorFilterValue
        val iw = d.intrinsicWidth
        val ih = d.intrinsicHeight
        if (iw <= 0 || ih <= 0) {
            d.setBounds(b)
            d.draw(canvas)
            return
        }
        val scale = min(b.width().toFloat() / iw, b.height().toFloat() / ih)
        val w = max(1, (iw * scale).roundToInt())
        val h = max(1, (ih * scale).roundToInt())
        val left = b.left + (b.width() - w) / 2
        val top = b.top + (b.height() - h) / 2
        d.setBounds(left, top, left + w, top + h)
        d.draw(canvas)
    }

    override fun setAlpha(alpha: Int) {
        alphaValue = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        colorFilterValue = colorFilter
    }

    override fun getIntrinsicWidth(): Int = bounds.width()

    override fun getIntrinsicHeight(): Int = bounds.height()

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

internal class BbImageSpan(
    val media: BbMediaTag,
    var widthDp: Int?,
    var heightDp: Int?,
    override var rawTag: String,
    val imageDrawable: VisualImageDrawable
) : BbVisualSpan(imageDrawable) {
    val url: String get() = media.url
    val aspect: Float get() = imageDrawable.aspect
    val displayWidthDp: Int get() = imageDrawable.displayWidthDp
    val displayHeightDp: Int get() = imageDrawable.displayHeightDp

    fun updateSize(widthDp: Int, heightDp: Int?) {
        this.widthDp = widthDp
        this.heightDp = heightDp
        rawTag = BbCode.mediaBbcode(media, widthDp, heightDp)
        imageDrawable.setTargetSize(widthDp, heightDp)
    }

    fun release() {
        imageDrawable.release()
    }
}

private class BbSmilieSpan(
    override val rawTag: String,
    val drawable: SmilieEditDrawable
) : BbVisualSpan(drawable)

private class SmilieEditDrawable(
    context: Context,
    private val logicalWidth: Int,
    private val logicalHeight: Int
) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dst = Rect()
    private var _bitmap: Bitmap? = null
    var bitmap: Bitmap?
        get() = _bitmap
        set(value) {
            if (disposed) return
            _bitmap = value
            invalidateSelf()
        }
    @Volatile private var disposed = false

    fun release() {
        disposed = true
        _bitmap = null
        invalidateSelf()
    }
    private var alphaValue = 255
    private var colorFilterValue: ColorFilter? = null
    private val intrinsicW = max(1, (logicalWidth * density).roundToInt())
    private val intrinsicH = max(1, (logicalHeight * density).roundToInt())

    init {
        setBounds(0, 0, intrinsicW, intrinsicH)
    }

    override fun draw(canvas: Canvas) {
        val b = bitmap ?: return
        dst.set(bounds)
        paint.alpha = alphaValue
        paint.colorFilter = colorFilterValue
        canvas.drawBitmap(b, null, dst, paint)
    }

    override fun setAlpha(alpha: Int) { alphaValue = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { colorFilterValue = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth(): Int = intrinsicW
    override fun getIntrinsicHeight(): Int = intrinsicH
}

private fun attachmentImageUrl(apiBase: String, id: Long, attachments: Map<Long, Attachment>): String {
    val att = attachments[id]
    val direct = att?.directUrl?.trim().orEmpty()
    if (direct.startsWith("https://data.voz.vn/", ignoreCase = true)) return direct
    return "$apiBase/api/attachment-download?id=$id&name=x"
}

private data class EditorVisualColors(
    val link: Int,
    val inlineCodeBg: Int,
    val codeBg: Int,
    val codeFg: Int,
    val spoilerBg: Int,
    val quoteBg: Int,
    val quoteBorder: Int,
    val border: Int,
    val dimmed: Int,
    val bullet: Int
)

private class BbParsedTag(
    val tag: String,
    val arg: String,
    val contentStart: Int,
    val contentEnd: Int
)

private class BbParsedTags(
    val hidden: List<IntRange>,
    val bullets: List<IntRange>,
    val styled: List<BbParsedTag>
)

private val editorInlineTags = setOf("b", "i", "u", "s", "color", "size", "font", "url", "user", "ispoiler")
private val editorBlockTags = setOf(
    "left", "center", "right", "justify", "list", "quote", "spoiler",
    "table", "tr", "td", "th", "heading", "h1", "h2", "h3", "h4", "h5", "h6"
)
private val editorAtomicTags = setOf("code", "icode", "php", "html", "plain")
private val editorVoidTags = setOf("hr")
private val editorKnownTags = editorInlineTags + editorBlockTags + editorAtomicTags + editorVoidTags + "*"

private fun editorTagArg(attrText: String): String {
    val trimmed = attrText.replace(editorArgLeadRe, "")
    return if (trimmed.length >= 2 &&
        ((trimmed.first() == '"' && trimmed.last() == '"') ||
            (trimmed.first() == '\'' && trimmed.last() == '\''))
    ) trimmed.substring(1, trimmed.length - 1) else trimmed
}

private fun editorQuoteName(arg: String): String {
    val name = arg.split(editorQuoteSplitRe)
        .firstOrNull()
        .orEmpty()
        .trim()
    return name.ifBlank { "Trích dẫn" }
}

private class OpenTagNode(
    val tag: String,
    val arg: String,
    val contentStart: Int,
    val openRange: IntRange
)

private fun parseEditorTags(source: String, skip: List<IntRange>): BbParsedTags {
    val hidden = ArrayList<IntRange>()
    val bullets = ArrayList<IntRange>()
    val styled = ArrayList<BbParsedTag>()
    val stack = ArrayList<OpenTagNode>()
    fun isSkipped(pos: Int): Boolean = skip.any { pos in it }
    fun closeDownTo(index: Int, endPos: Int) {
        while (stack.size > index) {
            val node = stack.removeAt(stack.lastIndex)
            if (node.tag == "*") {
                bullets.add(node.openRange)
            } else {
                hidden.add(node.openRange)
                styled.add(BbParsedTag(node.tag, node.arg, node.contentStart, endPos))
            }
        }
    }
    var offset = 0
    while (true) {
        val m = bbcodeTokenRe.find(source, offset) ?: break
        val tagStart = m.range.first
        val tagEnd = m.range.last + 1
        offset = tagEnd
        if (isSkipped(tagStart)) continue
        val closing = m.groupValues[1].isNotEmpty()
        val tag = m.groupValues[2].lowercase()
        val rawAttrs = m.groupValues[3]
        val attrText = rawAttrs.trim()
        val validTag = attrText.isEmpty() || attrText == "/" || attrText.startsWith("=") || attrText.contains('=')
        if (!validTag) continue
        if (closing) {
            if (tag in editorVoidTags) continue
            val index = stack.indexOfLast { it.tag == tag }
            if (index >= 0) {
                closeDownTo(index, tagStart)
                hidden.add(tagStart until tagEnd)
            }
            continue
        }
        if (tag !in editorKnownTags) continue
        val arg = editorTagArg(attrText)
        if (tag == "*" && stack.lastOrNull()?.tag == "*") closeDownTo(stack.size - 1, tagStart)
        if (tag in editorVoidTags) {
            if (tag != "hr") hidden.add(tagStart until tagEnd)
            continue
        }
        if (tag in editorAtomicTags) {
            val close = editorCloseTagRe(tag).find(source, tagEnd)
            if (close != null) {
                hidden.add(tagStart until tagEnd)
                hidden.add(close.range.first until close.range.last + 1)
                styled.add(BbParsedTag(tag, arg, tagEnd, close.range.first))
                offset = close.range.last + 1
                continue
            }
        }
        stack.add(OpenTagNode(tag, arg, tagEnd, tagStart until tagEnd))
    }
    closeDownTo(0, source.length)
    return BbParsedTags(hidden, bullets, styled)
}

private fun parseEditorColor(raw: String): Int? {
    val value = raw.trim()
    if (value.isEmpty()) return null
    if (value.startsWith("#")) {
        val hex = value.substring(1)
        val expanded = when (hex.length) {
            3, 4 -> hex.map { "$it$it" }.joinToString("")
            6, 8 -> hex
            else -> return null
        }
        if (!editorHexRe.matches(expanded)) return null
        val number = expanded.toLong(16)
        return when (expanded.length) {
            6 -> (0xFF000000L or number).toInt()
            8 -> {
                val red = (number shr 24) and 0xFF
                val green = (number shr 16) and 0xFF
                val blue = (number shr 8) and 0xFF
                val alpha = number and 0xFF
                android.graphics.Color.argb(alpha.toInt(), red.toInt(), green.toInt(), blue.toInt())
            }
            else -> null
        }
    }
    val rgb = editorRgbaRe.matchEntire(value)
    if (rgb != null) {
        val parts = rgb.groupValues[1].split(editorRgbSplitRe).filter { it.isNotEmpty() }
        if (parts.size < 3) return null
        fun channel(part: String): Int? {
            val value = part.trim()
            return if (value.endsWith("%")) {
                value.dropLast(1).toFloatOrNull()?.let { (it * 255f / 100f).roundToInt() }
            } else {
                value.toFloatOrNull()?.roundToInt()
            }?.coerceIn(0, 255)
        }
        val r = channel(parts[0]) ?: return null
        val g = channel(parts[1]) ?: return null
        val b = channel(parts[2]) ?: return null
        val a = if (parts.size >= 4) {
            val part = parts[3].trim()
            val alpha = if (part.endsWith("%")) {
                part.dropLast(1).toFloatOrNull()?.let { (it * 255f / 100f).roundToInt() }
            } else {
                part.toFloatOrNull()?.let { (it * 255f).roundToInt() }
            }
            (alpha ?: 255).coerceIn(0, 255)
        } else 255
        return android.graphics.Color.argb(a, r, g, b)
    }
    return try {
        android.graphics.Color.parseColor(value.lowercase())
    } catch (_: IllegalArgumentException) {
        null
    }
}

private fun parseEditorSizeRatio(raw: String): Float? {
    val m = editorSizeRe.matchEntire(raw.trim()) ?: return null
    val n = m.groupValues[1].toIntOrNull() ?: return null
    val px = if (m.groupValues[2].isNotEmpty()) n else 8 + n * 2
    return px.coerceIn(10, 48) / 15f
}

private fun editorFontName(raw: String): String? {
    val value = raw.trim().lowercase().replace("\"", "").replace("'", "")
    if (value.isEmpty()) return null
    return when {
        value.contains("be vietnam pro") || value.contains("be-vietnam-pro") -> "be-vietnam-pro"
        value.contains("be vietnam") || value.contains("be-vietnam") -> "be-vietnam"
        value.contains("sf pro display") || value.contains("sf-pro-display") -> "sf-pro-display"
        value.contains("segoe ui") || value.contains("segoe-ui") -> "segoe-ui"
        value.contains("roboto") -> "roboto"
        value.contains("cantarell") -> "cantarell"
        else -> null
    }
}

private val headingScaleSizes = floatArrayOf(1.5f, 1.35f, 1.2f, 1.1f, 1.0f, 1.0f)

private fun blockParagraphStart(sb: CharSequence, at: Int): Int {
    var start = at.coerceIn(0, sb.length)
    while (start > 0 && sb[start - 1] != '\n') start--
    return start
}

private fun applyEditorSpans(
    sb: SpannableStringBuilder,
    parsed: BbParsedTags,
    map: IntArray,
    palette: EditorVisualColors,
    context: Context
) {
    fun addSpan(span: Any, start: Int, end: Int) {
        if (end > start && start >= 0 && end <= sb.length) {
            sb.setSpan(span, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
    fun addParagraphSpan(span: Any, start: Int, end: Int) {
        if (end <= start || start < 0 || end > sb.length) return
        var s = start
        var e = end
        while (s > 0 && sb[s - 1] != '\n') s--
        while (e < sb.length && sb[e - 1] != '\n') e++
        if (e > s) sb.setSpan(span, s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    fun insertHeader(at: Int, label: String): Pair<Int, Boolean> {
        // The content after [QUOTE] usually starts with the newline from the BBCode.
        // Reuse it instead of adding another one so there is no blank line after the header.
        val reusesNewline = at < sb.length && sb[at] == '\n'
        val prefix = if (reusesNewline) label else "$label\n"
        sb.insert(at, prefix)
        for (index in map.indices) if (map[index] >= at) map[index] += prefix.length
        return (at + label.length) to !reusesNewline
    }
    for (range in parsed.hidden) {
        val start = map[range.first]
        val end = map[range.last + 1]
        if (end <= start) continue
        var segmentStart = -1
        for (i in start until end) {
            if (sb[i] == '\n') {
                if (segmentStart >= 0) {
                    addSpan(BbHiddenTagSpan(), segmentStart, i)
                    segmentStart = -1
                }
            } else if (segmentStart < 0) {
                segmentStart = i
            }
        }
        if (segmentStart >= 0) addSpan(BbHiddenTagSpan(), segmentStart, end)
    }
    for (range in parsed.bullets) {
        val start = map[range.first]
        val end = map[range.last + 1]
        if (end > start) addSpan(BbBulletSpan(palette.bullet), start, end)
    }
    for (item in parsed.styled) {
        val start = map[item.contentStart]
        val end = map[item.contentEnd]
        if (item.tag == "hr") continue
        if (end <= start) continue
        val spans = ArrayList<Any>()
        when (item.tag) {
            "b" -> spans.add(StyleSpan(Typeface.BOLD))
            "i" -> spans.add(StyleSpan(Typeface.ITALIC))
            "u" -> spans.add(UnderlineSpan())
            "s" -> spans.add(StrikethroughSpan())
            "color" -> parseEditorColor(item.arg)?.let { spans.add(ForegroundColorSpan(it)) }
            "size" -> parseEditorSizeRatio(item.arg)?.let { spans.add(RelativeSizeSpan(it)) }
            "font" -> editorFontName(item.arg)?.let { typefaceFor(context, it) }?.let { spans.add(BbTypefaceSpan(it)) }
            "url", "user" -> {
                spans.add(ForegroundColorSpan(palette.link))
                spans.add(UnderlineSpan())
            }
            "ispoiler" -> spans.add(BackgroundColorSpan(palette.spoilerBg))
            "quote" -> {
                val header = editorQuoteName(item.arg)
                val (headerEnd, skipNewline) = insertHeader(start, header)
                val adjustedEnd = map[item.contentEnd].coerceAtMost(sb.length)
                addSpan(BbBlockHeaderSpan(header, palette.dimmed, 12f * context.resources.displayMetrics.density, skipNewline), start, headerEnd)
                addSpan(BbBlockBackgroundSpan(palette.quoteBg, palette.quoteBorder, 3f * context.resources.displayMetrics.density), start, adjustedEnd)
                val blockStart = blockParagraphStart(sb, start)
                sb.setSpan(LeadingMarginSpan.Standard((12f * context.resources.displayMetrics.density).roundToInt(), (12f * context.resources.displayMetrics.density).roundToInt()), blockStart, adjustedEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                continue
            }
            "spoiler" -> {
                val header = "Spoiler: ${item.arg.ifBlank { "Spoiler" }}"
                val (headerEnd, skipNewline) = insertHeader(start, header)
                val adjustedEnd = map[item.contentEnd].coerceAtMost(sb.length)
                addSpan(BbBlockHeaderSpan(header, palette.dimmed, 12f * context.resources.displayMetrics.density, skipNewline), start, headerEnd)
                addSpan(BbBlockBackgroundSpan(null, palette.border, 1f * context.resources.displayMetrics.density, dashedBorder = true), start, adjustedEnd)
                val blockStart = blockParagraphStart(sb, start)
                sb.setSpan(LeadingMarginSpan.Standard((8f * context.resources.displayMetrics.density).roundToInt(), (8f * context.resources.displayMetrics.density).roundToInt()), blockStart, adjustedEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                continue
            }
            "icode", "plain" -> {
                spans.add(BbTypefaceSpan(Typeface.MONOSPACE))
                spans.add(BackgroundColorSpan(palette.inlineCodeBg))
            }
            "code", "php", "html" -> {
                spans.add(BbTypefaceSpan(Typeface.MONOSPACE))
                spans.add(BackgroundColorSpan(palette.codeBg))
                spans.add(ForegroundColorSpan(palette.codeFg))
            }
            "heading", "h1", "h2", "h3", "h4", "h5", "h6" -> {
                val level = if (item.tag == "heading") {
                    ((item.arg.trim().toIntOrNull() ?: 2) + 1).coerceIn(1, 6)
                } else {
                    (item.tag[1] - '0').coerceIn(1, 6)
                }
                spans.add(StyleSpan(Typeface.BOLD))
                spans.add(RelativeSizeSpan(headingScaleSizes[level - 1]))
            }
            "left", "center", "right", "justify" -> {
                val alignment = when (item.tag) {
                    "center" -> Layout.Alignment.ALIGN_CENTER
                    "right" -> Layout.Alignment.ALIGN_OPPOSITE
                    else -> Layout.Alignment.ALIGN_NORMAL
                }
                addParagraphSpan(AlignmentSpan.Standard(alignment), start, end)
                continue
            }
        }
        for (span in spans) addSpan(span, start, end)
    }
}

private fun buildVisualContent(
    context: Context,
    bbcode: String,
    proxy: Boolean,
    placeholderColor: Int,
    attachments: Map<Long, Attachment>,
    smilies: List<Smilie>,
    smilieLoads: MutableList<() -> Unit>,
    onChanged: () -> Unit,
    isDisposed: () -> Boolean,
    palette: EditorVisualColors
): SpannableStringBuilder {
    val sb = SpannableStringBuilder()
    val apiBase = TuiVozApp.graph.api.baseUrl
    val matcher = smilieMatcherFor(smilies)
    val tokens = visualTokens(bbcode, matcher)
    val map = IntArray(bbcode.length + 1)
    var last = 0
    for (token in tokens) {
        if (token.range.first > last) {
            val from = last
            val to = token.range.first
            val sbBase = sb.length
            sb.append(bbcode, from, to)
            for (i in from until to) map[i] = sbBase + (i - from)
        }
        val start = sb.length
        val media = token.media
        var rawOutputLength = -1
        if (media != null) {
            val attachment = media.attachId?.let { attachments[it] }
            val keepRaw = media.kind == BbMediaKind.ATTACH && attachment != null && !attachment.isImage
            if (keepRaw) {
                sb.append(media.raw)
                rawOutputLength = media.raw.length
            } else {
                val url = if (media.kind == BbMediaKind.ATTACH && media.attachId != null) {
                    attachmentImageUrl(apiBase, media.attachId, attachments)
                } else {
                    media.url
                }
                val initialW = media.width ?: attachment?.width?.takeIf { it > 0 }
                val initialH = media.height ?: attachment?.height?.takeIf { it > 0 }
                val drawable = VisualImageDrawable(
                    context = context.applicationContext,
                    url = url,
                    apiBase = apiBase,
                    proxy = proxy,
                    placeholderColor = placeholderColor,
                    onChanged = onChanged,
                    initialWidthDp = initialW,
                    initialHeightDp = initialH,
                    disposed = isDisposed
                )
                val span = BbImageSpan(media, initialW, initialH, media.raw, drawable)
                sb.append(PLACEHOLDER_CHAR)
                sb.setSpan(span, start, start + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        } else {
            val smilieToken = token.smilie
            if (smilieToken == null && token.raw.startsWith("[HR", ignoreCase = true)) {
                sb.append(PLACEHOLDER_CHAR)
                sb.setSpan(
                    BbHorizontalRuleSpan(palette.border, context.resources.displayMetrics.widthPixels, 12f * context.resources.displayMetrics.density, 1f * context.resources.displayMetrics.density, token.raw),
                    start,
                    start + 1,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            } else if (smilieToken != null) {
                val smilie = smilieToken.smilie
                val url = smilie.imageUrl
                val sharp = SmilieCache.sharpUrl(url)
                val w = smilie.width.takeIf { it > 0 } ?: 24
                val h = smilie.height.takeIf { it > 0 } ?: 24
                val drawable = SmilieEditDrawable(context, w, h)
                val cachedSharp = SmilieCache.cached(sharp)
                if (cachedSharp != null) {
                    drawable.bitmap = cachedSharp
                } else {
                    val cachedPlain = SmilieCache.cached(url)
                    if (cachedPlain != null) drawable.bitmap = cachedPlain
                }
                if (drawable.bitmap == null) {
                    smilieLoads.add {
                        visualThreadPool.execute {
                            if (isDisposed()) return@execute
                            val loaded = runCatching {
                                kotlinx.coroutines.runBlocking {
                                    SmilieCache.load(
                                        context.applicationContext,
                                        apiBase,
                                        sharp,
                                        SmilieCache.fallbackFor(sharp).ifEmpty { url },
                                        proxy
                                    )
                                }
                            }.getOrNull()
                            if (loaded != null) {
                                visualMainHandler.post {
                                    if (isDisposed()) return@post
                                    drawable.bitmap = loaded
                                    onChanged()
                                }
                            }
                        }
                    }
                }
                val span = BbSmilieSpan(smilieToken.code, drawable)
                sb.append(PLACEHOLDER_CHAR)
                sb.setSpan(span, start, start + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        val tokenEnd = token.range.last + 1
        val outputEnd = sb.length
        if (rawOutputLength >= 0 && rawOutputLength == tokenEnd - token.range.first) {
            for (i in token.range.first until tokenEnd) map[i] = start + (i - token.range.first)
        } else {
            for (i in token.range.first until tokenEnd) map[i] = start
        }
        map[tokenEnd] = outputEnd
        last = tokenEnd
    }
    if (last < bbcode.length) {
        val sbBase = sb.length
        sb.append(bbcode, last, bbcode.length)
        for (i in last..bbcode.length) map[i] = sbBase + (i - last)
    }
    val parsed = parseEditorTags(bbcode, tokens.map { it.range })
    applyEditorSpans(sb, parsed, map, palette, context)
    return sb
}

private class VisualEditText(context: Context) : EditText(context) {
    var accentColor: Int = 0xFF23497B.toInt()
    var handleBorderColor: Int = 0xFFF4F5F5.toInt()
    var badgeTextColor: Int = 0xFF0D2137.toInt()
    var onContentChanged: () -> Unit = {}
    var onBadgeClick: (BbImageSpan) -> Unit = {}

    private fun releaseSpans(editable: Editable) {
        val spans = editable.getSpans(0, editable.length, BbVisualSpan::class.java)
        for (span in spans) {
            when (span) {
                is BbImageSpan -> span.release()
                is BbSmilieSpan -> span.drawable.release()
            }
            editable.removeSpan(span)
        }
    }

    fun clearForReplacement() {
        val editable = text ?: return
        releaseSpans(editable)
        selectedSpan = null
        dragSpan = null
        invalidate()
    }

    fun release() {
        released = true
        selectedSpan = null
        dragSpan = null
        contentWatcher?.let { removeTextChangedListener(it) }
        contentWatcher = null
        onContentChanged = {}
        onBadgeClick = {}
        val editable = text
        if (editable != null) {
            releaseSpans(editable)
        }
        setText("")
        setOnTouchListener(null)
        setOnFocusChangeListener(null)
        clearFocus()
    }

    private val density = resources.displayMetrics.density
    private val dashedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        pathEffect = DashPathEffect(floatArrayOf(dp(4f), dp(3f)), 0f)
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val handleBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(11f)
        typeface = Typeface.DEFAULT
    }

    private var selectedSpan: BbImageSpan? = null
    var suppressTextEvents: Boolean = false
    @Volatile private var released = false
    private var contentWatcher: TextWatcher? = null

    fun setContentWatcher(watcher: TextWatcher) {
        contentWatcher?.let { removeTextChangedListener(it) }
        contentWatcher = watcher
        addTextChangedListener(watcher)
    }
    private var dragSpan: BbImageSpan? = null
    private var dragStartX = 0f
    private var dragStartWidthPx = 0f
    private var dragWest = false
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    init {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        setSingleLine(false)
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        includeFontPadding = false
        applyLineSpacing()
    }

    private var appliedSpacingAdd = Float.NaN

    fun applyLineSpacing() {
        val fm = paint.fontMetrics
        val base = fm.descent - fm.ascent
        val desired = textSize * 1.5f
        val add = (desired - base).coerceAtLeast(0f)
        if (appliedSpacingAdd != add) {
            appliedSpacingAdd = add
            setLineSpacing(add, 1f)
        }
    }

    private var snappingSelection = false

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        val editable = text
        if (!snappingSelection && editable != null && selStart == selEnd &&
            selStart >= 0 && selStart <= editable.length
        ) {
            val spans = editable.getSpans(selStart, selStart, BbHiddenTagSpan::class.java)
            for (sp in spans) {
                val s = editable.getSpanStart(sp)
                val e = editable.getSpanEnd(sp)
                if (s in 0 until selStart && selStart < e) {
                    val target = if (selStart - s <= e - selStart) s else e
                    snappingSelection = true
                    try {
                        setSelection(target)
                    } finally {
                        snappingSelection = false
                    }
                    return
                }
            }
        }
        super.onSelectionChanged(selStart, selEnd)
    }


    fun setAccentColors(accent: Int, border: Int, badgeText: Int) {
        accentColor = accent
        handleBorderColor = border
        badgeTextColor = badgeText
        dashedPaint.color = accent
        handlePaint.color = accent
        handleBorderPaint.color = border
        badgeBgPaint.color = accent
        badgeTextPaint.color = badgeText
        invalidate()
    }

    fun setOverlayScale(scale: Float) {
        badgeTextPaint.textSize = dp(11f) * scale
        invalidate()
    }

    fun clearImageSelection() {
        if (selectedSpan != null) {
            selectedSpan = null
            invalidate()
        }
    }

    fun rebuildTextLayout() {
        val current = text ?: return
        val start = selectionStart
        val end = selectionEnd
        val copy = SpannableStringBuilder(current)
        suppressTextEvents = true
        try {
            setText(copy)
            if (start >= 0 && end >= 0) {
                setSelection(min(start, end).coerceIn(0, copy.length), max(start, end).coerceIn(0, copy.length))
            }
        } finally {
            suppressTextEvents = false
        }
        requestLayout()
        invalidate()
    }

    fun clearSelectionIfMissing() {
        val span = selectedSpan ?: return
        val text = text ?: return
        if (text.getSpanStart(span) < 0) {
            selectedSpan = null
            invalidate()
        }
    }

    private fun dp(value: Float): Float = value * density

    private fun imageBounds(span: BbImageSpan): RectF? {
        val layout = layout ?: return null
        val text = text ?: return null
        val start = text.getSpanStart(span)
        if (start < 0) return null
        val line = layout.getLineForOffset(start)
        val baseline = layout.getLineBaseline(line) + totalPaddingTop - scrollY
        val left = layout.getPrimaryHorizontal(start) + totalPaddingLeft - scrollX
        val w = span.displayWidthDp * density
        val h = span.displayHeightDp * density
        return RectF(left, baseline - h, left + w, baseline.toFloat())
    }

    private fun badgeRect(bounds: RectF, span: BbImageSpan): RectF {
        val label = "${span.displayWidthDp}×${span.displayHeightDp}"
        val fm = badgeTextPaint.fontMetrics
        val padH = dp(6f)
        val padV = dp(1f)
        val badgeW = badgeTextPaint.measureText(label) + padH * 2
        val badgeH = max(badgeTextPaint.textSize * 1.6f, fm.descent - fm.ascent) + padV * 2
        val right = bounds.right - dp(1f)
        val top = bounds.bottom + dp(2f)
        return RectF(right - badgeW, top, right, top + badgeH)
    }

    private fun handleRect(bounds: RectF, left: Boolean, top: Boolean): RectF {
        val size = dp(10f)
        val cx = if (left) bounds.left else bounds.right
        val cy = if (top) bounds.top else bounds.bottom
        return RectF(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
    }

    private fun hitHandle(bounds: RectF, x: Float, y: Float): String? {
        val pad = dp(6f)
        val handles = listOf(
            "nw" to handleRect(bounds, true, true),
            "ne" to handleRect(bounds, false, true),
            "sw" to handleRect(bounds, true, false),
            "se" to handleRect(bounds, false, false)
        )
        for ((name, rect) in handles) {
            val hit = RectF(rect.left - pad, rect.top - pad, rect.right + pad, rect.bottom + pad)
            if (hit.contains(x, y)) return name
        }
        return null
    }

    private fun findImageAt(x: Float, y: Float): BbImageSpan? {
        val text = text ?: return null
        val spans = text.getSpans(0, text.length, BbImageSpan::class.java)
        for (span in spans) {
            val b = imageBounds(span) ?: continue
            val hit = RectF(b.left - dp(4f), b.top - dp(4f), b.right + dp(4f), b.bottom + dp(4f))
            if (hit.contains(x, y)) return span
        }
        return null
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val span = selectedSpan
        if (span != null) {
            val b = imageBounds(span)
            if (b != null) {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    val badge = badgeRect(b, span)
                    val badgeHit = RectF(badge.left - dp(4f), badge.top - dp(4f), badge.right + dp(4f), badge.bottom + dp(4f))
                    if (badgeHit.contains(event.x, event.y)) {
                        downX = event.x
                        downY = event.y
                        moved = true
                        onBadgeClick(span)
                        return true
                    }
                    val handle = hitHandle(b, event.x, event.y)
                    if (handle != null) {
                        dragSpan = span
                        dragStartX = event.x
                        dragStartWidthPx = b.width()
                        dragWest = handle.contains('w')
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }
            }
        }
        val activeDrag = dragSpan
        if (activeDrag != null) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val delta = if (dragWest) dragStartX - event.x else event.x - dragStartX
                    val newWidthPx = (dragStartWidthPx + delta).coerceAtLeast(dp(16f))
                    val newWidthDp = max(16, (newWidthPx / density).roundToInt())
                    val newHeightDp = max(1, (newWidthDp * activeDrag.aspect).roundToInt())
                    activeDrag.updateSize(newWidthDp, newHeightDp)
                    requestLayout()
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragSpan = null
                    parent?.requestDisallowInterceptTouchEvent(false)
                    onContentChanged()
                    return true
                }
            }
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                moved = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (Math.abs(event.x - downX) > touchSlop || Math.abs(event.y - downY) > touchSlop) moved = true
            }
            MotionEvent.ACTION_UP -> {
                if (!moved) {
                    val hit = findImageAt(event.x, event.y)
                    if (hit != selectedSpan) {
                        selectedSpan = hit
                        invalidate()
                    }
                }
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val span = selectedSpan ?: return
        val text = text ?: return
        if (text.getSpanStart(span) < 0) {
            selectedSpan = null
            return
        }
        val b = imageBounds(span) ?: return
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRect(b, dashedPaint)
        val radius = dp(2f)
        for (left in listOf(true, false)) {
            for (top in listOf(true, false)) {
                val r = handleRect(b, left, top)
                canvas.drawRoundRect(r, radius, radius, handlePaint)
                canvas.drawRoundRect(r, radius, radius, handleBorderPaint)
            }
        }
        val badge = badgeRect(b, span)
        canvas.drawRoundRect(badge, dp(3f), dp(3f), badgeBgPaint)
        val label = "${span.displayWidthDp}×${span.displayHeightDp}"
        val fm = badgeTextPaint.fontMetrics
        val padH = dp(6f)
        val padV = dp(1f)
        val ty = badge.top - fm.ascent + padV
        canvas.drawText(label, badge.left + padH, ty, badgeTextPaint)
        canvas.restore()
    }
}

private class VisualEditorState {
    var lastSerialized: String? = null
    @Volatile var lastSmilies: List<Smilie>? = null
    @Volatile var lastAttachments: Map<Long, Attachment>? = null
    var lastProxy: Boolean? = null
    var lastPalette: EditorVisualColors? = null
    var updating = false
    @Volatile var editText: VisualEditText? = null
    @Volatile var disposed = false
    var onFocusChanged: (Boolean) -> Unit = {}
}

@Composable
fun VisualEditor(
    bbcode: String,
    onValueChange: (String) -> Unit,
    controller: VisualEditorController,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    minHeight: Dp = 100.dp,
    attachments: Map<Long, Attachment> = emptyMap(),
    onFocusChanged: (Boolean) -> Unit = {}
) {
    val tv = tvColors()
    val context = LocalContext.current
    val uiScale = LocalUiScale.current
    val fontName = LocalTuiVozFontName.current
    val proxyImages = rememberProxyImages()
    val onValueChangeState = rememberUpdatedState(onValueChange)
    val state = remember { VisualEditorState() }
    state.onFocusChanged = onFocusChanged
    var badgeSpan by remember { mutableStateOf<BbImageSpan?>(null) }
    var resizeWidth by remember { mutableStateOf("") }
    var resizeError by remember { mutableStateOf<String?>(null) }
    var smilies by remember { mutableStateOf<List<Smilie>>(emptyList()) }
    LaunchedEffect(Unit) {
        try {
            val loaded = TuiVozApp.graph.catalogs.smilies()
            SmilieCache.register(loaded)
            smilies = loaded
        } catch (_: Exception) { }
    }
    val density = LocalDensity.current.density
    val palette = EditorVisualColors(
        link = tv.link.toArgb(),
        inlineCodeBg = tv.surfaceRaised.toArgb(),
        codeBg = tv.surfaceCode.toArgb(),
        codeFg = tv.text.toArgb(),
        spoilerBg = tv.surfaceTint.toArgb(),
        quoteBg = tv.surfaceQuote.toArgb(),
        quoteBorder = tv.link.toArgb(),
        border = tv.border.toArgb(),
        dimmed = tv.dimmed.toArgb(),
        bullet = tv.text.toArgb()
    )

    fun emitVisual(editable: Editable) {
        val code = serializeVisual(editable)
        if (state.lastSerialized == code) return
        state.lastSerialized = code
        onValueChangeState.value(code)
    }

    DisposableEffect(controller) {
        state.disposed = false
        visualEditorStates.add(state)
        onDispose {
            state.disposed = true
            state.onFocusChanged = {}
            state.editText?.release()
            controller.editText = null
            state.editText = null
            state.lastSmilies = null
            state.lastAttachments = null
            state.lastSerialized = null
            val noSessions = synchronized(visualEditorStates) {
                visualEditorStates.remove(state)
                visualEditorStates.isEmpty()
            }
            if (noSessions) {
                visualMainHandler.removeCallbacksAndMessages(null)
                visualBitmapCache.evictAll()
            }
        }
    }

    Box(modifier.fillMaxWidth()) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().heightIn(min = minHeight),
            factory = { ctx ->
                VisualEditText(ctx).apply {
                    controller.editText = this
                    state.editText = this
                    setOnFocusChangeListener { _, hasFocus -> if (!state.disposed) state.onFocusChanged(hasFocus) }
                    setPadding((20 * density).roundToInt(), (10 * density).roundToInt(), (20 * density).roundToInt(), (30 * density).roundToInt())
                    hint = placeholder
                    setTextColor(tv.text.toArgb())
                    setHintTextColor(tv.dimmed.toArgb())
                    textSize = 15f * uiScale
                    typeface = typefaceFor(ctx, fontName) ?: Typeface.DEFAULT
                    applyLineSpacing()
                    setAccentColors(tv.link.toArgb(), tv.contentBg.toArgb(), 0xFF0D2137.toInt())
                    setOverlayScale(uiScale)
                    onContentChanged = {
                        if (!state.disposed) {
                            val editable = text
                            if (editable != null) emitVisual(editable)
                        }
                    }
                    onBadgeClick = { span ->
                        if (!state.disposed) {
                            badgeSpan = span
                            resizeWidth = span.displayWidthDp.toString()
                            resizeError = null
                        }
                    }
                    setContentWatcher(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                        override fun afterTextChanged(s: Editable?) {
                            if (state.disposed || suppressTextEvents || state.updating || s == null) return
                            clearSelectionIfMissing()
                            emitVisual(s)
                        }
                    })
                }
            },
            update = { view ->
                view.setTextColor(tv.text.toArgb())
                view.setHintTextColor(tv.dimmed.toArgb())
                view.textSize = 15f * uiScale
                view.typeface = typefaceFor(context, fontName) ?: Typeface.DEFAULT
                view.applyLineSpacing()
                view.setAccentColors(tv.link.toArgb(), tv.contentBg.toArgb(), 0xFF0D2137.toInt())
                view.setOverlayScale(uiScale)
                if (state.lastSerialized != bbcode || state.lastSmilies !== smilies || state.lastAttachments != attachments || state.lastProxy != proxyImages || state.lastPalette != palette) {
                    state.updating = true
                    view.clearImageSelection()
                    val smilieLoads = ArrayList<() -> Unit>()
                    view.clearForReplacement()
                    val spanned = buildVisualContent(
                        context = context,
                        bbcode = bbcode,
                        proxy = proxyImages,
                        placeholderColor = tv.surfaceRaised.toArgb(),
                        attachments = attachments,
                        smilies = smilies,
                        smilieLoads = smilieLoads,
                        onChanged = { state.editText?.rebuildTextLayout() },
                        isDisposed = { state.disposed },
                        palette = palette
                    )
                    view.setText(spanned)
                    if (!state.disposed) smilieLoads.forEach { it() }
                    state.lastSerialized = bbcode
                    state.lastSmilies = smilies
                    state.lastAttachments = attachments
                    state.lastProxy = proxyImages
                    state.lastPalette = palette
                    val pending = controller.pendingCursorOffset
                    controller.pendingCursorOffset = null
                    val index = if (pending != null) {
                        visualIndexForBbcodeOffset(bbcode, pending, smilies)
                    } else {
                        view.text.length
                    }
                    view.setSelection(index.coerceIn(0, view.text.length))
                    state.updating = false
                }
            }
        )
    }

    val span = badgeSpan
    if (span != null) {
        AlertDialog(
            onDismissRequest = { badgeSpan = null },
            title = {
                Text(
                    "Chiều rộng ảnh (px)",
                    color = tv.text,
                    fontSize = 18.sp
                )
            },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    TvTextField(
                        value = resizeWidth,
                        onValueChange = { value ->
                            resizeWidth = value.filter { it.isDigit() }.take(4)
                            resizeError = null
                        },
                        label = "Chiều rộng (px)",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val error = resizeError
                    if (!error.isNullOrBlank()) {
                        Text(
                            error,
                            color = tv.dangerText,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TvButton(
                    text = "Áp dụng",
                    onClick = {
                        val width = resizeWidth.toIntOrNull()
                        if (width == null || width < 16) {
                            resizeError = "Chiều rộng tối thiểu 16px."
                        } else {
                            val height = max(1, (width * span.aspect).roundToInt())
                            span.updateSize(width, height)
                            state.editText?.requestLayout()
                            state.editText?.invalidate()
                            val editable = state.editText?.text
                            if (editable != null) emitVisual(editable)
                            badgeSpan = null
                        }
                    },
                    small = true
                )
            },
            dismissButton = {
                TvButton(
                    text = "Huỷ",
                    onClick = { badgeSpan = null },
                    primary = false,
                    small = true
                )
            }
        )
    }
}
