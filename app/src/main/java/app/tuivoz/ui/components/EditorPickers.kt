/** Editor picker dialogs for smilies and stickers. */
package app.tuivoz.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.core.Smilie
import app.tuivoz.stickers.StickerImage

private val QUICK_EMOJIS = listOf(
    "😀", "😂", "😅", "😍", "😎", "🤔", "😢", "😡",
    "👍", "👎", "❤️", "🔥", "🎉", "👀", "🤣", "🥲"
)

@Composable
fun SmiliePickerDialog(
    onDismiss: () -> Unit,
    onPick: (String) -> Unit
) {
    val tv = tvColors()
    var smilies by remember { mutableStateOf<List<Smilie>>(emptyList()) }
    LaunchedEffect(Unit) {
        try { smilies = TuiVozApp.graph.catalogs.smilies() } catch (_: Exception) { }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } },
        title = { Text("Smilies") },
        text = {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QUICK_EMOJIS.forEach { emoji ->
                        Text(
                            emoji,
                            fontSize = 24.sp,
                            modifier = Modifier.clickable { onPick(emoji) }.padding(6.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(42.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp)
                ) {
                    items(smilies) { smilie ->
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clickable {
                                    smilie.codes.firstOrNull()?.let { onPick(it) }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            TvImage(
                                url = smilie.imageUrl,
                                contentDescription = smilie.title,
                                modifier = Modifier.size(32.dp),
                                contentScale = ContentScale.Fit
                            )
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
