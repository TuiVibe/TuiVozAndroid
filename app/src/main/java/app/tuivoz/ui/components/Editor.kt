/** BBCode editor matching TuiVoz web toolbar, smilies, stickers, and attachments. */
package app.tuivoz.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.view.inputmethod.InputMethodManager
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.placeCursorAtEnd
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.tuivoz.R
import app.tuivoz.TuiVozApp
import app.tuivoz.bbcode.BbCode
import app.tuivoz.core.Attachment
import app.tuivoz.core.Fmt
import app.tuivoz.core.int
import app.tuivoz.core.obj
import app.tuivoz.core.str
import app.tuivoz.files.PickDeviceFileResult
import app.tuivoz.files.rememberPickDeviceFile
import app.tuivoz.settings.LocalTuiVozFontFamily
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.stickers.PikUploader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UploadedAttachment(
    val attachmentId: Long,
    val filename: String,
    val key: String
)

private val editorBbcodeTagsRe = Regex("\\[/?[A-Za-z0-9*]+(?:=[^\\]]*|[ \\t]+[^\\]\\s]+=[^\\]]*|[ \\t]*/)?\\]")

private const val MAX_EDITOR_HISTORY = 100
private const val MAX_EDITOR_HISTORY_CHARS = 2_000_000

private fun trimEditorHistory(history: MutableList<String>) {
    var total = 0L
    for (item in history) total += item.length
    while (history.size > MAX_EDITOR_HISTORY || (total > MAX_EDITOR_HISTORY_CHARS && history.size > 1)) {
        val removed = history.removeAt(0)
        total -= removed.length
    }
}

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
    showAttach: Boolean = true,
    postAttachments: Map<Long, Attachment> = emptyMap(),
    focusRequest: Int = 0,
    onEditorFocusChanged: (Boolean) -> Unit = {}
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val api = TuiVozApp.graph.api
    val fieldState = rememberTextFieldState(value)
    var lastEmittedText by remember { mutableStateOf(value) }
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    var attachmentKey by remember { mutableStateOf<String?>(null) }
    var uploading by remember { mutableStateOf(false) }
    var uploadingImages by remember { mutableStateOf(false) }
    var imageUploadStatus by remember { mutableStateOf("") }
    val attachments = remember { mutableStateListOf<UploadedAttachment>() }
    var showSmilies by remember { mutableStateOf(false) }
    var showStickers by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(false) }
    var visualMode by remember { mutableStateOf(true) }
    val visualController = remember { VisualEditorController() }
    val focusRequester = remember { FocusRequester() }
    val history = remember { mutableStateListOf(value) }
    var historyPos by remember { mutableStateOf(0) }
    LaunchedEffect(focusRequest) {
        if (focusRequest <= 0) return@LaunchedEffect
        if (visualMode) {
            // The reply editor may only be composed after the thread list scrolls to it.
            var edit = visualController.editText
            var attempts = 0
            while (edit == null && attempts < 60) {
                withFrameNanos { }
                edit = visualController.editText
                attempts++
            }
            val target = edit ?: return@LaunchedEffect
            target.requestFocus()
            target.setSelection(target.text?.length ?: 0)
            val imm = target.context.getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(target, 0)
        } else {
            withFrameNanos { }
            try { focusRequester.requestFocus() } catch (_: Exception) { }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            attachments.clear()
            history.clear()
            visualController.editText = null
            visualController.onGetBbcode = { "" }
            visualController.onReplace = { _, _, _, _ -> }
        }
    }

    LaunchedEffect(value) {
        if (value != fieldState.text.toString()) {
            fieldState.setTextAndPlaceCursorAtEnd(value)
            lastEmittedText = value
            if (history.lastOrNull() != value) {
                history.add(value)
                trimEditorHistory(history)
                historyPos = history.lastIndex
            }
        }
    }

    fun recordHistory(text: String) {
        if (history.getOrNull(historyPos) != text) {
            while (history.size > historyPos + 1) history.removeAt(history.lastIndex)
            history.add(text)
            trimEditorHistory(history)
            historyPos = history.lastIndex
        }
    }

    LaunchedEffect(fieldState) {
        snapshotFlow { fieldState.text.toString() }.collect { current ->
            if (current != lastEmittedText) {
                lastEmittedText = current
                latestOnValueChange(current)
                recordHistory(current)
            }
        }
    }

    fun emit(nextText: String, caretRange: TextRange? = null) {
        fieldState.edit {
            replace(0, length, nextText)
            if (caretRange != null) {
                selection = caretRange
            } else {
                placeCursorAtEnd()
            }
        }
        if (lastEmittedText == nextText) return
        lastEmittedText = nextText
        onValueChange(nextText)
        recordHistory(nextText)
    }

    fun undo() {
        if (historyPos <= 0) return
        historyPos -= 1
        val next = history[historyPos]
        fieldState.setTextAndPlaceCursorAtEnd(next)
        if (lastEmittedText != next) onValueChange(next)
        lastEmittedText = next
    }

    fun redo() {
        if (historyPos >= history.lastIndex) return
        historyPos += 1
        val next = history[historyPos]
        fieldState.setTextAndPlaceCursorAtEnd(next)
        if (lastEmittedText != next) onValueChange(next)
        lastEmittedText = next
    }

    fun insertAtCursor(text: String) {
        if (visualMode && visualController.editText != null) {
            visualController.insertAtCursor(text)
            return
        }
        val current = fieldState.text.toString()
        val start = fieldState.selection.start.coerceIn(0, current.length)
        val end = fieldState.selection.end.coerceIn(0, current.length)
        val next = current.substring(0, start) + text + current.substring(end)
        val caret = start + text.length
        emit(next, TextRange(caret))
    }

    fun wrap(open: String, close: String, hint: String) {
        if (visualMode && visualController.editText != null) {
            visualController.wrap(open, close, hint)
            return
        }
        val current = fieldState.text.toString()
        val start = fieldState.selection.min.coerceIn(0, current.length)
        val end = fieldState.selection.max.coerceIn(0, current.length)
        val selected = current.substring(start, end).ifBlank { hint }
        val next = current.substring(0, start) + open + selected + close + current.substring(end)
        val caret = start + open.length + selected.length + close.length
        emit(next, TextRange(caret))
    }

    fun clearSelectionFormat() {
        if (visualMode && visualController.editText != null) {
            visualController.clearSelectionFormat()
            return
        }
        val current = fieldState.text.toString()
        val start = fieldState.selection.min.coerceIn(0, current.length)
        val end = fieldState.selection.max.coerceIn(0, current.length)
        if (start == end) return
        val selected = current.substring(start, end)
        val clean = selected.replace(editorBbcodeTagsRe, "")
        val next = current.substring(0, start) + clean + current.substring(end)
        emit(next, TextRange(start + clean.length))
    }

    visualController.onGetBbcode = { fieldState.text.toString() }
    visualController.onReplace = { start, end, replacement, cursorOffset ->
        val text = fieldState.text.toString()
        val safeStart = start.coerceIn(0, text.length)
        val safeEnd = end.coerceIn(safeStart, text.length)
        val next = text.substring(0, safeStart) + replacement + text.substring(safeEnd)
        val caret = cursorOffset.coerceIn(0, next.length)
        visualController.pendingCursorOffset = caret
        emit(next, TextRange(caret))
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
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        toast(context, e.message ?: "Tải ảnh thất bại.")
                    }
                }
                if (urls.isNotEmpty()) {
                    insertAtCursor(urls.joinToString("\n") { BbCode.imageBbcode(it) })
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

    val pickFile = rememberPickDeviceFile { result ->
        when (result) {
            is PickDeviceFileResult.Success -> {
                val ctx = attachmentContext ?: run {
                    toast(context, "Thiếu ngữ cảnh đính kèm.")
                    return@rememberPickDeviceFile
                }
                val file = result.file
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
                        val res = withContext(Dispatchers.IO) { api.uploadAttachment(key, file.name, file.mime, file.bytes) }
                        val att = res.obj("attachment") ?: res
                        val id = att.int("attachment_id").toLong()
                        if (id <= 0L) throw IllegalStateException("Không đọc được attachment_id.")
                        attachments.add(UploadedAttachment(id, att.str("filename").ifBlank { file.name }, key))
                        insertAtCursor("\n${BbCode.attachmentBbcode(id)}\n")
                        toast(context, "Đã tải lên ${file.name}")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        toast(context, e.message ?: "Tải tệp thất bại.")
                    } finally {
                        uploading = false
                    }
                }
            }
            is PickDeviceFileResult.Error -> toast(context, result.message)
            PickDeviceFileResult.Cancelled -> Unit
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
                EditorToolButton(
                    R.drawable.ic_ed_preview,
                    if (showPreview) "Ẩn xem trước" else "Xem trước"
                ) {
                    showPreview = !showPreview
                }
                EditorToolButton(
                    R.drawable.ic_ed_mode,
                    if (visualMode) "Chuyển chế độ BBCode" else "Chuyển chế độ soạn thảo"
                ) {
                    visualMode = !visualMode
                    visualController.editText = null
                }
            }
        }
        if (visualMode) {
            VisualEditor(
                bbcode = fieldState.text.toString(),
                onValueChange = { code ->
                    if (code != fieldState.text.toString()) {
                        fieldState.setTextAndPlaceCursorAtEnd(code)
                        if (lastEmittedText != code) {
                            lastEmittedText = code
                            onValueChange(code)
                            recordHistory(code)
                        }
                    }
                },
                controller = visualController,
                modifier = Modifier.fillMaxWidth(),
                placeholder = placeholder,
                minHeight = editorMinHeight,
                attachments = postAttachments,
                onFocusChanged = onEditorFocusChanged
            )
        } else {
            BasicTextField(
                state = fieldState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = editorMinHeight)
                    .padding(horizontal = 20.dp, vertical = 10.dp)
                    .focusRequester(focusRequester)
                    .onFocusChanged { onEditorFocusChanged(it.isFocused) },
                textStyle = TextStyle(
                    color = tv.text,
                    fontSize = (15 * uiScale).sp,
                    lineHeight = (22.5 * uiScale).sp,
                    fontFamily = LocalTuiVozFontFamily.current
                ),
                cursorBrush = SolidColor(tv.link),
                decorator = TextFieldDecorator { inner ->
                    Box(Modifier.fillMaxWidth()) {
                        if (fieldState.text.isEmpty()) {
                            Text(placeholder, color = tv.dimmed, fontSize = (15 * uiScale).sp)
                        }
                        inner()
                    }
                }
            )
        }
        if (showPreview) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .border(1.dp, tv.border, RoundedCornerShape(4.dp))
                    .padding(10.dp)
            ) {
                Text(
                    "Xem trước",
                    color = tv.dimmed,
                    fontSize = (12 * uiScale).sp,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
                BbCodeView(
                    html = null,
                    bbcode = fieldState.text.toString(),
                    modifier = Modifier.fillMaxWidth(),
                    baseFontSizeSp = 15f,
                    attachmentThumbs = postAttachments,
                    enableGallery = false,
                    allowImageDownload = false
                )
            }
        }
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
                            .clickable(enabled = !uploading) { pickFile() }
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
                    val enabled = !sending && !uploading && fieldState.text.isNotBlank()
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
                        if (Fmt.isDataImage(url)) {
                            if (url.length > 16 * 1024 * 1024) throw IllegalStateException("Sticker quá lớn.")
                            val subtype = Fmt.dataImageSubtype(url)
                            val bytes = Base64.decode(Fmt.dataImageBase64(url), Base64.DEFAULT)
                            val format = when (subtype) {
                                "jpeg", "jpg" -> "jpeg"
                                "png" -> "png"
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
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        toast(context, e.message ?: "Không chèn được sticker.")
                    }
                }
            }
        )
    }
}
