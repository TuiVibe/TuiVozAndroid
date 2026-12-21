/** Editor picker dialogs for smilies and stickers. */
package app.tuivoz.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.settings.rememberProxyImages
import app.tuivoz.core.Smilie
import app.tuivoz.stickers.StickerImage

private fun Smilie.pickerUrl(): String =
    imageUrl2x.takeIf { it.startsWith("https://data.voz.vn/") } ?: imageUrl

private fun Smilie.pickerFallback(): String =
    if (pickerUrl() == imageUrl) "" else imageUrl

@Composable
private fun SmilieBitmap(url: String, fallbackUrl: String, sizeDp: Float) {
    val context = LocalContext.current.applicationContext
    val proxyImages = rememberProxyImages()
    val apiBase = TuiVozApp.graph.api.baseUrl
    val density = LocalDensity.current
    val px = with(density) { sizeDp.dp.roundToPx() }.coerceAtLeast(1)
    var bitmap by remember(url, fallbackUrl, proxyImages, apiBase, px) {
        mutableStateOf(SmilieCache.cached(url)?.let { scaledSmilieBitmap(it, px) })
    }
    LaunchedEffect(url, fallbackUrl, proxyImages, apiBase, px) {
        if (bitmap == null) {
            val loaded = SmilieCache.load(context.applicationContext, apiBase, url, fallbackUrl, proxyImages)
            bitmap = loaded?.let { scaledSmilieBitmap(it, px) }
        }
    }
    val ready = bitmap ?: return
    Image(
        bitmap = ready.asImageBitmap(),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier.size(sizeDp.dp)
    )
}

private fun scaledSmilieBitmap(bitmap: Bitmap, targetPx: Int): Bitmap {
    val maxDim = maxOf(bitmap.width, bitmap.height)
    if (maxDim <= targetPx || maxDim <= 0) return bitmap
    val ratio = targetPx.toFloat() / maxDim
    val width = maxOf(1, (bitmap.width * ratio).toInt())
    val height = maxOf(1, (bitmap.height * ratio).toInt())
    return try {
        Bitmap.createScaledBitmap(bitmap, width, height, true)
    } catch (_: Exception) {
        bitmap
    }
}

@Composable
fun SmiliePickerDialog(
    onDismiss: () -> Unit,
    onPick: (String) -> Unit
) {
    val tv = tvColors()
    val context = LocalContext.current.applicationContext
    var smilies by remember { mutableStateOf<List<Smilie>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        try {
            val loaded = TuiVozApp.graph.catalogs.smilies()
            SmilieCache.register(loaded)
            smilies = loaded
        } catch (_: Exception) { }
        loading = false
    }
    val shown = remember(smilies) { smilies.filter { it.imageUrl.startsWith("https://data.voz.vn/") && it.codes.isNotEmpty() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } },
        title = { Text("Emoji VOZ") },
        text = {
            Box(modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 340.dp)) {
                when {
                    loading -> Text(
                        "Đang tải emoji VOZ…",
                        color = tv.dimmed,
                        fontSize = 13.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                    shown.isEmpty() -> Text(
                        "Không tải được emoji VOZ.",
                        color = tv.dimmed,
                        fontSize = 13.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                    else -> {
                        val gridState = rememberLazyGridState()
                        val visibleIndexes by remember {
                            derivedStateOf { gridState.layoutInfo.visibleItemsInfo.map { it.index } }
                        }
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Adaptive(36.dp),
                            contentPadding = PaddingValues(2.dp),
                            horizontalArrangement = Arrangement.Start,
                            verticalArrangement = Arrangement.Top,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp)
                        ) {
                            items(shown) { smilie ->
                                val logicalWidth = smilie.width.takeIf { it > 0 } ?: 24
                                val logicalHeight = smilie.height.takeIf { it > 0 } ?: 24
                                val displayDp = minOf(maxOf(logicalWidth, logicalHeight), 32).coerceAtLeast(16).toFloat()
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clickable {
                                            smilie.codes.firstOrNull()?.let { onPick(it) }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    SmilieBitmap(
                                        url = smilie.pickerUrl(),
                                        fallbackUrl = smilie.pickerFallback(),
                                        sizeDp = displayDp
                                    )
                                }
                            }
                        }
                        LaunchedEffect(visibleIndexes, shown) {
                            val visibleSmilies = visibleIndexes.mapNotNull { shown.getOrNull(it) }
                            if (visibleSmilies.isNotEmpty()) {
                                val entries = visibleSmilies.map { SmilieCache.Entry(it.pickerUrl(), it.pickerFallback()) }
                                SmilieCache.prefetch(context, TuiVozApp.graph.api.baseUrl, entries, TuiVozApp.graph.settings.settings.value.proxyImages)
                            }
                        }
                    }
                }
            }
        }
    )
}

@Composable
fun StickerPickerDialog(
    onDismiss: () -> Unit,
    onPick: (StickerImage) -> Unit
) {
    val tv = tvColors()
    val store = TuiVozApp.graph.stickers
    val albums by store.albums.collectAsState()
    val recent by store.recent.collectAsState()
    var activeTab by remember { mutableStateOf(if (recent.isNotEmpty()) "recent" else albums.firstOrNull()?.id ?: "recent") }
    LaunchedEffect(albums, recent) {
        val keys = buildList {
            if (recent.isNotEmpty()) add("recent")
            albums.forEach { add(it.id) }
        }
        if (keys.isNotEmpty() && activeTab !in keys) activeTab = keys.first()
    }
    val images = if (activeTab == "recent") recent else albums.firstOrNull { it.id == activeTab }?.images ?: emptyList()
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } },
        title = { Text("Sticker") },
        text = {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (recent.isNotEmpty()) {
                        ChoiceChip("Gần đây (${recent.size})", activeTab == "recent") { activeTab = "recent" }
                    }
                    albums.forEach { album ->
                        ChoiceChip("${album.name} (${album.images.size})", activeTab == album.id) { activeTab = album.id }
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (images.isEmpty()) {
                    Text(
                        if (albums.isEmpty()) "Chưa có album sticker nào. Vào Cài đặt → Sticker để thêm album imgur hoặc tạo album mới."
                        else "Chưa có sticker nào.",
                        color = tv.dimmed,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(72.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)
                    ) {
                        items(images) { image ->
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .padding(4.dp)
                                    .clickable { onPick(image) },
                                contentAlignment = Alignment.Center
                            ) {
                                TvImage(
                                    url = image.base64 ?: image.url,
                                    contentDescription = "sticker",
                                    modifier = Modifier.size(64.dp),
                                    contentScale = ContentScale.Fit
                                )
                            }
                        }
                    }
                }
            }
        }
    )
}
