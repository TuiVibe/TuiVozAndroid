/** Backup/restore settings tab. */
package app.tuivoz.feature

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.core.AppGraph
import app.tuivoz.core.obj
import app.tuivoz.filters.FilterEngine
import app.tuivoz.filters.UserFilter
import app.tuivoz.files.PickTextFilesResult
import app.tuivoz.files.SaveTextFileResult
import app.tuivoz.files.rememberPickTextFile
import app.tuivoz.files.rememberSaveTextFile
import app.tuivoz.settings.AppSettings
import app.tuivoz.settings.SettingsDefaults
import app.tuivoz.stickers.StickerAlbum
import app.tuivoz.stickers.StickerImage
import app.tuivoz.stickers.StickerRules
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupSettingsTab(graph: AppGraph) {
    val tv = tvColors()
    val context = LocalContext.current.applicationContext
    val settings by graph.settings.settings.collectAsState()
    val filters by graph.filters.filters.collectAsState()
    val albums by graph.stickers.albums.collectAsState()
    val recent by graph.stickers.recent.collectAsState()
    var status by remember { mutableStateOf<String?>(null) }

    val saveBackup = rememberSaveTextFile { result ->
        when (result) {
            is SaveTextFileResult.Success -> {
                status = "Đã lưu bản sao lưu."
                toast(context, "Đã lưu bản sao lưu.")
            }
            is SaveTextFileResult.Error -> {
                status = result.message
                toast(context, result.message)
            }
            SaveTextFileResult.Cancelled -> Unit
        }
    }

    val openBackup = rememberPickTextFile { result ->
        when (result) {
            is PickTextFilesResult.Success -> {
                val file = result.files.firstOrNull()
                if (file == null) {
                    val message = "Không đọc được tệp."
                    status = message
                    toast(context, message)
                } else {
                    try {
                        restoreBackupJson(graph, file.text)
                        status = "Đã phục hồi cài đặt."
                        toast(context, "Đã phục hồi cài đặt.")
                    } catch (e: Exception) {
                        val message = e.message ?: "Tệp JSON không hợp lệ."
                        status = message
                        toast(context, message)
                    }
                }
            }
            is PickTextFilesResult.Error -> {
                status = result.message
                toast(context, result.message)
            }
            PickTextFilesResult.Cancelled -> Unit
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Text(
            "Sao lưu và phục hồi cài đặt bằng tệp JSON qua trình chọn tệp của Android.",
            color = tv.dimmed,
            fontSize = 13.sp
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvButton(
                text = "Sao lưu ra tệp",
                onClick = {
                    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                    saveBackup("tuivoz-backup-$stamp.json", buildBackupJson(settings, filters, albums, recent))
                },
                small = true
            )
            TvButton(
                text = "Phục hồi từ tệp",
                onClick = { openBackup() },
                primary = false,
                small = true
            )
        }
        status?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = tv.dimmed, fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Bản sao lưu gồm settings, bộ lọc, sticker album và sticker gần đây.",
            color = tv.dimmed,
            fontSize = 12.sp
        )
    }
}

private fun buildBackupJson(
    settings: AppSettings,
    filters: List<UserFilter>,
    albums: List<StickerAlbum>,
    recent: List<StickerImage>
): String {
    val out = JSONObject()
    out.put("settings", SettingsDefaults.toJson(settings))
    out.put("filters", FilterEngine.filtersToJsonArray(filters))
    out.put("albums", StickerRules.albumsToJsonArray(albums))
    out.put("recent", StickerRules.imagesToJsonArray(recent))
    return out.toString(2)
}

private fun restoreBackupJson(graph: AppGraph, text: String) {
    if (text.isBlank()) throw IllegalArgumentException("Tệp JSON rỗng.")
    val root = try {
        JSONObject(text)
    } catch (_: Exception) {
        throw IllegalArgumentException("Tệp JSON không hợp lệ.")
    }
    val settingsObj = root.obj("settings") ?: root
    graph.settings.save(SettingsDefaults.fromJson(settingsObj))
    root.optJSONArray("filters")?.let { arr ->
        graph.filters.restore(FilterEngine.parseFilters(arr), addOnly = false)
    }
    root.optJSONArray("albums")?.let { arr ->
        graph.stickers.restoreAlbums(StickerRules.parseAlbums(arr), addOnly = false)
    }
    root.optJSONArray("recent")?.let { arr ->
        graph.stickers.restoreRecent(StickerRules.parseImages(arr), addOnly = false)
    }
}

