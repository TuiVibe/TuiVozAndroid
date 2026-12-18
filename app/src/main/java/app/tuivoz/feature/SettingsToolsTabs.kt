/** Shortcuts, filters, stickers, and forum proxy settings tabs. */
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
import androidx.compose.material3.Checkbox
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
import app.tuivoz.core.str
import app.tuivoz.filters.FilterDefs
import app.tuivoz.filters.UserFilter
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.DividerLine
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.openUrl
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.launch

@Composable
fun ShortcutsSettingsTab(graph: AppGraph) {
    val tv = tvColors()
    val settings by graph.settings.settings.collectAsState()
    var shortcutName by remember { mutableStateOf("") }
    var shortcutUrl by remember { mutableStateOf("") }
    var shortcutError by remember { mutableStateOf<String?>(null) }
    Block(title = "Phím tắt", extra = "${settings.navShortcuts.size}") {
        Column(Modifier.padding(12.dp)) {
            settings.navShortcuts.forEachIndexed { index, shortcut ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${index + 1}", color = tv.dimmed, fontSize = 12.sp, modifier = Modifier.width(22.dp))
                    Column(Modifier.weight(1f)) {
                        Text(shortcut.name, color = tv.text, fontSize = 14.sp)
                        Text(shortcut.url, color = tv.dimmed, fontSize = 11.sp)
                    }
                    Text("↑", color = if (index > 0) tv.link else tv.dimmed, modifier = Modifier.clickable(enabled = index > 0) {
                        graph.settings.moveShortcut(shortcut.id, index - 1)
                    }.padding(4.dp))
                    Text("↓", color = if (index < settings.navShortcuts.lastIndex) tv.link else tv.dimmed, modifier = Modifier.clickable(enabled = index < settings.navShortcuts.lastIndex) {
                        graph.settings.moveShortcut(shortcut.id, index + 1)
                    }.padding(4.dp))
                    Text("Xoá", color = tv.dangerText, fontSize = 12.sp, modifier = Modifier.clickable {
                        graph.settings.removeShortcut(shortcut.id)
                    }.padding(4.dp))
                }
                if (index != settings.navShortcuts.lastIndex) DividerLine()
            }
            Spacer(Modifier.height(8.dp))
            TvTextField(
                value = shortcutName,
                onValueChange = { shortcutName = it.take(40) },
                label = "Tên",
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(Modifier.height(4.dp))
            TvTextField(
                value = shortcutUrl,
                onValueChange = { shortcutUrl = it },
                label = "Liên kết http(s) hoặc /f/...",
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            if (shortcutError != null) Text(shortcutError.orEmpty(), color = tv.dangerText, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            TvButton("Thêm phím tắt", onClick = {
                val err = graph.settings.addShortcut(shortcutName, shortcutUrl)
                shortcutError = err
                if (err == null) {
                    shortcutName = ""
                    shortcutUrl = ""
                }
            }, small = true)
        }
    }
}

@Composable
fun FiltersSettingsTab(graph: AppGraph) {
    val tv = tvColors()
    val filters by graph.filters.filters.collectAsState()
    var editingFilter by remember { mutableStateOf<UserFilter?>(null) }
    var showFilterEditor by remember { mutableStateOf(false) }
    Block(
        title = "Bộ lọc",
        extra = "${filters.size}",
        headerAction = {
            TvButton("+ Thêm bộ lọc", onClick = {
                editingFilter = null
                showFilterEditor = true
            }, small = true)
        }
    ) {
        Column {
            if (filters.isEmpty()) {
                Text("Chưa có bộ lọc nào. Thêm ở nút bên trên.", color = tv.dimmed, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
            }
            filters.forEachIndexed { index, filter ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = filter.enabled, onCheckedChange = { graph.filters.setEnabled(filter.id, it) })
                    Column(Modifier.weight(1f)) {
                        Text(filter.name.ifBlank { "Bộ lọc không tên" }, color = tv.text, fontSize = 14.sp)
                        Text(
                            "${filter.scopes.joinToString(" + ") { FilterDefs.SCOPES[it] ?: it }} · ${FilterDefs.filterSummary(filter)}",
                            color = tv.dimmed,
                            fontSize = 11.sp,
                            maxLines = 2
                        )
                    }
                    Text("↑", color = if (index > 0) tv.link else tv.dimmed, modifier = Modifier.clickable(enabled = index > 0) {
                        graph.filters.move(filter.id, index - 1)
                    }.padding(4.dp))
                    Text("↓", color = if (index < filters.lastIndex) tv.link else tv.dimmed, modifier = Modifier.clickable(enabled = index < filters.lastIndex) {
                        graph.filters.move(filter.id, index + 1)
                    }.padding(4.dp))
                    Text("Sửa", color = tv.link, fontSize = 12.sp, modifier = Modifier.clickable {
                        editingFilter = filter
                        showFilterEditor = true
                    }.padding(4.dp))
                    Text("Xoá", color = tv.dangerText, fontSize = 12.sp, modifier = Modifier.clickable {
                        graph.filters.remove(filter.id)
                    }.padding(4.dp))
                }
                if (index != filters.lastIndex) DividerLine()
            }
        }
    }
    if (showFilterEditor) {
        FilterEditorDialog(
            initial = editingFilter,
            onDismiss = { showFilterEditor = false },
            onSave = { filter ->
                if (editingFilter == null) graph.filters.add(filter) else graph.filters.update(filter)
                showFilterEditor = false
                editingFilter = null
            }
        )
    }
}

@Composable
fun StickersSettingsTab(graph: AppGraph, onOpenStickerManager: () -> Unit) {
    val tv = tvColors()
    val albums by graph.stickers.albums.collectAsState()
    val recent by graph.stickers.recent.collectAsState()
    Block(title = "Sticker", extra = "${albums.size} album · ${recent.size} gần đây") {
        Column(Modifier.padding(12.dp)) {
            Text(
                "Album sticker lưu trên thiết bị. Thêm album imgur, tạo album từ ảnh (upload pik.vn), quản lý gần đây.",
                color = tv.dimmed,
                fontSize = 13.sp
            )
            Spacer(Modifier.height(8.dp))
            TvButton("Mở quản lý sticker", onClick = onOpenStickerManager, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun ForumSettingsTab(graph: AppGraph, onOpenForumLogin: () -> Unit) {
    val tv = tvColors()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var forumStatus by remember { mutableStateOf("") }
    Block(title = "Forum & công cụ hỗ trợ") {
        Column(Modifier.padding(12.dp)) {
            val cookie = graph.prefs.forumCookie
            val xfCount = cookie.split(";").count { it.trim().startsWith("xf_") }
            Text(
                if (xfCount > 0) "Đã có $xfCount cookie xf_* cho forum proxy." else "Chưa có cookie forum. Đăng nhập qua WebView /forum/login/.",
                color = if (xfCount > 0) tv.successText else tv.dimmed,
                fontSize = 13.sp
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvButton("Đăng nhập forum", onClick = onOpenForumLogin, small = true)
                TvButton("Keep-alive", onClick = {
                    scope.launch {
                        try {
                            val res = graph.api.forumKeepAlive()
                            forumStatus = "Keep-alive: ok=${res.str("ok")} status=${res.str("status")} hasForumSession=${res.str("hasForumSession")}"
                        } catch (e: Exception) { forumStatus = e.message ?: "Keep-alive lỗi." }
                    }
                }, primary = false, small = true)
                TvButton("Session", onClick = {
                    scope.launch {
                        try {
                            val res = graph.api.forumSession()
                            forumStatus = "Forum session: loggedIn=${res.str("loggedIn")} userId=${res.str("userId")} hasForumSession=${res.str("hasForumSession")}"
                        } catch (e: Exception) { forumStatus = e.message ?: "Session lỗi." }
                    }
                }, primary = false, small = true)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvButton("Beacon", onClick = {
                    scope.launch {
                        try {
                            val res = graph.api.supportBeacon("d")
                            forumStatus = "Beacon: ok=${res.str("ok")} status=${res.str("status")} guest=${res.str("guest")}"
                        } catch (e: Exception) { forumStatus = e.message ?: "Beacon lỗi." }
                    }
                }, primary = false, small = true)
                TvButton("SAM telemetry", onClick = {
                    scope.launch {
                        try {
                            val res = graph.api.samTelemetry()
                            forumStatus = "SAM: items=${res.str("items")} tracked=${res.str("tracked")} xfr=${res.str("xfr")}"
                        } catch (e: Exception) { forumStatus = e.message ?: "SAM lỗi." }
                    }
                }, primary = false, small = true)
                TvButton("Tìm kiếm nâng cao", onClick = {
                    openUrl(context, graph.api.baseUrl + "/forum/search/")
                }, primary = false, small = true)
            }
            if (forumStatus.isNotBlank()) {
                Text(forumStatus, color = tv.text, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Push native dùng polling alerts/DM. Web Push cần forum cookie + subscription Web Push chuẩn (Android dùng FCM riêng).",
                color = tv.dimmed,
                fontSize = 11.sp
            )
        }
    }
}
