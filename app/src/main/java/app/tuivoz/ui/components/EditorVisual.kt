/** Web-style visual BBCode editor with inline images and image resizer. */
package app.tuivoz.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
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
import app.tuivoz.core.Fmt
import app.tuivoz.settings.LocalTuiVozFontName
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.settings.typefaceFor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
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
private val visualBitmapCache = ConcurrentHashMap<String, Bitmap>()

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

private fun bbcodeOffsetForVisualIndex(editable: Editable, index: Int): Int {
    var offset = 0
    var i = 0
    val limit = index.coerceIn(0, editable.length)
    while (i < limit) {
        val span = editable.getSpans(i, i + 1, BbImageSpan::class.java).firstOrNull()
        if (span != null && editable[i] == PLACEHOLDER_CHAR) {
            offset += span.rawTag.length
        } else {
            offset += 1
        }
        i++
    }
    return offset
}

private fun visualIndexForBbcodeOffset(bbcode: String, offset: Int): Int {
    val target = offset.coerceIn(0, bbcode.length)
    var visual = 0
    var last = 0
    for (tag in BbCode.imageTags(bbcode)) {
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
        val spans = editable.getSpans(i, i + 1, BbImageSpan::class.java)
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
    private val onChanged: () -> Unit,
    initialWidthDp: Int?,
    initialHeightDp: Int?
) : Drawable() {
    private var targetWidthDp: Int? = initialWidthDp
    private var targetHeightDp: Int? = initialHeightDp
    private var loaded: Drawable? = null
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

    fun setTargetSize(widthDp: Int?, heightDp: Int?) {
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
                wDp = targetWidthDp!!.coerceAtLeast(16)
                hDp = targetHeightDp!!.coerceAtLeast(1)
            }
            targetWidthDp != null -> {
                wDp = targetWidthDp!!.coerceAtLeast(16)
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
        val key = if (url.startsWith("data:image/")) url else Fmt.imageSrc(apiBase, url, proxy)
        val cached = visualBitmapCache[key]
        if (cached != null && !cached.isRecycled) {
            loaded = BitmapDrawable(context.resources, cached)
            updateBounds()
            return
        }
        Thread {
            val bitmap = decodeBitmap(key)
            if (bitmap != null) {
                if (visualBitmapCache.size > 48) visualBitmapCache.clear()
                visualBitmapCache[key] = bitmap
                visualMainHandler.post {
                    loaded = BitmapDrawable(context.resources, bitmap)
                    updateBounds()
                    onChanged()
                }
            }
        }.start()
    }

    private fun decodeBitmap(key: String): Bitmap? {
        val bytes = try {
            if (url.startsWith("data:image/")) {
                val encoded = url.substringAfter(",", "")
                Base64.decode(encoded, Base64.DEFAULT)
            } else {
                val request = Request.Builder().url(key).header("Accept", "image/*").build()
                visualImageClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return null
                    response.body?.bytes()
                }
            }
        } catch (_: Exception) {
            return null
        } ?: return null
        if (bytes.isEmpty()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_PREVIEW_DIM) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Exception) {
            null
        }
    }

    override fun draw(canvas: Canvas) {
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
    val url: String,
    var widthDp: Int?,
    var heightDp: Int?,
    var rawTag: String,
    val imageDrawable: VisualImageDrawable
) : ImageSpan(imageDrawable, DynamicDrawableSpan.ALIGN_BASELINE) {
    val aspect: Float get() = imageDrawable.aspect
    val displayWidthDp: Int get() = imageDrawable.displayWidthDp
    val displayHeightDp: Int get() = imageDrawable.displayHeightDp

    fun updateSize(widthDp: Int, heightDp: Int?) {
        this.widthDp = widthDp
        this.heightDp = heightDp
        rawTag = BbCode.imageBbcode(url, widthDp, heightDp)
        imageDrawable.setTargetSize(widthDp, heightDp)
    }
}

private fun buildVisualContent(
    context: Context,
    bbcode: String,
    proxy: Boolean,
    placeholderColor: Int,
    onChanged: () -> Unit
): SpannableStringBuilder {
    val sb = SpannableStringBuilder()
    val tags = BbCode.imageTags(bbcode)
    val apiBase = TuiVozApp.graph.api.baseUrl
    var last = 0
    for (tag in tags) {
        if (tag.range.first > last) sb.append(bbcode.substring(last, tag.range.first))
        val drawable = VisualImageDrawable(
            context = context,
            url = tag.url,
            apiBase = apiBase,
            proxy = proxy,
            placeholderColor = placeholderColor,
            onChanged = onChanged,
            initialWidthDp = tag.width,
            initialHeightDp = tag.height
        )
        val span = BbImageSpan(tag.url, tag.width, tag.height, tag.raw, drawable)
        val start = sb.length
        sb.append(PLACEHOLDER_CHAR)
        sb.setSpan(span, start, start + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        last = tag.range.last + 1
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
    var updating = false
    var editText: EditText? = null
}

@Composable
fun VisualEditor(
    bbcode: String,
    onValueChange: (String) -> Unit,
    controller: VisualEditorController,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    minHeight: Dp = 100.dp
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
    val density = LocalDensity.current.density

    fun emitVisual(editable: Editable) {
        val code = serializeVisual(editable)
        state.lastSerialized = code
        onValueChangeState.value(code)
    }

    DisposableEffect(controller) {
        onDispose {
            controller.editText = null
            state.editText = null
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
                        val editable = text
                        if (editable != null) emitVisual(editable)
                    }
                    onBadgeClick = { span ->
                        badgeSpan = span
                        resizeWidth = span.displayWidthDp.toString()
                        resizeError = null
                    }
                    addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                        override fun afterTextChanged(s: Editable?) {
                            if (suppressTextEvents || state.updating || s == null) return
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
                if (state.lastSerialized != bbcode) {
                    state.updating = true
                    view.clearImageSelection()
                    val spanned = buildVisualContent(
                        context = context,
                        bbcode = bbcode,
                        proxy = settings.proxyImages,
                        placeholderColor = tv.surfaceRaised.toArgb(),
                        onChanged = { view.rebuildTextLayout() }
                    )
                    view.setText(spanned)
                    state.lastSerialized = bbcode
                    val pending = controller.pendingCursorOffset
                    controller.pendingCursorOffset = null
                    val index = if (pending != null) {
                        visualIndexForBbcodeOffset(bbcode, pending)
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
