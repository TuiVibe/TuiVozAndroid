/** Shared image actions for post images and post screenshots. */
package app.tuivoz.ui.components

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import app.tuivoz.settings.LocalUiScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

object ImageActions {
    private val ILLEGAL_NAME = Regex("[<>:\"/\\\\|?*\\x00-\\x1f]")

    suspend fun load(source: String): ImageDownloader.Prepared? = ImageDownloader.load(source)

    private fun safeFileName(name: String): String =
        name.replace(ILLEGAL_NAME, "-").take(120).ifBlank { "voz-image" }

    private fun cacheFile(context: Context, bytes: ByteArray, name: String): File {
        val dir = File(context.cacheDir, "post_screenshots").apply { mkdirs() }
        val file = File(dir, safeFileName(name))
        file.writeBytes(bytes)
        dir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.drop(20)
            ?.forEach { old ->
                if (old.name != file.name) {
                    val _ = runCatching { old.delete() }
                }
            }
        return file
    }

    private fun contentUri(context: Context, file: File) =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    suspend fun copyImage(context: Context, bytes: ByteArray, name: String): Boolean {
        return try {
            val uri = withContext(Dispatchers.IO) {
                contentUri(context, cacheFile(context, bytes, name))
            }
            withContext(Dispatchers.Main) {
                val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                manager.setPrimaryClip(ClipData.newUri(context.contentResolver, "tuivoz-image", uri))
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    suspend fun shareImage(
        context: Context,
        bytes: ByteArray,
        name: String,
        mime: String = "image/png",
        title: String = ""
    ): Boolean {
        return try {
            val uri = withContext(Dispatchers.IO) {
                contentUri(context, cacheFile(context, bytes, name))
            }
            withContext(Dispatchers.Main) {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = mime.ifBlank { "image/*" }
                    putExtra(Intent.EXTRA_STREAM, uri)
                    if (title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, title)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(send, "Chia sẻ ảnh")
                if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(chooser)
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    suspend fun saveImage(context: Context, bytes: ByteArray, mime: String, name: String): Boolean =
        withContext(Dispatchers.IO) {
            ImageDownloader.save(context, bytes, mime.ifBlank { "image/png" }, safeFileName(name))
        }
}

@Composable
fun ImageActionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    bytes: ByteArray? = null,
    fileName: String = "",
    mime: String = "image/png",
    shareTitle: String = "",
    sourceUrl: String? = null,
    onSaved: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tv = tvColors()
    val scale = LocalUiScale.current
    var loaded by remember(sourceUrl) { mutableStateOf<ImageDownloader.Prepared?>(null) }
    var loading by remember(sourceUrl) { mutableStateOf(false) }

    LaunchedEffect(expanded, sourceUrl, bytes) {
        if (!expanded || bytes != null || sourceUrl.isNullOrBlank() || loaded != null) {
            if (!expanded) loading = false
            return@LaunchedEffect
        }
        loading = true
        loaded = ImageActions.load(sourceUrl)
        loading = false
    }

    val currentBytes = bytes ?: loaded?.bytes
    val currentName = if (bytes != null) fileName else loaded?.name ?: fileName
    val currentMime = if (bytes != null) mime else loaded?.mime ?: mime
    val hasImage = currentBytes != null

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .widthIn(min = 210.dp)
            .background(tv.contentBg)
            .border(1.dp, tv.border, RoundedCornerShape(4.dp))
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            if (loading) {
                Text(
                    text = "Đang tải ảnh…",
                    color = tv.dimmed,
                    fontSize = (12 * scale).sp,
                    lineHeight = (18 * scale).sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
            ImageMenuOption("Sao chép vào bộ nhớ tạm", hasImage) {
                val data = currentBytes
                if (data != null) {
                    scope.launch {
                        val ok = ImageActions.copyImage(context, data, currentName)
                        toast(context, if (ok) "Đã sao chép ảnh." else "Không sao chép được ảnh.")
                        if (ok) onDismiss()
                    }
                }
            }
            ImageMenuOption("Chia sẻ", hasImage) {
                val data = currentBytes
                if (data != null) {
                    scope.launch {
                        val ok = ImageActions.shareImage(context, data, currentName, currentMime, shareTitle)
                        if (!ok) toast(context, "Không chia sẻ được ảnh.")
                        if (ok) onDismiss()
                    }
                }
            }
            ImageMenuOption("Tải xuống", hasImage) {
                val data = currentBytes
                if (data != null) {
                    scope.launch {
                        val ok = ImageActions.saveImage(context, data, currentMime, currentName)
                        toast(context, if (ok) "Đã lưu ảnh." else "Không lưu được ảnh.")
                        if (ok) {
                            onSaved()
                            onDismiss()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImageMenuOption(text: String, enabled: Boolean, onClick: () -> Unit) {
    val tv = tvColors()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text = text,
            color = tv.text,
            fontSize = (13 * LocalUiScale.current).sp,
            lineHeight = (19.5f * LocalUiScale.current).sp,
            maxLines = 1
        )
    }
}
