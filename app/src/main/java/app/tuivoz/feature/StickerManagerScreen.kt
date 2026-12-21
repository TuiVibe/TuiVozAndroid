/** Web-style sticker album manager (albums, inline forms, recent, album editor). */
package app.tuivoz.feature

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.R
import app.tuivoz.core.AppGraph
import app.tuivoz.files.PickTextFilesResult
import app.tuivoz.files.PickedTextFile
import app.tuivoz.files.SaveTextFileResult
import app.tuivoz.files.rememberPickTextFiles
import app.tuivoz.files.rememberSaveTextFile
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.stickers.ImgurImport
import app.tuivoz.stickers.StickerAlbum
import app.tuivoz.stickers.StickerImage
import app.tuivoz.stickers.StickerLocal
import app.tuivoz.stickers.StickerRules
import app.tuivoz.ui.components.ReorderButton
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvImage
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

private val whitespaceRe = Regex("\\s+")
private val albumFileNameBadRe = Regex("[^a-zA-Z0-9\\u00C0-\\u1EF9]")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StickerManagerPanel(graph: AppGraph) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val albums by graph.stickers.albums.collectAsState()
    val recent by graph.stickers.recent.collectAsState()

    var activeForm by remember { mutableStateOf<String?>(null) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var imgurName by remember { mutableStateOf("") }
    var imgurLink by remember { mutableStateOf("") }
    var imgurError by remember { mutableStateOf<String?>(null) }
    var imgurProgress by remember { mutableStateOf("") }
    var imgurBusy by remember { mutableStateOf(false) }

    var localName by remember { mutableStateOf("") }
    var localUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var localError by remember { mutableStateOf<String?>(null) }
    var localProgress by remember { mutableStateOf("") }
    var localBusy by remember { mutableStateOf(false) }

    var importFiles by remember { mutableStateOf<List<PickedTextFile>>(emptyList()) }
    var importText by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }
    var importProgress by remember { mutableStateOf("") }
    var importBusy by remember { mutableStateOf(false) }

    var deleteTarget by remember { mutableStateOf<StickerAlbum?>(null) }
    var confirmDeleteSelected by remember { mutableStateOf(false) }
    var confirmClearRecent by remember { mutableStateOf(false) }
    var editingAlbumId by remember { mutableStateOf<String?>(null) }
    var editName by remember { mutableStateOf("") }
    var editImages by remember { mutableStateOf<List<StickerImage>>(emptyList()) }
    var editError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            activeForm = null
            selectedIds = emptySet()
            imgurName = ""
            imgurLink = ""
            imgurError = null
            imgurProgress = ""
            localName = ""
            localUris = emptyList()
            localError = null
            localProgress = ""
            importFiles = emptyList()
            importText = ""
            importError = null
            importProgress = ""
            editingAlbumId = null
            editName = ""
            editImages = emptyList()
            editError = null
            deleteTarget = null
            confirmDeleteSelected = false
            confirmClearRecent = false
        }
    }

    val localPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            localUris = uris
            localError = null
        }
    }

    val importPicker = rememberPickTextFiles { result ->
        when (result) {
            is PickTextFilesResult.Success -> {
                importFiles = result.files
                importError = result.errors.firstOrNull()?.let { "❌ $it" }
            }
            is PickTextFilesResult.Error -> importError = "❌ ${result.message}"
            PickTextFilesResult.Cancelled -> Unit
        }
    }

    val saveExport = rememberSaveTextFile { result ->
        when (result) {
            is SaveTextFileResult.Success -> toast(context, "Đã xuất album")
            is SaveTextFileResult.Error -> toast(context, result.message)
            SaveTextFileResult.Cancelled -> Unit
        }
    }

    fun clearEditor() {
        editingAlbumId = null
        editName = ""
        editImages = emptyList()
        editError = null
    }

    fun openEditor(album: StickerAlbum) {
        editingAlbumId = album.id
        editName = album.name
        editImages = album.images
        editError = null
    }

    fun saveEdit(album: StickerAlbum) {
        val name = editName.replace(whitespaceRe, " ").trim().take(StickerRules.MAX_NAME)
        if (name.isEmpty()) {
            editError = "Tên album không được để trống."
            return
        }
        if (editImages.isEmpty()) {
            editError = "Album cần ít nhất một hình ảnh. Dùng nút thùng rác ở danh sách để xoá cả album."
            return
        }
        val updated = album.copy(
            name = name,
            images = editImages,
            preview = editImages.first().base64 ?: editImages.first().url
        )
        val clean = StickerRules.normalizeAlbum(StickerRules.toJson(updated))
        if (clean == null) {
            editError = "Album không hợp lệ."
            return
        }
        graph.stickers.updateAlbum(clean)
        clearEditor()
        toast(context, "Đã lưu album")
    }

    fun exportAlbum(album: StickerAlbum) {
        val payload = JSONObject()
            .put("version", "1.3")
            .put("exportDate", Instant.now().toString())
            .put("addOnly", true)
            .put("albums", JSONArray().put(StickerRules.toJson(album)))
            .toString(2)
        val safe = album.name.replace(albumFileNameBadRe, "_").take(30).ifBlank { "album" }
        saveExport("voz-sticker-album-$safe.json", payload)
    }

    fun submitImgur() {
        if (imgurBusy) return
        val name = imgurName.trim()
        val link = imgurLink.trim()
        imgurError = null
        if (name.isBlank()) {
            imgurError = "Nhập tên album."
            return
        }
        if (link.isBlank()) {
            imgurError = "Nhập URL album imgur."
            return
        }
        imgurBusy = true
        imgurProgress = "Đang nhập album imgur…"
        scope.launch {
            try {
                val album = withContext(Dispatchers.IO) { ImgurImport.importAlbum(graph.api, name, link) }
                val saved = graph.stickers.addAlbum(album)
                if (saved == null) {
                    imgurError = "Tối đa ${StickerRules.MAX_ALBUMS} album."
                    imgurProgress = ""
                    return@launch
                }
                imgurProgress = "✅ Đã lưu ${saved.images.size} hình ảnh."
                toast(context, "Đã thêm album \"${saved.name}\"")
                imgurName = ""
                imgurLink = ""
                delay(1200)
                if (activeForm == "imgur") activeForm = null
                imgurProgress = ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                imgurError = "❌ ${e.message ?: "Import imgur thất bại."}"
                imgurProgress = ""
            } finally {
                imgurBusy = false
            }
        }
    }

    fun submitLocal() {
        if (localBusy) return
        val name = localName.trim().take(StickerRules.MAX_NAME)
        val uris = localUris
        localError = null
        if (name.isBlank()) {
            localError = "Nhập tên album."
            return
        }
        if (uris.isEmpty()) {
            localError = "❌ Chọn ít nhất một tệp hình ảnh."
            return
        }
        localBusy = true
        localProgress = ""
        scope.launch {
            try {
                val images = ArrayList<StickerImage>()
                var failed = 0
                uris.forEachIndexed { index, uri ->
                    localProgress = "⬇️ ${index + 1}/${uris.size}"
                    try {
                        val data = withContext(Dispatchers.IO) { StickerLocal.imageFileToBase64(context, uri) }
                        images.add(StickerImage(data, data))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed += 1
                    }
                }
                if (images.isEmpty()) {
                    localError = "❌ Không đọc được hình ảnh nào."
                    localProgress = ""
                    return@launch
                }
                val album = StickerAlbum(
                    id = StickerRules.makeId(),
                    name = name,
                    type = "pikvn",
                    preview = images.first().base64 ?: images.first().url,
                    images = images,
                    savedAt = System.currentTimeMillis().toString()
                )
                val saved = graph.stickers.addAlbum(album)
                if (saved == null) {
                    localError = "❌ Tối đa ${StickerRules.MAX_ALBUMS} album."
                    localProgress = ""
                    return@launch
                }
                localProgress = "✅ Đã lưu ${images.size} hình ảnh" + if (failed > 0) " ($failed lỗi)" else ""
                toast(context, "Đã thêm album \"${saved.name}\"")
                localName = ""
                localUris = emptyList()
                delay(1200)
                if (activeForm == "local") activeForm = null
                localProgress = ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                localError = "❌ ${e.message ?: "Không tạo được album."}"
                localProgress = ""
            } finally {
                localBusy = false
            }
        }
    }

    fun submitImport() {
        if (importBusy) return
        importError = null
        val files = importFiles
        val pasted = importText.trim()
        if (files.isEmpty() && pasted.isBlank()) {
            importError = "❌ Chọn tệp .json hoặc dán JSON vào ô bên dưới."
            return
        }
        importBusy = true
        importProgress = ""
        scope.launch {
            try {
                val applied = ArrayList<String>()
                var failed = 0
                files.forEachIndexed { index, file ->
                    importProgress = "📥 ${index + 1}/${files.size}"
                    try {
                        applied.add(importStickerJson(graph, file.text))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed += 1
                        importError = "❌ ${file.name}: ${e.message ?: "Tệp không hợp lệ."}"
                    }
                }
                if (files.isEmpty() && pasted.isNotBlank()) {
                    try {
                        applied.add(importStickerJson(graph, pasted))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed += 1
                        importError = "❌ JSON dán: ${e.message ?: "JSON không hợp lệ."}"
                    }
                }
                if (applied.isNotEmpty()) {
                    importProgress = "✅ Đã nhập: " + applied.joinToString(" · ") + if (failed > 0) " ($failed tệp lỗi)" else ""
                    toast(context, "Đã nhập album từ JSON")
                    importFiles = emptyList()
                    importText = ""
                    delay(1500)
                    if (activeForm == "import") activeForm = null
                    importProgress = ""
                } else {
                    importProgress = ""
                }
            } finally {
                importBusy = false
            }
        }
    }

    val editingAlbum = albums.firstOrNull { it.id == editingAlbumId }

    Column(Modifier.fillMaxWidth()) {
        Text(
            "${albums.size} album",
            color = tv.dimmed,
            fontSize = (13 * uiScale).sp,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        Text(
            buildAnnotatedString {
                append("Album sticker dùng trong nút ")
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Sticker") }
                append(" ở thanh công cụ soạn thảo. Thêm album từ imgur (tải ảnh về máy dưới dạng base64) hoặc tạo album từ ảnh tự chọn.")
            },
            color = tv.dimmed,
            fontSize = (12 * uiScale).sp,
            lineHeight = (18 * uiScale).sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
        )

        if (albums.isEmpty()) {
            Text(
                "Chưa có album nào. Thêm album imgur hoặc tạo album từ ảnh bên dưới.",
                color = tv.dimmed,
                fontSize = (14 * uiScale).sp,
                lineHeight = (21 * uiScale).sp,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(bottom = 12.dp),
                userScrollEnabled = albums.size > 8
            ) {
                itemsIndexed(albums, key = { _, album -> album.id }, contentType = { _, _ -> "sticker-album" }) { index, album ->
                    StickerAlbumRow(
                        album = album,
                        index = index,
                        lastIndex = albums.lastIndex,
                        selected = album.id in selectedIds,
                        onSelect = { checked ->
                            selectedIds = if (checked) selectedIds + album.id else selectedIds - album.id
                        },
                        onMove = { offset -> graph.stickers.moveAlbum(album.id, index + offset) },
                        onEdit = { openEditor(album) },
                        onExport = { exportAlbum(album) },
                        onDelete = { deleteTarget = album }
                    )
                    Box(Modifier.fillMaxWidth().height(1.dp).background(tv.border))
                }
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TvButton(
                text = "+ Thêm album imgur",
                onClick = {
                    activeForm = if (activeForm == "imgur") null else "imgur"
                    imgurError = null
                }
            )
            TvButton(
                text = "+ Tạo album từ ảnh",
                onClick = {
                    activeForm = if (activeForm == "local") null else "local"
                    localError = null
                },
                primary = false
            )
            TvButton(
                text = "📥 Nhập album từ JSON",
                onClick = {
                    activeForm = if (activeForm == "import") null else "import"
                    importError = null
                },
                primary = false
            )
            TvButton(
                text = "Xoá album đã chọn",
                onClick = {
                    if (selectedIds.isEmpty()) {
                        toast(context, "Chọn album cần xoá trước.")
                    } else {
                        confirmDeleteSelected = true
                    }
                },
                primary = false,
                danger = true
            )
        }

        if (activeForm == "imgur") {
            StickerFormBox {
                TvTextField(
                    value = imgurName,
                    onValueChange = { imgurName = it.take(StickerRules.MAX_NAME); imgurError = null },
                    label = "Tên album",
                    placeholder = "Ví dụ: Pepe",
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(Modifier.height(12.dp))
                TvTextField(
                    value = imgurLink,
                    onValueChange = { imgurLink = it.take(500); imgurError = null },
                    label = "URL album imgur",
                    placeholder = "https://imgur.com/a/liverpool-emoticons-saitlzr",
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Hỗ trợ cả https://imgur.com/a/saitlzr và https://imgur.com/a/liverpool-emoticons-saitlzr.",
                    color = tv.dimmed,
                    fontSize = (12 * uiScale).sp,
                    lineHeight = (18 * uiScale).sp
                )
                StickerFormError(imgurError)
                StickerProgress(imgurProgress)
                StickerFormActions(
                    primaryText = if (imgurBusy) "Đang tải…" else "Lưu & tải hình ảnh",
                    onPrimary = { submitImgur() },
                    enabled = !imgurBusy,
                    onCancel = {
                        imgurName = ""
                        imgurLink = ""
                        imgurError = null
                        imgurProgress = ""
                        activeForm = null
                    }
                )
            }
            Spacer(Modifier.height(16.dp))
        }

        if (activeForm == "local") {
            StickerFormBox {
                TvTextField(
                    value = localName,
                    onValueChange = { localName = it.take(StickerRules.MAX_NAME); localError = null },
                    label = "Tên album",
                    placeholder = "Ví dụ: Pepe Collection",
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Hình ảnh",
                    color = tv.text,
                    fontSize = (14 * uiScale).sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tv.surface, RoundedCornerShape(4.dp))
                        .border(1.dp, tv.border, RoundedCornerShape(4.dp))
                        .clickable { localPicker.launch("image/*") }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        if (localUris.isEmpty()) "Chọn hình ảnh…" else "${localUris.size} tệp đã chọn",
                        color = if (localUris.isEmpty()) tv.dimmed else tv.text,
                        fontSize = (15 * uiScale).sp
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Ảnh được thu nhỏ tối đa 400px và lưu base64 trên trình duyệt này.",
                    color = tv.dimmed,
                    fontSize = (12 * uiScale).sp,
                    lineHeight = (18 * uiScale).sp
                )
                StickerFormError(localError)
                StickerProgress(localProgress)
                StickerFormActions(
                    primaryText = if (localBusy) "Đang xử lý…" else "Tạo album",
                    onPrimary = { submitLocal() },
                    enabled = !localBusy,
                    onCancel = {
                        localName = ""
                        localUris = emptyList()
                        localError = null
                        localProgress = ""
                        activeForm = null
                    }
                )
            }
            Spacer(Modifier.height(16.dp))
        }

        if (activeForm == "import") {
            StickerFormBox {
                Text(
                    buildAnnotatedString {
                        append("Nhập tệp ")
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(".json") }
                        append(" xuất từ đây hoặc từ userscript (file một album có ")
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("addOnly") }
                        append(" chỉ ")
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("thêm") }
                        append(" album mới, bỏ qua album trùng tên). File sao lưu đầy đủ sẽ thay thế toàn bộ album và sticker gần đây.")
                    },
                    color = tv.dimmed,
                    fontSize = (12 * uiScale).sp,
                    lineHeight = (18 * uiScale).sp
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Tệp JSON",
                    color = tv.text,
                    fontSize = (14 * uiScale).sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tv.surface, RoundedCornerShape(4.dp))
                        .border(1.dp, tv.border, RoundedCornerShape(4.dp))
                        .clickable { importPicker() }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        if (importFiles.isEmpty()) "Chọn tệp JSON…" else "${importFiles.size} tệp đã chọn",
                        color = if (importFiles.isEmpty()) tv.dimmed else tv.text,
                        fontSize = (15 * uiScale).sp
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Hoặc dán JSON trực tiếp:",
                    color = tv.dimmed,
                    fontSize = (12 * uiScale).sp,
                    lineHeight = (18 * uiScale).sp
                )
                Spacer(Modifier.height(8.dp))
                TvTextField(
                    value = importText,
                    onValueChange = { importText = it; importError = null },
                    modifier = Modifier.fillMaxWidth(),
                    minHeight = 130.dp,
                    monospace = true
                )
                StickerFormError(importError)
                StickerProgress(importProgress)
                StickerFormActions(
                    primaryText = if (importBusy) "Đang nhập…" else "Nhập album",
                    onPrimary = { submitImport() },
                    enabled = !importBusy,
                    onCancel = {
                        importFiles = emptyList()
                        importText = ""
                        importError = null
                        importProgress = ""
                        activeForm = null
                    }
                )
            }
            Spacer(Modifier.height(16.dp))
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Sticker gần đây",
                color = tv.text,
                fontSize = (14 * uiScale).sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                " · ${recent.size}/${StickerRules.MAX_RECENT}",
                color = tv.dimmed,
                fontSize = (14 * uiScale).sp
            )
        }
        if (recent.isEmpty()) {
            Text(
                "Chưa có sticker gần đây.",
                color = tv.dimmed,
                fontSize = (14 * uiScale).sp,
                modifier = Modifier.padding(top = 6.dp, bottom = 10.dp)
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(46.dp),
                modifier = Modifier.fillMaxWidth().heightIn(max = 160.dp).padding(top = 6.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                userScrollEnabled = recent.size > 18
            ) {
                gridItemsIndexed(recent, key = { index, image -> "$index-${image.url}" }, contentType = { _, _ -> "recent-sticker" }) { _, image ->
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .background(tv.quoteBg, RoundedCornerShape(4.dp))
                            .border(1.dp, tv.border, RoundedCornerShape(4.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        TvImage(
                            url = image.base64 ?: image.url,
                            contentDescription = image.url,
                            modifier = Modifier.fillMaxSize().padding(2.dp),
                            contentScale = ContentScale.Fit
                        )
                    }
                }
            }
        }
        TvButton(
            text = "Xoá hết gần đây",
            onClick = { confirmClearRecent = true },
            primary = false,
            danger = true
        )
    }

    if (editingAlbum != null) {
        AlertDialog(
            onDismissRequest = { clearEditor() },
            title = {
                Text(
                    "Sửa album sticker",
                    color = tv.text,
                    fontSize = (18 * uiScale).sp,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    TvTextField(
                        value = editName,
                        onValueChange = { editName = it.take(StickerRules.MAX_NAME); editError = null },
                        label = "Tên album",
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Hình ảnh",
                            color = tv.text,
                            fontSize = (14 * uiScale).sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .background(tv.link, RoundedCornerShape(12.dp))
                                .padding(horizontal = 9.dp, vertical = 1.dp)
                        ) {
                            Text(
                                "${editImages.size} hình ảnh",
                                color = Color.White,
                                fontSize = (11 * uiScale).sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Kéo thả sticker hoặc dùng nút ↑/↓ trên mobile để đổi thứ tự trong bảng chọn sticker.",
                        color = tv.dimmed,
                        fontSize = (12 * uiScale).sp,
                        lineHeight = (18 * uiScale).sp
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(110.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        userScrollEnabled = editImages.size > 6
                    ) {
                        gridItemsIndexed(editImages, key = { _, image -> image.url }, contentType = { _, _ -> "album-editor-image" }) { idx, image ->
                            AlbumEditorCell(
                                image = image,
                                index = idx,
                                count = editImages.size,
                                onRemove = {
                                    editImages = editImages.filterIndexed { i, _ -> i != idx }
                                    editError = null
                                },
                                onMove = { offset ->
                                    val target = idx + offset
                                    if (target in editImages.indices) {
                                        val list = editImages.toMutableList()
                                        val moved = list.removeAt(idx)
                                        list.add(target, moved)
                                        editImages = list
                                        editError = null
                                    }
                                }
                            )
                        }
                    }
                    StickerFormError(editError)
                }
            },
            confirmButton = {
                TvButton(
                    text = "Lưu thay đổi",
                    onClick = { saveEdit(editingAlbum) },
                    small = true
                )
            },
            dismissButton = {
                TvButton(
                    text = "Huỷ",
                    onClick = { clearEditor() },
                    primary = false,
                    small = true
                )
            }
        )
    }

    deleteTarget?.let { album ->
        val extra = if (album.type == "pikvn") {
            "\n\nẢnh đã tải lên máy chủ sẽ không bị xoá, chỉ dữ liệu album trong trình duyệt bị xoá."
        } else {
            ""
        }
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Xoá album", color = tv.text) },
            text = { Text("Xoá album \"${album.name}\"?$extra", color = tv.text) },
            confirmButton = {
                TvButton(
                    text = "Xoá",
                    onClick = {
                        graph.stickers.removeAlbum(album.id)
                        selectedIds = selectedIds - album.id
                        deleteTarget = null
                        toast(context, "Đã xoá album")
                    },
                    primary = false,
                    danger = true,
                    small = true
                )
            },
            dismissButton = {
                TvButton(
                    text = "Huỷ",
                    onClick = { deleteTarget = null },
                    primary = false,
                    small = true
                )
            }
        )
    }

    if (confirmDeleteSelected) {
        val ids = selectedIds
        val selected = albums.filter { it.id in ids }
        val pikvn = selected.count { it.type == "pikvn" }
        val warning = if (pikvn > 0) {
            "\n\n$pikvn album pikvn: ảnh trên máy chủ vẫn còn, chỉ xoá dữ liệu album."
        } else {
            ""
        }
        AlertDialog(
            onDismissRequest = { confirmDeleteSelected = false },
            title = { Text("Xoá album", color = tv.text) },
            text = { Text("Xoá ${ids.size} album? Không thể hoàn tác.$warning", color = tv.text) },
            confirmButton = {
                TvButton(
                    text = "Xoá",
                    onClick = {
                        graph.stickers.removeAlbums(ids)
                        selectedIds = emptySet()
                        confirmDeleteSelected = false
                        toast(context, "Đã xoá ${ids.size} album")
                    },
                    primary = false,
                    danger = true,
                    small = true
                )
            },
            dismissButton = {
                TvButton(
                    text = "Huỷ",
                    onClick = { confirmDeleteSelected = false },
                    primary = false,
                    small = true
                )
            }
        )
    }

    if (confirmClearRecent) {
        AlertDialog(
            onDismissRequest = { confirmClearRecent = false },
            title = { Text("Xoá sticker gần đây", color = tv.text) },
            text = { Text("Xoá toàn bộ sticker gần đây?", color = tv.text) },
            confirmButton = {
                TvButton(
                    text = "Xoá",
                    onClick = {
                        graph.stickers.clearRecent()
                        confirmClearRecent = false
                        toast(context, "Đã xoá sticker gần đây")
                    },
                    primary = false,
                    danger = true,
                    small = true
                )
            },
            dismissButton = {
                TvButton(
                    text = "Huỷ",
                    onClick = { confirmClearRecent = false },
                    primary = false,
                    small = true
                )
            }
        )
    }
}

@Composable
private fun StickerAlbumRow(
    album: StickerAlbum,
    index: Int,
    lastIndex: Int,
    selected: Boolean,
    onSelect: (Boolean) -> Unit,
    onMove: (Int) -> Unit,
    onEdit: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            "${index + 1}",
            color = tv.dimmed,
            fontSize = (12 * uiScale).sp,
            textAlign = TextAlign.End,
            modifier = Modifier.width(16.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ReorderButton("↑", enabled = index > 0, onClick = { onMove(-1) }, size = 26.dp, fontSize = 13)
            ReorderButton("↓", enabled = index < lastIndex, onClick = { onMove(1) }, size = 26.dp, fontSize = 13)
        }
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(tv.quoteBg, RoundedCornerShape(3.dp))
                .border(1.dp, tv.border, RoundedCornerShape(3.dp)),
            contentAlignment = Alignment.Center
        ) {
            TvImage(
                url = album.preview,
                contentDescription = album.name,
                modifier = Modifier.fillMaxSize().padding(1.dp),
                contentScale = ContentScale.Fit
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                album.name,
                color = tv.link,
                fontSize = (14 * uiScale).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${album.images.size} hình · ",
                    color = tv.dimmed,
                    fontSize = (12 * uiScale).sp
                )
                Text(
                    album.type,
                    color = Color.White,
                    fontSize = (11 * uiScale).sp,
                    modifier = Modifier
                        .background(
                            if (album.type == "imgur") Color(0xFF4CAF50) else Color(0xFFFF6B6B),
                            RoundedCornerShape(3.dp)
                        )
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
        SelectionCheckbox(checked = selected, onCheckedChange = onSelect)
        AlbumIconButton(R.drawable.ic_edit, "Đổi tên", tv.link, onEdit)
        AlbumIconButton(R.drawable.ic_download, "Xuất album", tv.link, onExport)
        AlbumIconButton(R.drawable.ic_ed_img, "Xem/sửa hình ảnh", tv.link, onEdit)
        AlbumIconButton(R.drawable.ic_delete, "Xoá album", tv.dangerText, onDelete)
    }
}

@Composable
private fun SelectionCheckbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val tv = tvColors()
    Box(
        modifier = Modifier.size(22.dp).clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .background(if (checked) tv.link else tv.surface, RoundedCornerShape(2.dp))
                .border(1.dp, if (checked) tv.link else tv.dimmed, RoundedCornerShape(2.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Text(
                    "✓",
                    color = Color.White,
                    fontSize = 10.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun AlbumIconButton(iconRes: Int, contentDescription: String, tint: Color, onClick: () -> Unit) {
    val tv = tvColors()
    val danger = tint == tv.dangerText
    Box(
        modifier = Modifier
            .size(26.dp)
            .background(tv.surface, RoundedCornerShape(3.dp))
            .border(1.dp, if (danger) tv.dangerBorder else tv.border, RoundedCornerShape(3.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
private fun StickerFormBox(content: @Composable () -> Unit) {
    val tv = tvColors()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tv.quoteBg, RoundedCornerShape(4.dp))
            .border(1.dp, tv.border, RoundedCornerShape(4.dp))
            .padding(12.dp)
    ) {
        content()
    }
}

@Composable
private fun StickerFormError(message: String?) {
    if (!message.isNullOrBlank()) {
        val tv = tvColors()
        val uiScale = LocalUiScale.current
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 10.dp)
                .background(tv.dangerBg, RoundedCornerShape(4.dp))
                .border(1.dp, tv.dangerBorder, RoundedCornerShape(4.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Text(message, color = tv.dangerText, fontSize = (14 * uiScale).sp, lineHeight = (21 * uiScale).sp)
        }
    }
}

@Composable
private fun StickerProgress(message: String) {
    if (message.isNotBlank()) {
        val tv = tvColors()
        val uiScale = LocalUiScale.current
        Text(
            message,
            color = tv.link,
            fontSize = (13 * uiScale).sp,
            modifier = Modifier.padding(vertical = 6.dp)
        )
    }
}

@Composable
private fun StickerFormActions(
    primaryText: String,
    onPrimary: () -> Unit,
    enabled: Boolean,
    onCancel: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TvButton(
            text = primaryText,
            onClick = onPrimary,
            enabled = enabled,
            modifier = Modifier.weight(1f)
        )
        TvButton(
            text = "Huỷ",
            onClick = onCancel,
            primary = false,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun AlbumEditorCell(
    image: StickerImage,
    index: Int,
    count: Int,
    onRemove: () -> Unit,
    onMove: (Int) -> Unit
) {
    val tv = tvColors()
    Box(
        modifier = Modifier
            .width(84.dp)
            .height(84.dp)
            .background(tv.quoteBg, RoundedCornerShape(5.dp))
            .border(2.dp, tv.border, RoundedCornerShape(5.dp))
            .padding(6.dp),
        contentAlignment = Alignment.Center
    ) {
        TvImage(
            url = image.base64 ?: image.url,
            contentDescription = "sticker ${index + 1}",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .background(tv.link, RoundedCornerShape(9.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp)
        ) {
            Text(
                "${index + 1}",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(20.dp)
                .clip(CircleShape)
                .background(tv.dangerText)
                .clickable { onRemove() },
            contentAlignment = Alignment.Center
        ) {
            Text("✕", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Row(
            modifier = Modifier.align(Alignment.BottomEnd),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            ReorderButton("↑", enabled = index > 0, onClick = { onMove(-1) }, size = 22.dp, fontSize = 12)
            ReorderButton("↓", enabled = index < count - 1, onClick = { onMove(1) }, size = 22.dp, fontSize = 12)
        }
    }
}

private fun importStickerJson(graph: AppGraph, text: String): String {
    if (text.isBlank()) throw IllegalArgumentException("Tệp JSON rỗng.")
    val root = try {
        JSONObject(text)
    } catch (_: Exception) {
        throw IllegalArgumentException("JSON không hợp lệ.")
    }
    val settingsObj = root.optJSONObject("settings")
    val albumArr = root.optJSONArray("albums") ?: settingsObj?.optJSONArray("albums")
    val recentArr = root.optJSONArray("recent") ?: settingsObj?.optJSONArray("recent")
    val addOnly = root.optBoolean("addOnly", false) || settingsObj?.optBoolean("addOnly", false) == true
    if (albumArr != null) {
        val albums = StickerRules.parseAlbums(albumArr)
        if (addOnly) {
            val names = graph.stickers.albums.value.map { it.name }.toMutableSet()
            var added = 0
            var skipped = 0
            albums.forEach { album ->
                if (names.contains(album.name)) {
                    skipped += 1
                } else {
                    val saved = graph.stickers.addAlbum(album)
                    if (saved != null) {
                        names.add(saved.name)
                        added += 1
                    } else {
                        skipped += 1
                    }
                }
            }
            return "thêm $added album (bỏ qua $skipped trùng tên)"
        }
        graph.stickers.restoreAlbums(albums, addOnly = false)
        var message = "${albums.size} album"
        if (recentArr != null) {
            val recents = StickerRules.parseImages(recentArr)
            graph.stickers.restoreRecent(recents, addOnly = false)
            message += " · ${recents.size} gần đây"
        }
        return message
    }
    val album = StickerRules.normalizeAlbum(root)
        ?: throw IllegalArgumentException("Album không hợp lệ: cần tên và ít nhất một hình ảnh.")
    val saved = graph.stickers.addAlbum(album)
        ?: throw IllegalStateException("Không thêm được album (tối đa ${StickerRules.MAX_ALBUMS} album).")
    return saved.name
}
