/** Full-screen image gallery matching TuiVoz web lightbox. */
package app.tuivoz.ui.components

import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.tuivoz.R
import app.tuivoz.TuiVozApp
import app.tuivoz.settings.rememberProxyImages
import app.tuivoz.core.Fmt
import app.tuivoz.stickers.ImageCodec
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Dimension
import coil3.size.Size as CoilSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

data class GalleryItem(
    val url: String,
    val filename: String = "",
    val attachmentId: Long = 0L,
    val width: Int = 0,
    val height: Int = 0
)

@Composable
fun GalleryOverlay(
    items: List<GalleryItem>,
    startIndex: Int,
    onDismiss: () -> Unit
) {
    if (items.isEmpty()) return
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val proxyImages = rememberProxyImages()
    val apiBase = TuiVozApp.graph.api.baseUrl
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val swipeThreshold = with(density) { 48.dp.toPx() }
    val touchSlop = with(density) { 8.dp.toPx() }
    val wideScreen = configuration.screenWidthDp > 640
    var index by remember(items, startIndex) {
        mutableStateOf(startIndex.coerceIn(0, items.size - 1))
    }
    val scaleState = remember(index) { mutableStateOf(1f) }
    val offsetState = remember(index) { mutableStateOf(Offset.Zero) }
    var downloadMenu by remember(index) { mutableStateOf(false) }
    var saved by remember(index) { mutableStateOf(false) }
    var lastTapTime by remember(index) { mutableStateOf(0L) }
    var lastTapPos by remember(index) { mutableStateOf(Offset.Zero) }
    val item = items[index]
    val displayUrl = remember(item.url, apiBase, proxyImages) {
        val normalized = Fmt.normalizeImageUrl(apiBase, item.url)
        if (Fmt.isDataImage(normalized)) normalized else Fmt.postImageUrl(apiBase, normalized, proxyImages)
    }
    val model by produceState<Any?>(initialValue = if (Fmt.isDataImage(displayUrl)) null else displayUrl, displayUrl) {
        value = if (Fmt.isDataImage(displayUrl)) {
            withContext(Dispatchers.IO) {
                try {
                    if (displayUrl.length <= 8 * 1024 * 1024) {
                        ImageCodec.decodeScaled(Base64.decode(Fmt.dataImageBase64(displayUrl), Base64.DEFAULT), 1920)
                    } else null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        } else {
            displayUrl
        }
    }
    val downloadSource = remember(item.url, apiBase) {
        if (Fmt.isDataImage(item.url)) item.url else Fmt.normalizeImageUrl(apiBase, item.url)
    }
    val move: (Int) -> Unit = { delta ->
        if (items.size > 1) index = (index + delta + items.size) % items.size
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Box(Modifier.fillMaxSize().background(Color(0xEB0A0E14))) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .padding(top = 56.dp, bottom = 44.dp)
            ) {
                val ready = model
                if (ready == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                    }
                } else {
                    val minScale = 1f
                    val maxScale = 6f
                    fun applyZoom(factor: Float) {
                        scaleState.value = (scaleState.value * factor).coerceIn(minScale, maxScale)
                        if (scaleState.value <= minScale) offsetState.value = Offset.Zero
                    }
                    val screenWidthPx = with(density) { configuration.screenWidthDp.dp.roundToPx().coerceAtLeast(1) }
                    val request = remember(context, ready, displayUrl, screenWidthPx) {
                        ImageRequest.Builder(context)
                            .data(ready)
                            .crossfade(false)
                            .apply {
                                if (!Fmt.isDataImage(displayUrl)) size(CoilSize(screenWidthPx, Dimension.Undefined))
                            }
                            .build()
                    }
                    val painter = rememberAsyncImagePainter(model = request, contentScale = ContentScale.Fit)
                    val state by painter.state.collectAsState()
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(index, swipeThreshold, touchSlop) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val downTime = down.uptimeMillis
                                    val downPos = down.position
                                    var totalDx = 0f
                                    var totalDy = 0f
                                    var moved = false
                                    var event: PointerEvent
                                    do {
                                        event = awaitPointerEvent()
                                        val pressed = event.changes.filter { it.pressed }
                                        if (pressed.size >= 2) {
                                            moved = true
                                            val zoom = event.calculateZoom()
                                            val pan = event.calculatePan()
                                            applyZoom(zoom)
                                            if (scaleState.value > 1f) {
                                                val max = 240f * density.density
                                                offsetState.value = Offset(
                                                    (offsetState.value.x + pan.x).coerceIn(-max, max),
                                                    (offsetState.value.y + pan.y).coerceIn(-max, max)
                                                )
                                            } else {
                                                offsetState.value = Offset.Zero
                                            }
                                            event.changes.forEach { it.consume() }
                                        } else if (pressed.size == 1) {
                                            val change = pressed.first()
                                            val delta = change.position - change.previousPosition
                                            if (scaleState.value > 1f) {
                                                moved = true
                                                val max = 240f * density.density
                                                offsetState.value = Offset(
                                                    (offsetState.value.x + delta.x).coerceIn(-max, max),
                                                    (offsetState.value.y + delta.y).coerceIn(-max, max)
                                                )
                                                change.consume()
                                            } else {
                                                totalDx += delta.x
                                                totalDy += delta.y
                                                if (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop) moved = true
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })
                                    if (!moved) {
                                        val upTime = event.changes.firstOrNull()?.uptimeMillis ?: downTime
                                        if (upTime - lastTapTime in 0..350L &&
                                            (downPos - lastTapPos).getDistance() < touchSlop * 2f
                                        ) {
                                            val next = if (scaleState.value > 1f) 1f else 2f
                                            scaleState.value = next
                                            if (next <= 1f) offsetState.value = Offset.Zero
                                            lastTapTime = 0L
                                        } else {
                                            lastTapTime = upTime
                                            lastTapPos = downPos
                                        }
                                    } else if (scaleState.value <= 1f &&
                                        abs(totalDx) > swipeThreshold && abs(totalDx) > abs(totalDy)
                                    ) {
                                        if (totalDx < 0f) move(1) else if (totalDx > 0f) move(-1)
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        when (val current = state) {
                            is AsyncImagePainter.State.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                            }
                            is AsyncImagePainter.State.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("Không tải được ảnh.", color = Color.White, fontSize = 14.sp)
                            }
                            is AsyncImagePainter.State.Success -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Image(
                                    painter = current.painter,
                                    contentDescription = item.filename,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            scaleX = scaleState.value
                                            scaleY = scaleState.value
                                            translationX = offsetState.value.x
                                            translationY = offsetState.value.y
                                        }
                                )
                            }
                            else -> Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
            if (wideScreen && items.size > 1) {
                GalleryCircleButton(
                    onClick = { move(-1) },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .systemBarsPadding()
                        .padding(start = 10.dp)
                ) {
                    Text("‹", color = Color.White, fontSize = 30.sp, lineHeight = 30.sp)
                }
                GalleryCircleButton(
                    onClick = { move(1) },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .systemBarsPadding()
                        .padding(end = 10.dp)
                ) {
                    Text("›", color = Color.White, fontSize = 30.sp, lineHeight = 30.sp)
                }
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .systemBarsPadding()
                    .padding(top = 12.dp, end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    GalleryCircleButton(
                        onClick = { downloadMenu = true },
                        enabled = true,
                        background = if (saved) Color(0xE6168043) else Color(0x1FFFFFFF)
                    ) {
                        Icon(
                            painter = painterResource(if (saved) R.drawable.ic_check else R.drawable.ic_download),
                            contentDescription = if (saved) "Đã tải ảnh" else "Tải ảnh",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    ImageActionsMenu(
                        expanded = downloadMenu,
                        onDismiss = { downloadMenu = false },
                        sourceUrl = downloadSource,
                        fileName = item.filename.ifBlank { "voz-image.png" },
                        shareTitle = item.filename
                    ) {
                        saved = true
                        scope.launch {
                            delay(1600)
                            saved = false
                        }
                    }
                }
                GalleryCircleButton(
                    onClick = {
                        val next = (scaleState.value / 1.5f).coerceAtLeast(1f)
                        scaleState.value = next
                        if (next <= 1f) offsetState.value = Offset.Zero
                    },
                    enabled = scaleState.value > 1f
                ) {
                    Text("−", color = Color.White, fontSize = 20.sp, lineHeight = 20.sp)
                }
                GalleryCircleButton(
                    onClick = { scaleState.value = (scaleState.value * 1.5f).coerceAtMost(6f) },
                    enabled = scaleState.value < 6f
                ) {
                    Text("+", color = Color.White, fontSize = 20.sp, lineHeight = 20.sp)
                }
                GalleryCircleButton(onClick = onDismiss) {
                    Text("×", color = Color.White, fontSize = 26.sp, lineHeight = 26.sp)
                }
            }
            if (items.size > 1) {
                Text(
                    text = "${index + 1} / ${items.size}",
                    color = Color(0xE6FFFFFF),
                    fontSize = 14.sp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .systemBarsPadding()
                        .padding(bottom = 14.dp)
                )
            }
        }
    }
}

@Composable
private fun GalleryCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    background: Color = Color(0x1FFFFFFF),
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .size(44.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(CircleShape)
            .background(background)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}
