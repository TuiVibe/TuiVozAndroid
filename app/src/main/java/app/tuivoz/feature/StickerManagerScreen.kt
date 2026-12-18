/** Sticker album manager screen (albums, recent, imgur import, pik upload). */
package app.tuivoz.feature

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.stickers.ImgurImport
import app.tuivoz.stickers.PikUploader
import app.tuivoz.stickers.StickerAlbum
import app.tuivoz.stickers.StickerImage
import app.tuivoz.stickers.StickerRules
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.DividerLine
import app.tuivoz.ui.components.EmptyBox
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvHeaderButton
import app.tuivoz.ui.components.TvImage
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun StickerManagerScreen() {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val context = LocalContext.current
    val graph = TuiVozApp.graph
    val scope = rememberCoroutineScope()
    val albums by graph.stickers.albums.collectAsState()
    val recent by graph.stickers.recent.collectAsState()

    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var showImgur by remember { mutableStateOf(false) }
    var imgurName by remember { mutableStateOf("") }
    var imgurLink by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<StickerAlbum?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<StickerAlbum?>(null) }
    var newAlbumName by remember { mutableStateOf<String?>(null) }
    var addImagesTarget by remember { mutableStateOf<StickerAlbum?>(null) }
    var showImportJson by remember { mutableStateOf(false) }
    var importJsonText by remember { mutableStateOf("") }
    var showCreateName by remember { mutableStateOf(false) }
    var createAlbumName by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris: List<Uri> ->
        if (uris.isEmpty()) {
            newAlbumName = null
            addImagesTarget = null
            return@rememberLauncherForActivityResult
        }
        val createName = newAlbumName
        val target = addImagesTarget
        newAlbumName = null
        addImagesTarget = null
        scope.launch {
            busy = true
            try {
                val uploaded = ArrayList<StickerImage>()
                uris.forEachIndexed { index, uri ->
                    status = "Đang tải ảnh ${index + 1}/${uris.size} lên pik.vn…"
                    val (bytes, format, filename) = withContext(Dispatchers.IO) { PikUploader.prepare(context, uri) }
                    val res = withContext(Dispatchers.IO) { PikUploader.upload(graph.api, bytes, format, filename) }
                    uploaded.add(StickerImage(res.url, null, res.deleteUrl.ifBlank { null }))
                }
                if (createName != null && uploaded.isNotEmpty()) {
                    graph.stickers.addAlbum(
                        StickerAlbum(
                            id = StickerRules.makeId(),
                            name = createName.trim().take(StickerRules.MAX_NAME).ifBlank { "Album" },
                            type = "pikvn",
                            preview = uploaded.first().url,
                            images = uploaded,
                            savedAt = System.currentTimeMillis().toString()
                        )
                    )
                } else if (target != null && uploaded.isNotEmpty()) {
                    graph.stickers.setAlbumImages(target.id, target.images + uploaded)
                }
                status = "Đã thêm ${uploaded.size} ảnh."
            } catch (e: Exception) {
                status = e.message ?: "Tải ảnh thất bại."
                toast(context, status)
            } finally {
                busy = false
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = PaddingValues(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Block(title = "Quản lý sticker", extra = "${albums.size} album · ${recent.size} gần đây") {
                Column(Modifier.padding(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TvButton("+ Album Imgur", onClick = { showImgur = true }, small = true)
                        TvButton("+ Tạo album từ ảnh", onClick = {
                            showCreateName = true
                        }, primary = false, small = true)
                        TvButton("Nhập JSON", onClick = { showImportJson = true }, primary = false, small = true)
                    }
                    if (status.isNotBlank()) {
                        Text(status, color = tv.dimmed, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                    if (busy) Text("Đang xử lý…", color = tv.navActive, fontSize = 12.sp)
                }
            }
        }
        item {
            Block(title = "Album") {
                Column {
                    if (albums.isEmpty()) EmptyBox("Chưa có album nào. Thêm album imgur hoặc tạo album từ ảnh.")
                    albums.forEachIndexed { index, album ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TvImage(
                                url = album.preview,
                                contentDescription = album.name,
                                modifier = Modifier.size(46.dp).background(tv.surfaceRaised, RoundedCornerShape(3.dp)),
                                contentScale = androidx.compose.ui.layout.ContentScale.Fit
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(album.name, color = tv.text, fontSize = (14 * uiScale).sp)
                                Text("${album.images.size} hình · ${album.type}", color = tv.dimmed, fontSize = (11 * uiScale).sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Row {
                                    Text("↑", color = if (index > 0) tv.link else tv.dimmed, modifier = Modifier.clickable(enabled = index > 0) {
                                        graph.stickers.moveAlbum(album.id, index - 1)
                                    }.padding(4.dp))
                                    Text("↓", color = if (index < albums.lastIndex) tv.link else tv.dimmed, modifier = Modifier.clickable(enabled = index < albums.lastIndex) {
                                        graph.stickers.moveAlbum(album.id, index + 1)
                                    }.padding(4.dp))
                                }
                                Row {
                                    Text("Sửa", color = tv.link, fontSize = 11.sp, modifier = Modifier.clickable {
                                        renameTarget = album
                                        renameText = album.name
                                    }.padding(3.dp))
                                    Text("Ảnh", color = tv.link, fontSize = 11.sp, modifier = Modifier.clickable {
                                        addImagesTarget = album
                                        picker.launch("image/*")
                                    }.padding(3.dp))
                                    Text("Xuất", color = tv.link, fontSize = 11.sp, modifier = Modifier.clickable {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("sticker-album", StickerRules.toJson(album).toString()))
                                        toast(context, "Đã copy JSON album.")
                                    }.padding(3.dp))
                                    Text("Xoá", color = tv.dangerText, fontSize = 11.sp, modifier = Modifier.clickable {
                                        deleteTarget = album
                                    }.padding(3.dp))
                                }
                            }
                        }
                        if (index != albums.lastIndex) DividerLine()
                    }
                }
            }
        }
        item {
            Block(title = "Sticker gần đây", headerAction = {
                if (recent.isNotEmpty()) {
                    TvHeaderButton("Xoá hết", onClick = { graph.stickers.clearRecent() }, danger = true)
                }
            }) {
                if (recent.isEmpty()) {
                    EmptyBox("Chưa có sticker gần đây.")
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(64.dp),
                        modifier = Modifier.fillMaxWidth().height(220.dp).padding(8.dp)
                    ) {
                        items(recent) { image ->
                            Box(
                                modifier = Modifier.size(64.dp).padding(4.dp).clickable {
                                    graph.stickers.removeRecent(image.url)
                                },
                                contentAlignment = Alignment.Center
                            ) {
                                TvImage(
                                    url = image.base64 ?: image.url,
                                    contentDescription = "sticker",
                                    modifier = Modifier.size(56.dp),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Fit
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showImgur) {
        AlertDialog(
            onDismissRequest = { showImgur = false },
            title = { Text("Thêm album Imgur") },
            text = {
                Column {
                    TvTextField(
                        value = imgurName,
                        onValueChange = { imgurName = it },
                        label = "Tên album",
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    TvTextField(
                        value = imgurLink,
                        onValueChange = { imgurLink = it },
                        label = "Link album imgur",
                        placeholder = "https://imgur.com/a/ALBUMID",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (imgurLink.isBlank() || busy) return@TextButton
                    scope.launch {
                        busy = true
                        status = "Đang nhập album imgur…"
                        try {
                            val album = withContext(Dispatchers.IO) { ImgurImport.importAlbum(graph.api, imgurName, imgurLink.trim()) }
                            graph.stickers.addAlbum(album)
                            status = "Đã thêm album ${album.name} (${album.images.size} ảnh)."
                            showImgur = false
                            imgurName = ""
                            imgurLink = ""
                        } catch (e: Exception) {
                            status = e.message ?: "Import imgur thất bại."
                            toast(context, status)
                        } finally {
                            busy = false
                        }
                    }
                }, enabled = !busy) { Text("Nhập album") }
            },
            dismissButton = { TextButton(onClick = { showImgur = false }) { Text("Huỷ") } }
        )
    }

    if (renameTarget != null) {
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Đổi tên album") },
            text = {
                TvTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(StickerRules.MAX_NAME) },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = renameTarget ?: return@TextButton
                    graph.stickers.renameAlbum(target.id, renameText)
                    renameTarget = null
                }) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Huỷ") } }
        )
    }

    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Xoá album") },
            text = { Text("Xoá album “${deleteTarget?.name.orEmpty()}”?", color = tv.text) },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget?.let { graph.stickers.removeAlbum(it.id) }
                    deleteTarget = null
                }) { Text("Xoá", color = tv.dangerText) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Huỷ") } }
        )
    }

    if (showCreateName) {
        AlertDialog(
            onDismissRequest = { showCreateName = false },
            title = { Text("Tạo album từ ảnh") },
            text = {
                TvTextField(
                    value = createAlbumName,
                    onValueChange = { createAlbumName = it.take(StickerRules.MAX_NAME) },
                    label = "Tên album",
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (createAlbumName.isBlank()) return@TextButton
                    newAlbumName = createAlbumName.trim()
                    showCreateName = false
                    picker.launch("image/*")
                }) { Text("Chọn ảnh") }
            },
            dismissButton = { TextButton(onClick = { showCreateName = false }) { Text("Huỷ") } }
        )
    }

    if (showImportJson) {
        AlertDialog(
            onDismissRequest = { showImportJson = false },
            title = { Text("Nhập JSON album") },
            text = {
                TvTextField(
                    value = importJsonText,
                    onValueChange = { importJsonText = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "{\"name\":\"...\",\"images\":[...]}",
                    minHeight = 160.dp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        val obj = org.json.JSONObject(importJsonText)
                        val album = StickerRules.normalizeAlbum(obj)
                        if (album == null) throw IllegalArgumentException("Album không hợp lệ.")
                        graph.stickers.addAlbum(album)
                        showImportJson = false
                        importJsonText = ""
                        toast(context, "Đã nhập album ${album.name}.")
                    } catch (e: Exception) {
                        toast(context, e.message ?: "JSON không hợp lệ.")
                    }
                }) { Text("Nhập") }
            },
            dismissButton = { TextButton(onClick = { showImportJson = false }) { Text("Huỷ") } }
        )
    }
}
