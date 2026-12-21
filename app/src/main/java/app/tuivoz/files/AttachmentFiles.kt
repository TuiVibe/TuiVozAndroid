/** Storage Access Framework helpers for arbitrary attachment files: pick from device and save to device. */
package app.tuivoz.files

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.tuivoz.TuiVozApp
import app.tuivoz.core.Attachment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DeviceFile(
    val name: String,
    val mime: String,
    val bytes: ByteArray
)

sealed interface PickDeviceFileResult {
    data class Success(val file: DeviceFile, val uri: Uri) : PickDeviceFileResult
    data class Error(val message: String) : PickDeviceFileResult
    data object Cancelled : PickDeviceFileResult
}

sealed interface SaveDeviceFileResult {
    data class Loading(val name: String) : SaveDeviceFileResult
    data class Success(val uri: Uri, val name: String) : SaveDeviceFileResult
    data class Error(val message: String) : SaveDeviceFileResult
    data object Cancelled : SaveDeviceFileResult
}

fun safeFileName(name: String, fallback: String = "attachment"): String =
    name.replace(illegalFileNameRe, "_").trim().take(180).ifBlank { fallback }

private val illegalFileNameRe = Regex("[\\\\/:*?\"<>|\\x00-\\x1f]")

fun mimeTypeForName(name: String, fallback: String = "application/octet-stream"): String =
    when (name.substringAfterLast('.', "").lowercase()) {
        "zip" -> "application/zip"
        "7z" -> "application/x-7z-compressed"
        "rar" -> "application/vnd.rar"
        "gz", "tgz" -> "application/gzip"
        "apk" -> "application/vnd.android.package-archive"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain"
        "json" -> "application/json"
        "xml" -> "application/xml"
        "csv" -> "text/csv"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "svg" -> "image/svg+xml"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        else -> fallback
    }

suspend fun readDeviceFile(context: Context, uri: Uri): DeviceFile = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val name = displayFileName(context, uri, fallback = "attachment")
    val resolverMime = resolver.getType(uri)?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
    val mime = resolverMime ?: mimeTypeForName(name)
    val maxBytes = 32L * 1024L * 1024L
    val input = resolver.openInputStream(uri)
        ?: throw IllegalStateException("Không đọc được tệp.")
    val bytes = input.use { stream ->
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) throw IllegalStateException("Tệp quá lớn.")
            out.write(buffer, 0, read)
        }
        out.toByteArray()
    }
    DeviceFile(name = name, mime = mime, bytes = bytes)
}

suspend fun writeDeviceFile(context: Context, uri: Uri, bytes: ByteArray) {
    withContext(Dispatchers.IO) {
        val out = context.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Không mở được tệp để ghi.")
        out.use { stream ->
            stream.write(bytes)
            stream.flush()
        }
    }
}

private data class SaveFileRequest(val name: String, val mime: String)

/** ACTION_CREATE_DOCUMENT with a per-file MIME type. */
private class CreateDeviceDocument : ActivityResultContract<SaveFileRequest, Uri?>() {
    override fun createIntent(context: Context, input: SaveFileRequest): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(input.mime.ifBlank { "application/octet-stream" })
            .putExtra(Intent.EXTRA_TITLE, input.name)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}

/**
 * Opens Android's file picker for any file (wildcard MIME type) and reads its bytes.
 * Usage:
 *   val pickFile = rememberPickDeviceFile { result -> ... }
 *   pickFile()
 */
@Composable
fun rememberPickDeviceFile(
    mimeTypes: Array<String> = arrayOf("*/*"),
    onResult: (PickDeviceFileResult) -> Unit
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resultState = rememberUpdatedState(onResult)

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) {
            resultState.value(PickDeviceFileResult.Cancelled)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
                val file = readDeviceFile(context.applicationContext, uri)
                resultState.value(PickDeviceFileResult.Success(file, uri))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                resultState.value(PickDeviceFileResult.Error(e.message ?: "Không đọc được tệp."))
            }
        }
    }

    return {
        try {
            launcher.launch(mimeTypes)
        } catch (e: Exception) {
            resultState.value(PickDeviceFileResult.Error(e.message ?: "Không mở được trình chọn tệp."))
        }
    }
}

/**
 * Opens Android's "save as" picker, loads bytes via [load], then writes them to the chosen URI.
 * Usage:
 *   val saveFile = rememberSaveDeviceFile { result -> ... }
 *   saveFile("name.zip", "application/zip") { bytes }
 */
@Composable
fun rememberSaveDeviceFile(
    onResult: (SaveDeviceFileResult) -> Unit
): (fileName: String, mimeType: String, load: suspend () -> ByteArray) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resultState = rememberUpdatedState(onResult)
    var pending by remember { mutableStateOf<Pair<String, suspend () -> ByteArray>?>(null) }

    val contract = remember { CreateDeviceDocument() }
    val launcher = rememberLauncherForActivityResult(contract) { uri ->
        val data = pending
        pending = null
        if (uri == null || data == null) {
            resultState.value(SaveDeviceFileResult.Cancelled)
            return@rememberLauncherForActivityResult
        }
        val (fileName, load) = data
        resultState.value(SaveDeviceFileResult.Loading(fileName))
        scope.launch {
            try {
                val bytes = load()
                writeDeviceFile(context.applicationContext, uri, bytes)
                resultState.value(SaveDeviceFileResult.Success(uri, fileName))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                resultState.value(SaveDeviceFileResult.Error(e.message ?: "Không lưu được tệp."))
            }
        }
    }

    return { fileName, mimeType, load ->
        val safe = safeFileName(fileName)
        pending = safe to load
        try {
            launcher.launch(SaveFileRequest(safe, mimeType.ifBlank { mimeTypeForName(safe) }))
        } catch (e: Exception) {
            pending = null
            resultState.value(SaveDeviceFileResult.Error(e.message ?: "Không mở được trình chọn tệp."))
        }
    }
}

/**
 * Downloads a TuiVoz attachment only after the user picks a destination via Android's save picker.
 * Usage:
 *   val saveAttachment = rememberSaveAttachment { result -> ... }
 *   saveAttachment(attachment)
 */
@Composable
fun rememberSaveAttachment(
    onResult: (SaveDeviceFileResult) -> Unit
): (Attachment) -> Unit {
    val api = TuiVozApp.graph.api
    val saveFile = rememberSaveDeviceFile(onResult)
    return { att ->
        val name = att.filename.ifBlank { "attachment-${att.attachmentId}" }
        saveFile(name, mimeTypeForName(name)) {
            api.attachmentDownload(att.attachmentId).bytes
        }
    }
}
