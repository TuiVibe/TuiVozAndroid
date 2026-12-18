/** BBCode editor matching TuiVoz web toolbar, smilies, stickers, and attachments. */
package app.tuivoz.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.tuivoz.R
import app.tuivoz.TuiVozApp
import app.tuivoz.bbcode.BbCode
import app.tuivoz.bbcode.BbImageTag
import app.tuivoz.core.int
import app.tuivoz.core.obj
import app.tuivoz.core.str
import app.tuivoz.settings.LocalTuiVozFontFamily
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.stickers.PikUploader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class UploadedAttachment(
    val attachmentId: Long,
    val filename: String,
    val key: String
)

@Composable
private fun EditorToolButton(
    iconRes: Int,
    description: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val tv = tvColors()
    Box(
        modifier = Modifier
            .size(width = 30.dp, height = 32.dp)
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(4.dp))
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = description,
            tint = if (enabled) tv.editorButtonFg else tv.editorButtonFg.copy(alpha = 0.35f),
            modifier = Modifier.size(width = 24.dp, height = 16.dp)
        )
    }
}

@Composable
private fun EditorMenuButton(
    iconRes: Int,
    description: String,
    content: @Composable (dismiss: () -> Unit) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box {
        EditorToolButton(iconRes, description) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            content { open = false }
        }
    }
}

@Composable
private fun EditorMenuItem(text: String, onClick: () -> Unit) {
    val tv = tvColors()
    DropdownMenuItem(
        text = { Text(text, color = tv.text, fontSize = 14.sp) },
        onClick = onClick
    )
}

@Composable
fun RichEditor(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Nội dung (BBCode)…",
    attachmentContext: Map<String, Long>? = null,
    onAttachmentKeyChange: (String?) -> Unit = {},
    onSubmit: (() -> Unit)? = null,
    submitLabel: String = "Gửi",
    sending: Boolean = false,
    minLines: Int = 4,
    showAttach: Boolean = true
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = TuiVozApp.graph.api
    var tfv by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    var attachmentKey by remember { mutableStateOf<String?>(null) }
    var uploading by remember { mutableStateOf(false) }
    var uploadingImages by remember { mutableStateOf(false) }
    var imageUploadStatus by remember { mutableStateOf("") }
    val attachments = remember { mutableStateListOf<UploadedAttachment>() }
    var showSmilies by remember { mutableStateOf(false) }
    var showStickers by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(value.contains("[IMG", ignoreCase = true)) }
    var resizeTarget by remember { mutableStateOf<BbImageTag?>(null) }
    var resizeWidth by remember { mutableStateOf("") }
    var resizeError by remember { mutableStateOf<String?>(null) }
    val history = remember { mutableStateListOf(value) }
    var historyPos by remember { mutableStateOf(0) }

    LaunchedEffect(value) {
        if (value != tfv.text) {
            tfv = TextFieldValue(value, TextRange(value.length))
            if (history.lastOrNull() != value) {
                history.add(value)
                historyPos = history.lastIndex
            }
        }
    }

    fun emit(next: TextFieldValue, record: Boolean = true) {
        tfv = next
        onValueChange(next.text)
        if (record && history.getOrNull(historyPos) != next.text) {
            while (history.size > historyPos + 1) history.removeAt(history.lastIndex)
            history.add(next.text)
            if (history.size > 100) history.removeAt(0)
            historyPos = history.lastIndex
        }
    }

    fun undo() {
        if (historyPos <= 0) return
        historyPos -= 1
        val next = history[historyPos]
        tfv = TextFieldValue(next, TextRange(next.length))
        onValueChange(next)
    }

    fun redo() {
        if (historyPos >= history.lastIndex) return
        historyPos += 1
        val next = history[historyPos]
        tfv = TextFieldValue(next, TextRange(next.length))
        onValueChange(next)
    }

    fun insertAtCursor(text: String) {
        val start = tfv.selection.start.coerceIn(0, tfv.text.length)
        val end = tfv.selection.end.coerceIn(0, tfv.text.length)
        val next = tfv.text.substring(0, start) + text + tfv.text.substring(end)
        val caret = start + text.length
        emit(TextFieldValue(next, TextRange(caret)))
    }

    fun wrap(open: String, close: String, hint: String) {
        val start = tfv.selection.min.coerceIn(0, tfv.text.length)
        val end = tfv.selection.max.coerceIn(0, tfv.text.length)
        val selected = tfv.text.substring(start, end).ifBlank { hint }
        val next = tfv.text.substring(0, start) + open + selected + close + tfv.text.substring(end)
        val caret = start + open.length + selected.length + close.length
        emit(TextFieldValue(next, TextRange(caret)))
    }

    fun clearSelectionFormat() {
        val start = tfv.selection.min.coerceIn(0, tfv.text.length)
        val end = tfv.selection.max.coerceIn(0, tfv.text.length)
        if (start == end) return
        val selected = tfv.text.substring(start, end)
        val clean = selected.replace(Regex("\\[/?[A-Za-z0-9=]+\\]"), "")
        val next = tfv.text.substring(0, start) + clean + tfv.text.substring(end)
        emit(TextFieldValue(next, TextRange(start + clean.length)))
    }

    fun uploadImages(uris: List<Uri>) {
        if (uris.isEmpty() || uploadingImages) return
        scope.launch {
            uploadingImages = true
            val urls = ArrayList<String>()
            try {
                uris.forEachIndexed { index, uri ->
                    imageUploadStatus = "Đang tải ảnh… ${index + 1}/${uris.size}"
                    try {
                        val (bytes, format, filename) = withContext(Dispatchers.IO) {
                            PikUploader.prepare(context, uri)
                        }
                        val uploaded = withContext(Dispatchers.IO) {
                            PikUploader.upload(api, bytes, format, filename)
                        }
                        urls.add(uploaded.url)
                    } catch (e: Exception) {
                        toast(context, e.message ?: "Tải ảnh thất bại.")
                    }
                }
                if (urls.isNotEmpty()) {
                    insertAtCursor(urls.joinToString("\n") { BbCode.imageBbcode(it) })
                    showPreview = true
                }
            } finally {
                uploadingImages = false
                imageUploadStatus = ""
            }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) uploadImages(uris)
    }
    val imagePermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_IMAGES
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    val imagePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[imagePermission] == true || result.values.any { it }) {
            imagePicker.launch("image/*")
        } else {
            toast(context, "Cần quyền truy cập ảnh để chọn ảnh.")
        }
    }
    fun launchGallery() {
        val granted = ContextCompat.checkSelfPermission(context, imagePermission) == PackageManager.PERMISSION_GRANTED
        if (granted) imagePicker.launch("image/*") else imagePermissionLauncher.launch(arrayOf(imagePermission))
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ctx = attachmentContext ?: run {
            toast(context, "Thiếu ngữ cảnh đính kèm.")
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            uploading = true
            try {
                val key = attachmentKey ?: withContext(Dispatchers.IO) {
                    val data = api.attachmentKey(ctx)
                    data.str("key").ifBlank { data.str("attachment_key") }
                }
                if (key.isBlank()) throw IllegalStateException("Không tạo được upload key.")
                attachmentKey = key
                onAttachmentKeyChange(key)
                val (filename, mime, bytes) = withContext(Dispatchers.IO) { readFile(context, uri) }
                val res = withContext(Dispatchers.IO) { api.uploadAttachment(key, filename, mime, bytes) }
                val att = res.obj("attachment") ?: res
                val id = att.int("attachment_id").toLong()
                if (id <= 0L) throw IllegalStateException("Không đọc được attachment_id.")
                attachments.add(UploadedAttachment(id, att.str("filename").ifBlank { filename }, key))
                insertAtCursor("\n${BbCode.attachmentBbcode(id)}\n")
                toast(context, "Đã tải lên $filename")
            } catch (e: Exception) {
                toast(context, e.message ?: "Tải tệp thất bại.")
            } finally {
                uploading = false
            }
        }
    }

    val editorMinHeight = when {
        minLines <= 4 -> 100.dp
        minLines <= 5 -> 140.dp
        else -> 190.dp
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(tv.editorBg, RoundedCornerShape(4.dp))
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 3.dp, end = 3.dp, top = 2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EditorToolButton(R.drawable.ic_ed_bold, "Đậm") { wrap("[B]", "[/B]", "chữ đậm") }
                EditorToolButton(R.drawable.ic_ed_italic, "Nghiêng") { wrap("[I]", "[/I]", "chữ nghiêng") }
                EditorMenuButton(R.drawable.ic_ed_more, "Thêm định dạng chữ") { dismiss ->
                    EditorMenuItem("Gạch chân") { dismiss(); wrap("[U]", "[/U]", "gạch chân") }
                    EditorMenuItem("Gạch ngang") { dismiss(); wrap("[S]", "[/S]", "gạch ngang") }
                    EditorMenuItem("Danh sách") { dismiss(); wrap("[LIST]\n[*]", "\n[/LIST]", "mục") }
                    EditorMenuItem("Danh sách số") { dismiss(); wrap("[LIST=1]\n[*]", "\n[/LIST]", "mục") }
                    EditorMenuItem("Xoá định dạng đoạn chọn") { dismiss(); clearSelectionFormat() }
                }
                EditorToolButton(R.drawable.ic_ed_url, "Liên kết") { wrap("[URL]", "[/URL]", "https://") }
                EditorToolButton(R.drawable.ic_ed_img, "Tải ảnh lên", enabled = !uploadingImages) { launchGallery() }
                EditorMenuButton(R.drawable.ic_ed_more, "Thêm nội dung") { dismiss ->
                    EditorMenuItem("Ảnh từ URL") { dismiss(); wrap("[IMG]", "[/IMG]", "https://") }
                    EditorMenuItem("Media từ URL") { dismiss(); wrap("[MEDIA=youtube]", "[/MEDIA]", "https://") }
                    EditorMenuItem("Mã nguồn") { dismiss(); wrap("[CODE]", "[/CODE]", "mã") }
                    EditorMenuItem("Mã trong dòng") { dismiss(); wrap("[ICODE]", "[/ICODE]", "mã") }
                    EditorMenuItem("Spoiler trong dòng") { dismiss(); wrap("[ISPOILER]", "[/ISPOILER]", "nội dung ẩn") }
                    EditorMenuItem("Bảng") { dismiss(); insertAtCursor("\n[TABLE]\n[TR][TD][/TD][/TR]\n[/TABLE]\n") }
                    EditorMenuItem("Đường kẻ") { dismiss(); insertAtCursor("\n[HR][/HR]\n") }
                }
                EditorToolButton(R.drawable.ic_ed_quote, "Trích dẫn") { wrap("[QUOTE]\n", "\n[/QUOTE]", "trích dẫn") }
                EditorToolButton(R.drawable.ic_ed_spoiler, "Spoiler") { wrap("[SPOILER=\"Spoiler\"]", "[/SPOILER]", "nội dung ẩn") }
                EditorToolButton(R.drawable.ic_ed_smilies, "Emoji") { showSmilies = true }
                EditorToolButton(R.drawable.ic_ed_stickers, "Sticker") { showStickers = true }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.weight(1f))
                EditorToolButton(R.drawable.ic_ed_undo, "Hoàn tác", enabled = historyPos > 0) { undo() }
                EditorToolButton(R.drawable.ic_ed_redo, "Làm lại", enabled = historyPos < history.lastIndex) { redo() }
                EditorToolButton(R.drawable.ic_ed_preview, "Xem trước") { showPreview = !showPreview }
            }
        }
        BasicTextField(
            value = tfv,
            onValueChange = { emit(it) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = editorMinHeight)
                .padding(horizontal = 20.dp, vertical = 10.dp),
            textStyle = TextStyle(
                color = tv.text,
                fontSize = (15 * uiScale).sp,
                lineHeight = (22.5 * uiScale).sp,
                fontFamily = LocalTuiVozFontFamily.current
            ),
            cursorBrush = SolidColor(tv.link),
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth()) {
                    if (tfv.text.isEmpty()) {
                        Text(placeholder, color = tv.dimmed, fontSize = (15 * uiScale).sp)
                    }
                    inner()
                }
            }
        )
        if (attachments.isNotEmpty()) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 2.dp)) {
                attachments.forEach { att ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .background(tv.surface, RoundedCornerShape(6.dp))
                            .border(1.dp, tv.border, RoundedCornerShape(6.dp))
                            .padding(start = 8.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_attach),
                            contentDescription = null,
                            tint = tv.dimmed,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            att.filename,
                            color = tv.text,
                            fontSize = (13 * uiScale).sp,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            attachments.remove(att)
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { api.deleteAttachment(att.attachmentId, att.key) }
                                } catch (_: Exception) { }
                            }
                        }, modifier = Modifier.size(26.dp)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_ed_clear),
                                contentDescription = "Xoá đính kèm",
                                tint = tv.dimmed,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
        if (showAttach || onSubmit != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showAttach) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(tv.surface)
                            .border(1.dp, tv.border, RoundedCornerShape(4.dp))
                            .clickable(enabled = !uploading) { pickFile.launch("*/*") }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_attach),
                            contentDescription = "Đính kèm tệp",
                            tint = tv.link,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Đính kèm tệp", color = tv.link, fontSize = (13 * uiScale).sp)
                    }
                }
                if (uploading) {
                    Spacer(Modifier.width(8.dp))
                    Text("Đang tải tệp…", color = tv.dimmed, fontSize = (12 * uiScale).sp)
                }
                if (uploadingImages) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        imageUploadStatus.ifBlank { "Đang tải ảnh…" },
                        color = tv.dimmed,
                        fontSize = (12 * uiScale).sp
                    )
                }
                Spacer(Modifier.weight(1f))
                if (onSubmit != null) {
                    val enabled = !sending && !uploading && tfv.text.isNotBlank()
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (enabled) tv.blockHeaderBg else tv.blockHeaderBg.copy(alpha = 0.55f))
                            .clickable(enabled = enabled) { onSubmit() }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_reply),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(submitLabel, color = Color.White, fontSize = (14 * uiScale).sp)
                    }
                }
            }
        }
        if (showPreview) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(tv.border))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tv.editorBg)
                    .padding(12.dp)
            ) {
                BbCodeView(
                    html = null,
                    bbcode = tfv.text,
                    onImageClick = { url ->
                        val tag = BbCode.imageTags(tfv.text).firstOrNull { it.url == url }
                        if (tag != null) {
                            resizeTarget = tag
                            resizeWidth = (tag.width ?: 200).toString()
                            resizeError = null
                        }
                    }
                )
                if (BbCode.imageTags(tfv.text).isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Nhấn vào ảnh để đổi kích thước.",
                        color = tv.dimmed,
                        fontSize = (12 * uiScale).sp
                    )
                }
            }
        }
    }

    if (showSmilies) {
        SmiliePickerDialog(
            onDismiss = { showSmilies = false },
            onPick = { insertAtCursor(it) }
        )
    }

    if (showStickers) {
        StickerPickerDialog(
            onDismiss = { showStickers = false },
            onPick = { image ->
                scope.launch {
                    try {
                        var url = image.url
                        if (url.startsWith("data:image/")) {
                            val mime = url.substringAfter("data:", "").substringBefore(";")
                            val bytes = android.util.Base64.decode(url.substringAfter(","), android.util.Base64.DEFAULT)
                            val format = when {
                                mime.contains("jpeg") || mime.contains("jpg") -> "jpeg"
                                mime.contains("png") -> "png"
                                mime.contains("webp") -> "webp"
                                else -> "webp"
                            }
                            val ext = if (format == "jpeg") "jpg" else format
                            val uploaded = withContext(Dispatchers.IO) {
                                PikUploader.upload(api, bytes, format, "sticker.$ext")
                            }
                            url = uploaded.url
                            TuiVozApp.graph.stickers.addRecent(url, null)
                        } else {
                            TuiVozApp.graph.stickers.addRecent(url, image.base64)
                        }
                        insertAtCursor(BbCode.imageBbcode(url, 80))
                        showPreview = true
                    } catch (e: Exception) {
                        toast(context, e.message ?: "Không chèn được sticker.")
                    }
                }
            }
        )
    }

    val pendingResize = resizeTarget
    if (pendingResize != null) {
        AlertDialog(
            onDismissRequest = { resizeTarget = null },
            title = {
                Text(
                    "Đổi kích thước ảnh",
                    color = tv.text,
                    fontSize = (18 * uiScale).sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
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
                            fontSize = (12 * uiScale).sp,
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
                            val currentTag = BbCode.imageTags(tfv.text).firstOrNull { it.url == pendingResize.url }
                            if (currentTag == null) {
                                resizeTarget = null
                            } else {
                                val replacement = when {
                                    currentTag.width != null && currentTag.height != null && currentTag.width > 0 -> {
                                        val height = maxOf(1, (currentTag.height.toFloat() * width / currentTag.width).roundToInt())
                                        "[IMG size=\"${width}x${height}\"]${currentTag.url}[/IMG]"
                                    }
                                    else -> "[IMG width=\"${width}px\"]${currentTag.url}[/IMG]"
                                }
                                val text = tfv.text
                                val start = currentTag.range.first.coerceIn(0, text.length)
                                val end = (currentTag.range.last + 1).coerceIn(start, text.length)
                                val next = text.substring(0, start) + replacement + text.substring(end)
                                emit(TextFieldValue(next, TextRange((start + replacement.length).coerceIn(0, next.length))))
                                resizeTarget = null
                            }
                        }
                    },
                    small = true
                )
            },
            dismissButton = {
                TvButton(
                    text = "Huỷ",
                    onClick = { resizeTarget = null },
                    primary = false,
                    small = true
                )
            }
        )
    }
}
private fun readFile(context: Context, uri: Uri): Triple<String, String, ByteArray> {
    val resolver = context.contentResolver
    var name = "attachment"
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) cursor.getString(idx)?.let { name = it }
        }
    }
    val mime = resolver.getType(uri) ?: "application/octet-stream"
    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IllegalStateException("Không đọc được tệp.")
    return Triple(name, mime, bytes)
}
