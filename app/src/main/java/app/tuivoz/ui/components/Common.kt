/** Shared TuiVoz-styled Compose components. */
package app.tuivoz.ui.components

import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.byValue
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.R
import app.tuivoz.TuiVozApp
import app.tuivoz.core.Fmt
import app.tuivoz.core.Pagination
import app.tuivoz.core.User
import app.tuivoz.settings.LocalTuiVozColors
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.settings.rememberDataSavingMode
import app.tuivoz.settings.rememberProxyImages
import app.tuivoz.settings.rememberStaticAvatars
import app.tuivoz.settings.rememberTempCacheKey
import app.tuivoz.stickers.ImageCodec
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Dimension
import coil3.size.Size as CoilSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun toast(context: android.content.Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

/** True when data saving is on, or auto mode is active (cellular 4G/5G or Android Data Saver). */
@Composable
fun rememberDataSavingState(): Boolean {
    val mode = rememberDataSavingMode()
    val auto by TuiVozApp.graph.dataSaving.autoActive.collectAsState()
    return when (mode) {
        "on" -> true
        "off" -> false
        else -> auto
    }
}

@Composable
fun rememberDataSaving(): Boolean = rememberDataSavingState()

fun openUrl(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        toast(context, "Không mở được liên kết.")
    }
}

/** Optional in-app link handler provided by the navigation root. */
val LocalLinkHandler = staticCompositionLocalOf<((String) -> Unit)?> { null }

/** True only while the hosting nav entry is the visible screen (hidden stack entries stay composed). */
val LocalScreenActive = staticCompositionLocalOf { true }

/** Height of the overlay top chrome (header rows + breadcrumbs), excluding status bar. */
val LocalTopChromeInset = compositionLocalOf { 0.dp }

@Composable
fun screenContentPadding(bottom: Dp = 40.dp): PaddingValues =
    PaddingValues(top = LocalTopChromeInset.current, bottom = bottom)

@Composable
fun rememberLinkHandler(): (String) -> Unit {
    val handler = LocalLinkHandler.current
    val context = LocalContext.current.applicationContext
    return remember(handler, context) {
        { url -> if (handler != null) handler(url) else openUrl(context, url) }
    }
}

fun parseHexColor(hex: String, fallback: Color): Color = try {
    Color(android.graphics.Color.parseColor(hex))
} catch (_: Exception) {
    fallback
}

private fun validHex(value: String, fallback: String): String =
    if (hexColorRe.matches(value)) value else fallback

private val hexColorRe = Regex("^#[\\da-fA-F]{3}([\\da-fA-F]{3})?$")

/** User banners/badges matching web userBadges.js. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun UserBadges(
    user: User?,
    modifier: Modifier = Modifier
) {
    val badges = user?.banners.orEmpty()
    if (badges.isEmpty()) return
    val uiScale = LocalUiScale.current
    androidx.compose.foundation.layout.FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        badges.forEach { badge ->
            val bgHex = if (badge.text.lowercase() == "tayto") "#dfe7f6" else validHex(badge.background, "#dfe7f6")
            val fgHex = validHex(badge.color, "#23497b")
            val bg = parseHexColor(bgHex, Color(0xFFDFE7F6))
            val fg = parseHexColor(fgHex, Color(0xFF23497B))
            val border = androidx.compose.ui.graphics.lerp(bg, fg, 0.2f)
            Box(
                modifier = Modifier
                    .background(bg, RoundedCornerShape(2.dp))
                    .border(1.dp, border, RoundedCornerShape(2.dp))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            ) {
                Text(
                    text = badge.text,
                    color = fg,
                    fontSize = (12 * uiScale).sp,
                    lineHeight = (18 * uiScale).sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun ReorderButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    fontSize: Int = 14
) {
    val tv = tvColors()
    Box(
        modifier = modifier
            .size(size)
            .background(tv.surface, RoundedCornerShape(3.dp))
            .border(1.dp, tv.border, RoundedCornerShape(3.dp))
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (enabled) tv.text else tv.text.copy(alpha = 0.4f),
            fontSize = fontSize.sp,
            lineHeight = fontSize.sp
        )
    }
}

@Composable
fun tvColors() = LocalTuiVozColors.current

@Composable
fun uiSp(value: Int) = (value * LocalUiScale.current).sp

/** Keeps a list's scroll position across back navigation and resets it when [resetKey] changes. */
@Composable
fun rememberRestorableListState(ready: Boolean, resetKey: String = "", restore: Boolean = true): LazyListState {
    val state = rememberLazyListState()
    var savedIndex by rememberSaveable { mutableStateOf(0) }
    var savedOffset by rememberSaveable { mutableStateOf(0) }
    var savedResetKey by rememberSaveable { mutableStateOf(resetKey) }
    var restored by remember { mutableStateOf(false) }
    LaunchedEffect(state, ready, resetKey, restore) {
        if (!ready) return@LaunchedEffect
        if (savedResetKey != resetKey) {
            savedResetKey = resetKey
            restored = true
            savedIndex = 0
            savedOffset = 0
            try { state.scrollToItem(0) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        } else if (!restored) {
            restored = true
            if (restore && (savedIndex > 0 || savedOffset > 0)) {
                try {
                    state.scrollToItem(savedIndex.coerceAtLeast(0), savedOffset.coerceAtLeast(0))
                } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            }
        }
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                savedIndex = index
                savedOffset = offset
            }
    }
    return state
}

@Composable
fun Block(
    title: String? = null,
    extra: String? = null,
    modifier: Modifier = Modifier,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val tv = tvColors()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(tv.contentBg)
    ) {
        if (title != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tv.blockHeaderBg)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    color = tv.blockHeaderFg,
                    fontSize = uiSp(19),
                    fontWeight = FontWeight.Normal,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (extra != null) {
                    Text(text = extra, color = tv.blockHeaderFg.copy(alpha = 0.9f), fontSize = uiSp(13))
                }
                if (headerAction != null) {
                    Spacer(Modifier.width(8.dp))
                    headerAction()
                }
            }
        }
        content()
    }
}

@Composable
fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    danger: Boolean = false,
    enabled: Boolean = true,
    small: Boolean = false
) {
    val tv = tvColors()
    if (primary) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.height(if (small) 27.dp else 34.dp),
            shape = RoundedCornerShape(4.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (danger) tv.dangerText else tv.blockHeaderBg,
                contentColor = if (danger) tv.onDark else if (tv.isDark) tv.blockHeaderFg else tv.onDark,
                disabledContainerColor = tv.surfaceRaised,
                disabledContentColor = tv.dimmed
            ),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = if (small) 9.dp else 13.dp)
        ) {
            Text(text, fontSize = uiSp(if (small) 13 else 14))
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.height(if (small) 27.dp else 34.dp),
            shape = RoundedCornerShape(4.dp),
            border = BorderStroke(1.dp, if (danger) tv.dangerBorder else tv.border),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = tv.surface,
                contentColor = if (danger) tv.dangerText else tv.link
            ),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = if (small) 9.dp else 13.dp)
        ) {
            Text(text, fontSize = uiSp(if (small) 13 else 14))
        }
    }
}

@Composable
fun TvHeaderButton(
    text: String,
    onClick: () -> Unit,
    danger: Boolean = false,
    enabled: Boolean = true
) {
    val tv = tvColors()
    Text(
        text = text,
        color = if (danger) Color(0xFFFFD0D0) else tv.blockHeaderFg,
        fontSize = uiSp(13),
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.White.copy(alpha = 0.14f))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = tvColors().navActive, strokeWidth = 3.dp)
    }
}

@Composable
fun ErrorBox(message: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    val tv = tvColors()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(12.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(tv.dangerBg)
            .border(1.dp, tv.dangerBorder, RoundedCornerShape(4.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_error_outline), contentDescription = null, tint = tv.dangerText, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(message, color = tv.dangerText, fontSize = uiSp(14))
        }
        if (onRetry != null) {
            Spacer(Modifier.height(8.dp))
            TvButton("Thử lại", onRetry, small = true, primary = false)
        }
    }
}

@Composable
fun EmptyBox(text: String, modifier: Modifier = Modifier) {
    val tv = tvColors()
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = tv.dimmed, fontSize = uiSp(14))
    }
}

@Composable
fun CachedAsyncImage(
    url: String,
    contentDescription: String? = null,
    model: Any = url,
    contentScale: ContentScale = ContentScale.Crop,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current.applicationContext
    val tempCacheKey = rememberTempCacheKey()
    val request = remember(model, tempCacheKey) {
        ImageRequest.Builder(context)
            .data(model)
            .size(CoilSize(Dimension.Undefined, Dimension.Undefined))
            .crossfade(true)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = contentScale,
        modifier = modifier
    )
}

@Composable
fun Avatar(user: User?, size: Dp = 36.dp, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val tv = tvColors()
    val dataSaving = rememberDataSavingState()
    val staticAvatars = rememberStaticAvatars()
    val rawUrl = Fmt.avatarUrl(user?.bestAvatar)
    val url = if (dataSaving && rawUrl != null) {
        val thumb = user?.avatarUrls?.get("s")
        Fmt.avatarUrl(thumb?.takeIf { it.isNotBlank() } ?: rawUrl)
    } else rawUrl
    val freeze = staticAvatars && !dataSaving && url != null
    val still by produceState<android.graphics.Bitmap?>(initialValue = null, url, freeze) {
        value = if (freeze) AvatarStatic.stillFor(url) else null
    }
    val click = onClick
    val clickMod = if (click != null) modifier.clickable { click() } else modifier
    Box(
        modifier = clickMod
            .size(size)
            .clip(CircleShape)
            .background(tv.surfaceRaised)
            .border(1.dp, tv.border, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (url != null) {
            CachedAsyncImage(
                url = url,
                model = still ?: url,
                contentDescription = user?.username,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape)
            )
        } else {
            Text(
                text = user?.username?.take(1)?.uppercase().orEmpty().ifBlank { "?" },
                color = tv.text,
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun TvImage(
    url: String?,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    if (url.isNullOrBlank()) return
    val context = LocalContext.current.applicationContext
    val proxyImages = rememberProxyImages()
    val apiBase = TuiVozApp.graph.api.baseUrl
    val resolved = remember(url, proxyImages, apiBase) {
        Fmt.imageSrc(apiBase, url, proxyImages)
    }
    if (resolved.isBlank()) return
    val isData = Fmt.isDataImage(resolved)
    val model by produceState<Any?>(initialValue = if (isData) null else resolved, resolved) {
        value = if (isData) {
            withContext(Dispatchers.IO) {
                try {
                    if (resolved.length <= 8 * 1024 * 1024) {
                        val bytes = Base64.decode(Fmt.dataImageBase64(resolved), Base64.DEFAULT)
                        ImageCodec.decodeScaled(bytes, 1280)
                    } else null
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        } else {
            resolved
        }
    }
    val ready = model ?: return
    CachedAsyncImage(
        url = resolved,
        model = ready,
        contentDescription = contentDescription,
        contentScale = contentScale,
        modifier = modifier
    )
}

@Composable
fun PaginationBar(
    pagination: Pagination,
    onPage: (Int) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    showScrollArm: Boolean = false,
    scrollArmed: Boolean = false,
    onScrollArm: (() -> Unit)? = null
) {
    val tv = tvColors()
    val scale = LocalUiScale.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val mobile = screenWidthDp <= 620
    val hideFar = screenWidthDp <= 400
    if (pagination.lastPage <= 1) return
    val current = pagination.currentPage
    val last = pagination.lastPage
    val pages = sortedSetOf<Int>()
    listOf(1, last, current, current - 1, current + 1, current - 2, current + 2)
        .forEach { if (it in 1..last) pages.add(it) }

    val navPadding = when {
        compact -> Modifier.padding(vertical = 6.dp)
        mobile -> Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
        else -> Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
    }
    Row(
        modifier = modifier.fillMaxWidth().then(navPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (current > 1) {
            PageChip("‹ Trước", onClick = { onPage(current - 1) }, mobile = mobile, bold = true)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            var prev = 0
            for (n in pages) {
                if (prev != 0 && n - prev > 1) {
                    PageJumpButton(lastPage = last, mobile = mobile, onGo = onPage)
                }
                val far = n != 1 && n != last && kotlin.math.abs(n - current) > 1
                if (!far || !hideFar) {
                    PageChip(n.toString(), active = n == current, onClick = { onPage(n) }, mobile = mobile)
                }
                prev = n
            }
        }
        if (current < last) {
            PageChip("Sau ›", onClick = { onPage(current + 1) }, mobile = mobile, bold = true)
        }
        if (showScrollArm && onScrollArm != null) {
            val minSize = if (mobile) 26.dp else 30.dp
            val hPad = if (mobile) 6.dp else 9.dp
            val vPad = if (mobile) 4.dp else 5.dp
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (scrollArmed) tv.blockHeaderBg else tv.surfaceAccent)
                    .clickable(enabled = !scrollArmed) { onScrollArm() }
                    .defaultMinSize(minWidth = minSize, minHeight = minSize)
                    .padding(horizontal = hPad, vertical = vPad),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "⇣",
                    color = if (scrollArmed) tv.onDark else if (tv.isDark) tv.text else tv.link,
                    fontSize = ((if (mobile) 13f else 14f) * scale).sp,
                    lineHeight = ((if (mobile) 18.2f else 19.6f) * scale).sp,
                    fontWeight = if (scrollArmed) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun PageChip(
    text: String,
    active: Boolean = false,
    onClick: () -> Unit,
    mobile: Boolean,
    bold: Boolean = false
) {
    val tv = tvColors()
    val scale = LocalUiScale.current
    val minSize = if (mobile) 26.dp else 30.dp
    val hPad = if (mobile) 6.dp else 9.dp
    val vPad = if (mobile) 4.dp else 5.dp
    val fontSize = (if (mobile) 13f else 14f) * scale
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(2.dp))
            .background(if (active) tv.blockHeaderBg else tv.surfaceAccent)
            .clickable(enabled = !active) { onClick() }
            .defaultMinSize(minWidth = minSize)
            .padding(horizontal = hPad, vertical = vPad),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (active) tv.onDark else if (tv.isDark) tv.text else tv.link,
            fontSize = fontSize.sp,
            lineHeight = (fontSize * 1.4f).sp,
            fontWeight = if (active || bold) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

@Composable
private fun PageJumpButton(lastPage: Int, mobile: Boolean, onGo: (Int) -> Unit) {
    val tv = tvColors()
    val scale = LocalUiScale.current
    val minSize = if (mobile) 26.dp else 30.dp
    val hPad = if (mobile) 6.dp else 9.dp
    val vPad = if (mobile) 4.dp else 5.dp
    val fontSize = (if (mobile) 13f else 14f) * scale
    var editing by remember { mutableStateOf(false) }
    val fieldState = rememberTextFieldState()
    if (!editing) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(2.dp))
                .background(tv.surfaceAccent)
                .clickable { editing = true }
                .defaultMinSize(minWidth = minSize)
                .padding(horizontal = hPad, vertical = vPad),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "…",
                color = if (tv.isDark) tv.text else tv.link,
                fontSize = fontSize.sp,
                lineHeight = (fontSize * 1.4f).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    } else {
        val focusRequester = remember { FocusRequester() }
        var hadFocus by remember { mutableStateOf(false) }
        val go = {
            val n = fieldState.text.toString().toIntOrNull()
            if (n != null) onGo(n.coerceIn(1, lastPage))
            editing = false
        }
        LaunchedEffect(Unit) { focusRequester.requestFocus() }
        Box(
            modifier = Modifier
                .width(62.dp)
                .height((fontSize * 1.4f + vPad.value * 2f).dp)
                .clip(RoundedCornerShape(2.dp))
                .background(tv.surface)
                .border(1.dp, tv.blockHeaderBg, RoundedCornerShape(2.dp))
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            BasicTextField(
                state = fieldState,
                lineLimits = TextFieldLineLimits.SingleLine,
                inputTransformation = InputTransformation.byValue { _, proposed ->
                    proposed.filter { ch -> ch.isDigit() }.take(7)
                },
                textStyle = TextStyle(
                    color = tv.text,
                    fontSize = fontSize.sp,
                    lineHeight = (fontSize * 1.4f).sp,
                    textAlign = TextAlign.Center
                ),
                cursorBrush = SolidColor(tv.link),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                onKeyboardAction = { _ -> go() },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged {
                        if (it.isFocused) hadFocus = true
                        else if (hadFocus) editing = false
                    }
            )
        }
    }
}

@Composable
fun DividerLine(modifier: Modifier = Modifier, color: Color? = null) {
    Box(modifier.fillMaxWidth().height(1.dp).background(color ?: tvColors().borderFaint))
}

@Composable
fun DashedDividerLine(modifier: Modifier = Modifier, color: Color? = null) {
    val lineColor = color ?: tvColors().borderFaint
    Canvas(modifier.fillMaxWidth().height(1.dp)) {
        val stroke = 1.dp.toPx()
        drawLine(
            color = lineColor,
            start = Offset(0f, size.height / 2f),
            end = Offset(size.width, size.height / 2f),
            strokeWidth = stroke,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()), 0f)
        )
    }
}

data class BreadcrumbItem(
    val label: String,
    val onClick: (() -> Unit)? = null
)

@Composable
fun BreadcrumbTrail(
    items: List<BreadcrumbItem>,
    modifier: Modifier = Modifier,
    merged: Boolean = false
) {
    val tv = tvColors()
    val lineHeight = if (merged) 15.sp else 21.sp
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        items.forEachIndexed { index, crumb ->
            if (index > 0) {
                Text(" › ", color = tv.chromeDimmed, fontSize = 14.sp, lineHeight = lineHeight)
            }
            val onClick = crumb.onClick
            Text(
                crumb.label,
                color = tv.navFg,
                fontSize = 14.sp,
                lineHeight = lineHeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (onClick != null) Modifier.clickable { onClick() } else Modifier
            )
        }
    }
}
