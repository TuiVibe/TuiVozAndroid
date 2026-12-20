/** Reusable Android device file picker/saver helpers (Storage Access Framework). */
package app.tuivoz.files

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val JSON_FILE_MIME_TYPES = arrayOf("application/json", "text/plain", "application/octet-stream")

data class PickedTextFile(
    val uri: Uri,
    val name: String,
    val text: String
)

sealed interface SaveTextFileResult {
    data class Success(val uri: Uri, val name: String) : SaveTextFileResult
    data class Error(val message: String) : SaveTextFileResult
    data object Cancelled : SaveTextFileResult
}

sealed interface PickTextFilesResult {
    data class Success(
        val files: List<PickedTextFile>,
        val errors: List<String> = emptyList()
    ) : PickTextFilesResult

    data class Error(val message: String) : PickTextFilesResult
    data object Cancelled : PickTextFilesResult
}

fun displayFileName(context: Context, uri: Uri, fallback: String = "file"): String {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) {
                cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { return it }
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: fallback
}

suspend fun readTextFile(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val maxBytes = 50L * 1024L * 1024L
    val input = context.contentResolver.openInputStream(uri)
        ?: throw IllegalStateException("Không đọc được tệp.")
    input.use { stream ->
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
        out.toByteArray().toString(Charsets.UTF_8)
    }
}

private suspend fun readPickedTextFile(context: Context, uri: Uri): PickedTextFile = withContext(Dispatchers.IO) {
    PickedTextFile(
        uri = uri,
        name = displayFileName(context, uri),
        text = readTextFile(context, uri)
    )
}

suspend fun writeTextFile(context: Context, uri: Uri, text: String) {
    withContext(Dispatchers.IO) {
        val out = context.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Không mở được tệp để ghi.")
        out.use { stream ->
            stream.write(text.toByteArray(Charsets.UTF_8))
            stream.flush()
        }
    }
}

/**
 * Opens Android's "save as" picker, then writes UTF-8 [text] to the chosen URI.
 * Usage:
 *   val saveFile = rememberSaveTextFile { result -> ... }
 *   saveFile("backup.json", jsonText)
 */
@Composable
fun rememberSaveTextFile(
    mimeType: String = "application/json",
    onResult: (SaveTextFileResult) -> Unit
): (fileName: String, text: String) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resultState = rememberUpdatedState(onResult)
    var pending by remember { mutableStateOf<Pair<String, String>?>(null) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(mimeType)
    ) { uri ->
        val data = pending
        pending = null
        if (uri == null || data == null) {
            resultState.value(SaveTextFileResult.Cancelled)
            return@rememberLauncherForActivityResult
        }
        val (fileName, text) = data
        scope.launch {
            try {
                writeTextFile(context.applicationContext, uri, text)
                resultState.value(SaveTextFileResult.Success(uri, fileName))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                resultState.value(SaveTextFileResult.Error(e.message ?: "Không lưu được tệp."))
            }
        }
    }

    return { fileName, text ->
        pending = fileName to text
        try {
            launcher.launch(fileName)
        } catch (e: Exception) {
            pending = null
            resultState.value(SaveTextFileResult.Error(e.message ?: "Không mở được trình chọn tệp."))
        }
    }
}

/**
 * Opens Android's file picker for one text file and reads it as UTF-8.
 * Usage:
 *   val pickFile = rememberPickTextFile { result -> ... }
 *   pickFile()
 */
@Composable
fun rememberPickTextFile(
    mimeTypes: Array<String> = JSON_FILE_MIME_TYPES,
    onResult: (PickTextFilesResult) -> Unit
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resultState = rememberUpdatedState(onResult)

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) {
            resultState.value(PickTextFilesResult.Cancelled)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
                val file = readPickedTextFile(context.applicationContext, uri)
                resultState.value(PickTextFilesResult.Success(listOf(file)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                resultState.value(PickTextFilesResult.Error(e.message ?: "Không đọc được tệp."))
            }
        }
    }

    return {
        try {
            launcher.launch(mimeTypes)
        } catch (e: Exception) {
            resultState.value(PickTextFilesResult.Error(e.message ?: "Không mở được trình chọn tệp."))
        }
    }
}

/**
 * Opens Android's file picker for multiple text files and reads each as UTF-8.
 * Usage:
 *   val pickFiles = rememberPickTextFiles { result -> ... }
 *   pickFiles()
 */
@Composable
fun rememberPickTextFiles(
    mimeTypes: Array<String> = JSON_FILE_MIME_TYPES,
    onResult: (PickTextFilesResult) -> Unit
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resultState = rememberUpdatedState(onResult)

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) {
            resultState.value(PickTextFilesResult.Cancelled)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val files = ArrayList<PickedTextFile>()
            val errors = ArrayList<String>()
            for (uri in uris) {
                try {
                    files.add(readPickedTextFile(context.applicationContext, uri))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val name = displayFileName(context, uri)
                    errors.add("$name: ${e.message ?: "Không đọc được tệp."}")
                }
            }
            if (files.isEmpty() && errors.isNotEmpty()) {
                resultState.value(PickTextFilesResult.Error(errors.joinToString("\n")))
            } else {
                resultState.value(PickTextFilesResult.Success(files, errors))
            }
        }
    }

    return {
        try {
            launcher.launch(mimeTypes)
        } catch (e: Exception) {
            resultState.value(PickTextFilesResult.Error(e.message ?: "Không mở được trình chọn tệp."))
        }
    }
}
