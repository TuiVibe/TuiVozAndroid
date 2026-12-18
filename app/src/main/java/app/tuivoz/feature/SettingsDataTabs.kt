/** Backup/restore and account/server settings tabs. */
package app.tuivoz.feature

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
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
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupSettingsTab(graph: AppGraph) {
    val tv = tvColors()
    val context = LocalContext.current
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
    val fArr = JSONArray()
    filters.forEach { fArr.put(FilterEngine.toJson(it)) }
    out.put("filters", fArr)
    val aArr = JSONArray()
    albums.forEach { aArr.put(StickerRules.toJson(it)) }
    out.put("albums", aArr)
    val rArr = JSONArray()
    recent.forEach { rArr.put(StickerRules.toJson(it)) }
    out.put("recent", rArr)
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
        val list = ArrayList<UserFilter>()
        for (i in 0 until arr.length()) {
            FilterEngine.normalizeFilter(arr.optJSONObject(i))?.let { list.add(it) }
        }
        graph.filters.restore(list, addOnly = false)
    }
    root.optJSONArray("albums")?.let { arr ->
        val list = ArrayList<StickerAlbum>()
        for (i in 0 until arr.length()) {
            StickerRules.normalizeAlbum(arr.optJSONObject(i))?.let { list.add(it) }
        }
        graph.stickers.restoreAlbums(list, addOnly = false)
    }
    root.optJSONArray("recent")?.let { arr ->
        val list = ArrayList<StickerImage>()
        for (i in 0 until arr.length()) {
            StickerRules.normalizeImage(arr.optJSONObject(i))?.let { list.add(it) }
        }
        graph.stickers.restoreRecent(list, addOnly = false)
    }
}

@Composable
fun AccountSettingsTab(graph: AppGraph, onLoggedOut: () -> Unit) {
    val tv = tvColors()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session by graph.appState.session.collectAsState()
    Column(Modifier.fillMaxWidth()) {
            session.me?.let { me ->
                Text("Đang đăng nhập: ${me.username} (#${me.userId})", color = tv.text, fontSize = 14.sp)
            }
            Spacer(Modifier.height(8.dp))
            Text("Tài khoản trong phiên", color = tv.dimmed, fontSize = 12.sp)
            session.accounts.forEach { acc ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        acc.username + if (acc.userId == session.me?.userId) " (đang dùng)" else "",
                        color = tv.text,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (acc.userId != session.me?.userId) {
                        TvButton("Chuyển", onClick = {
                            scope.launch {
                                try {
                                    graph.appState.switchAccount(acc.userId)
                                    toast(context, "Đã chuyển sang ${acc.username}")
                                } catch (e: Exception) { toast(context, e.message ?: "Chuyển thất bại.") }
                            }
                        }, small = true, primary = false)
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("Đăng xuất", color = tv.dangerText, fontSize = 12.sp, modifier = Modifier.clickable {
                        scope.launch {
                            graph.appState.logout(acc.userId)
                            if (!graph.appState.isLoggedIn) onLoggedOut()
                        }
                    }.padding(4.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            TvButton("Đăng xuất tất cả", onClick = {
                scope.launch {
                    graph.appState.logout(null)
                    onLoggedOut()
                }
            }, danger = true, small = true)
    }
}
