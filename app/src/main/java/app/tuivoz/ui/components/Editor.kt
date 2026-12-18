/** BBCode editor with smilies, stickers, attachments, and toolbar. */
package app.tuivoz.ui.components

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.bbcode.BbCode
import app.tuivoz.core.int
import app.tuivoz.core.obj
import app.tuivoz.core.str
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.stickers.PikUploader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UploadedAttachment(
    val attachmentId: Long,
    val filename: String,
    val key: String
)

private data class ToolbarAction(val label: String, val icon: ImageVector? = null, val onClick: () -> Unit)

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
    val attachments = remember { mutableStateListOf<UploadedAttachment>() }
    var showSmilies by remember { mutableStateOf(false) }
    var showStickers by remember { mutableStateOf(false) }

    LaunchedEffect(value) {
        if (value != tfv.text) tfv = TextFieldValue(value, TextRange(value.length))
    }

    fun emit(next: TextFieldValue) {
        tfv = next
        onValueChange(next.text)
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

    val actions = listOf(
        ToolbarAction("B", onClick = { wrap("[B]", "[/B]", "chữ đậm") }),
        ToolbarAction("I", onClick = { wrap("[I]", "[/I]", "chữ nghiêng") }),
        ToolbarAction("U", onClick = { wrap("[U]", "[/U]", "gạch chân") }),
        ToolbarAction("S", onClick = { wrap("[S]", "[/S]", "gạch ngang") }),
        ToolbarAction("Quote", onClick = { wrap("[QUOTE]\n", "\n[/QUOTE]", "trích dẫn") }),
        ToolbarAction("Code", onClick = { wrap("[CODE]", "[/CODE]", "mã") }),
        ToolbarAction("URL", onClick = { wrap("[URL]", "[/URL]", "https://") }),
        ToolbarAction("IMG", onClick = { wrap("[IMG]", "[/IMG]", "https://") }),
        ToolbarAction("Spoiler", onClick = { wrap("[SPOILER=\"Spoiler\"]", "[/SPOILER]", "nội dung ẩn") }),
        ToolbarAction("List", onClick = { wrap("[LIST]\n[*]", "\n[/LIST]", "mục") })
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(tv.editorBg, RoundedCornerShape(4.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (action in actions) {
                Text(
                    text = action.label,
                    color = tv.editorButtonFg,
                    fontSize = (12 * uiScale).sp,
                    modifier = Modifier
                        .clickable { action.onClick() }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
            IconButton(onClick = { showSmilies = true }, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Default.EmojiEmotions, contentDescription = "Smilies", tint = tv.editorButtonFg)
            }
            IconButton(onClick = { showStickers = true }, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Default.Image, contentDescription = "Sticker", tint = tv.editorButtonFg)
            }
            if (showAttach) {
                IconButton(onClick = { pickFile.launch("*/*") }, enabled = !uploading, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Default.AttachFile, contentDescription = "Đính kèm", tint = tv.editorButtonFg)
                }
            }
        }
        OutlinedTextField(
            value = tfv,
            onValueChange = { emit(it) },
            modifier = Modifier.fillMaxWidth().heightIn(min = (minLines * 24 + 24).dp),
            placeholder = { Text(placeholder, color = tv.dimmed, fontSize = (15 * uiScale).sp) },
            textStyle = androidx.compose.ui.text.TextStyle(color = tv.text, fontSize = (15 * uiScale).sp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                disabledBorderColor = Color.Transparent,
                focusedContainerColor = tv.editorBg,
                unfocusedContainerColor = tv.editorBg,
                cursorColor = tv.navActive
            ),
            keyboardOptions = KeyboardOptions.Default
        )
        if (attachments.isNotEmpty()) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 2.dp)) {
                attachments.forEach { att ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("📎 ${att.filename}", color = tv.successText, fontSize = (12 * uiScale).sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            attachments.remove(att)
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { api.deleteAttachment(att.attachmentId, att.key) }
                                } catch (_: Exception) { }
                            }
                        }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Xoá đính kèm", tint = tv.dimmed, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (uploading) {
                Text("Đang tải tệp…", color = tv.dimmed, fontSize = (12 * uiScale).sp)
            }
            Spacer(Modifier.weight(1f))
            if (onSubmit != null) {
                TvButton(
                    text = submitLabel,
                    onClick = onSubmit,
                    enabled = !sending && !uploading && tfv.text.isNotBlank(),
                    small = true
                )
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
                            val bytes = android.util.Base64.decode(url.substringAfter(","), android.util.Base64.DEFAULT)
                            val uploaded = withContext(Dispatchers.IO) { PikUploader.upload(api, bytes, "png", "sticker.png") }
                            url = uploaded.url
                            TuiVozApp.graph.stickers.addRecent(url, null)
                        } else {
                            TuiVozApp.graph.stickers.addRecent(url, image.base64)
                        }
                        insertAtCursor(BbCode.imageBbcode(url, 80))
                    } catch (e: Exception) {
                        toast(context, e.message ?: "Không chèn được sticker.")
                    }
                }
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
