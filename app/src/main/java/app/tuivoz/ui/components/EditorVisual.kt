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
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.DynamicDrawableSpan
import android.text.style.ImageSpan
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
import androidx.compose.runtime.collectAsState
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
import app.tuivoz.settings.typefaceFor
import app.tuivoz.stickers.ImageCodec
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val PLACEHOLDER_CHAR = '\uFFFC'
private const val MAX_PREVIEW_DIM = 1280

private val visualImageClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
}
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
        val clean = selected.replace(Regex("\\[/?[A-Za-z0-9=]+\\]"), "")
        onReplace(safeStart, safeEnd, clean, safeStart + clean.length)
    }
}

internal abstract class BbVisualSpan(protected val visualDrawable: Drawable) :
    DynamicDrawableSpan(DynamicDrawableSpan.ALIGN_BASELINE) {
    abstract val rawTag: String
    override fun getDrawable(): Drawable = visualDrawable
}

private data class SmilieToken(val range: IntRange, val code: String, val smilie: Smilie)

private data class VisualToken(
    val range: IntRange,
    val media: BbMediaTag? = null,
    val smilie: SmilieToken? = null,
    val raw: String
)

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
    return out.sortedBy { it.range.first }
}

private fun bbcodeOffsetForVisualIndex(editable: Editable, index: Int): Int {
    var offset = 0
    var i = 0
    val limit = index.coerceIn(0, editable.length)
    while (i < limit) {
        val span = editable.getSpans(i, i + 1, BbVisualSpan::class.java).firstOrNull()
        if (span != null && editable[i] == PLACEHOLDER_CHAR) {
            offset += span.rawTag.length
        } else {
            offset += 1
        }
        i++
    }
    return offset
}

private fun visualIndexForBbcodeOffset(bbcode: String, offset: Int, smilies: List<Smilie>): Int {
    val target = offset.coerceIn(0, bbcode.length)
    val matcher = SmilieMatcher(smilies)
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
        val spans = editable.getSpans(i, i + 1, BbVisualSpan::class.java)
        if (editable[i] == PLACEHOLDER_CHAR && spans.isNotEmpty()) {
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
                if (url.length > 16 * 1024 * 1024) return null
                Base64.decode(Fmt.dataImageBase64(url), Base64.DEFAULT)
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
                        response.body?.byteStream()?.use { stream ->
                            val maxBytes = 64L * 1024L * 1024L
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
        } ?: return null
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

private fun buildVisualContent(
    context: Context,
    bbcode: String,
    proxy: Boolean,
    placeholderColor: Int,
    attachments: Map<Long, Attachment>,
    smilies: List<Smilie>,
    smilieLoads: MutableList<() -> Unit>,
    onChanged: () -> Unit,
    isDisposed: () -> Boolean
): SpannableStringBuilder {
    val sb = SpannableStringBuilder()
    val apiBase = TuiVozApp.graph.api.baseUrl
    val matcher = SmilieMatcher(smilies)
    var last = 0
    for (token in visualTokens(bbcode, matcher)) {
        if (token.range.first > last) sb.append(bbcode.substring(last, token.range.first))
        val start = sb.length
        val media = token.media
        if (media != null) {
            val attachment = media.attachId?.let { attachments[it] }
            val keepRaw = media.kind == BbMediaKind.ATTACH && attachment != null && !attachment.isImage
            if (keepRaw) {
                sb.append(media.raw)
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
            if (smilieToken != null) {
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
        last = token.range.last + 1
    }
    if (last < bbcode.length) sb.append(bbcode.substring(last))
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
        setLineSpacing(0f, 1.5f)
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
    var updating = false
    @Volatile var editText: VisualEditText? = null
    @Volatile var disposed = false
}

@Composable
fun VisualEditor(
    bbcode: String,
    onValueChange: (String) -> Unit,
    controller: VisualEditorController,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    minHeight: Dp = 100.dp,
    attachments: Map<Long, Attachment> = emptyMap()
) {
    val tv = tvColors()
    val context = LocalContext.current
    val uiScale = LocalUiScale.current
    val fontName = LocalTuiVozFontName.current
    val settings by TuiVozApp.graph.settings.settings.collectAsState()
    val onValueChangeState = rememberUpdatedState(onValueChange)
    val state = remember { VisualEditorState() }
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

    fun emitVisual(editable: Editable) {
        val code = serializeVisual(editable)
        state.lastSerialized = code
        onValueChangeState.value(code)
    }

    DisposableEffect(controller) {
        state.disposed = false
        visualEditorStates.add(state)
        onDispose {
            state.disposed = true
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
                    setPadding((20 * density).roundToInt(), (10 * density).roundToInt(), (20 * density).roundToInt(), (30 * density).roundToInt())
                    hint = placeholder
                    setTextColor(tv.text.toArgb())
                    setHintTextColor(tv.dimmed.toArgb())
                    textSize = 15f * uiScale
                    typeface = typefaceFor(ctx, fontName) ?: Typeface.DEFAULT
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
                view.setAccentColors(tv.link.toArgb(), tv.contentBg.toArgb(), 0xFF0D2137.toInt())
                view.setOverlayScale(uiScale)
                if (state.lastSerialized != bbcode || state.lastSmilies !== smilies || state.lastAttachments != attachments || state.lastProxy != settings.proxyImages) {
                    state.updating = true
                    view.clearImageSelection()
                    val smilieLoads = ArrayList<() -> Unit>()
                    view.clearForReplacement()
                    val spanned = buildVisualContent(
                        context = context,
                        bbcode = bbcode,
                        proxy = settings.proxyImages,
                        placeholderColor = tv.surfaceRaised.toArgb(),
                        attachments = attachments,
                        smilies = smilies,
                        smilieLoads = smilieLoads,
                        onChanged = { state.editText?.rebuildTextLayout() },
                        isDisposed = { state.disposed }
                    )
                    view.setText(spanned)
                    if (!state.disposed) smilieLoads.forEach { it() }
                    state.lastSerialized = bbcode
                    state.lastSmilies = smilies
                    state.lastAttachments = attachments
                    state.lastProxy = settings.proxyImages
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
