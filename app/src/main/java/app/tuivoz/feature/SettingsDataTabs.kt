/** Backup/restore and account/server settings tabs. */
package app.tuivoz.feature

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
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
import app.tuivoz.settings.SettingsDefaults
import app.tuivoz.stickers.StickerAlbum
import app.tuivoz.stickers.StickerRules
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun BackupSettingsTab(graph: AppGraph) {
    val tv = tvColors()
    val context = LocalContext.current
    val settings by graph.settings.settings.collectAsState()
    val filters by graph.filters.filters.collectAsState()
    val albums by graph.stickers.albums.collectAsState()
    val recent by graph.stickers.recent.collectAsState()
    var backupText by remember { mutableStateOf("") }
    var importText by remember { mutableStateOf("") }
    Block(title = "Sao lưu / phục hồi") {
        Column(Modifier.padding(12.dp)) {
            Text(
                "Xuất/nhập JSON gồm settings, bộ lọc, sticker album và phím tắt.",
                color = tv.dimmed,
                fontSize = 13.sp
            )
            Spacer(Modifier.height(8.dp))
            Row {
                TvButton("Tạo bản sao lưu", onClick = {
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
                    backupText = out.toString()
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("tuivoz-backup", backupText))
                    toast(context, "Đã tạo và copy JSON sao lưu.")
                }, small = true)
            }
            Spacer(Modifier.height(6.dp))
            TvTextField(
                value = backupText,
                onValueChange = { backupText = it },
                label = "JSON sao lưu",
                modifier = Modifier.fillMaxWidth(),
                minHeight = 120.dp
            )
            Spacer(Modifier.height(8.dp))
            TvTextField(
                value = importText,
                onValueChange = { importText = it },
                label = "Dán JSON để phục hồi",
                modifier = Modifier.fillMaxWidth(),
                minHeight = 120.dp
            )
            Spacer(Modifier.height(6.dp))
            TvButton("Phục hồi", onClick = {
                if (importText.isBlank()) return@TvButton
                try {
                    val root = JSONObject(importText)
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
                        val list = ArrayList<app.tuivoz.stickers.StickerImage>()
                        for (i in 0 until arr.length()) {
                            StickerRules.normalizeImage(arr.optJSONObject(i))?.let { list.add(it) }
                        }
                        graph.stickers.restoreRecent(list, addOnly = false)
                    }
                    toast(context, "Đã phục hồi cài đặt.")
                } catch (e: Exception) {
                    toast(context, e.message ?: "JSON không hợp lệ.")
                }
            }, small = true)
        }
    }
}

@Composable
fun AccountSettingsTab(graph: AppGraph, onLoggedOut: () -> Unit) {
    val tv = tvColors()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session by graph.appState.session.collectAsState()
    Block(title = "Tài khoản") {
        Column(Modifier.padding(12.dp)) {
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
}
