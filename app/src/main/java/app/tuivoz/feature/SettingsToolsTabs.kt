/** Shortcuts, filters, stickers, and forum proxy settings tabs. */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.core.AppGraph
import app.tuivoz.core.str
import app.tuivoz.filters.FilterDefs
import app.tuivoz.filters.UserFilter
import app.tuivoz.ui.components.DividerLine
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.openUrl
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.launch

@Composable
private fun ReorderButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    val tv = tvColors()
    Column(
        modifier = Modifier
            .size(28.dp)
            .background(tv.surface, RoundedCornerShape(3.dp))
            .border(1.dp, tv.border, RoundedCornerShape(3.dp))
            .clickable(enabled = enabled) { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text, color = if (enabled) tv.text else tv.dimmed.copy(alpha = 0.4f), fontSize = 14.sp)
    }
}

@Composable
fun ShortcutsSettingsTab(graph: AppGraph) {
    val tv = tvColors()
    val settings by graph.settings.settings.collectAsState()
    var shortcutName by remember { mutableStateOf("") }
    var shortcutUrl by remember { mutableStateOf("") }
    var shortcutError by remember { mutableStateOf<String?>(null) }

    Text("${settings.navShortcuts.size} phím tắt", color = tv.dimmed, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
    HintText("Phím tắt hiện cạnh Bài mới trên thanh trên cùng, theo thứ tự từ trên xuống dưới, trái sang phải. Kéo thả hoặc dùng nút ↑/↓ trên mobile để đổi thứ tự.")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tv.surface, RoundedCornerShape(4.dp))
            .border(1.dp, tv.border, RoundedCornerShape(4.dp))
            .padding(bottom = 12.dp)
    ) {
        if (settings.navShortcuts.isEmpty()) {
            Text(
                "Chưa có phím tắt nào. Thêm ở khung bên dưới.",
                color = tv.dimmed,
                fontSize = 14.sp,
                modifier = Modifier.fillMaxWidth().padding(14.dp)
            )
        }
        settings.navShortcuts.forEachIndexed { index, shortcut ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${index + 1}", color = tv.dimmed, fontSize = 12.sp, modifier = Modifier.width(18.dp))
                Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                    Text(shortcut.name, color = tv.link, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(shortcut.url, color = tv.dimmed, fontSize = 12.sp)
                }
                ReorderButton("↑", index > 0) { graph.settings.moveShortcut(shortcut.id, index - 1) }
                Spacer(Modifier.width(3.dp))
                ReorderButton("↓", index < settings.navShortcuts.lastIndex) { graph.settings.moveShortcut(shortcut.id, index + 1) }
                Spacer(Modifier.width(4.dp))
                Text(
                    "Xoá",
                    color = tv.dangerText,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable { graph.settings.removeShortcut(shortcut.id) }.padding(4.dp)
                )
            }
            if (index != settings.navShortcuts.lastIndex) DividerLine(color = tv.border)
        }
    }
    Spacer(Modifier.height(14.dp))
    TvTextField(
        value = shortcutName,
        onValueChange = { shortcutName = it.take(40) },
        label = "Tên phím tắt",
        placeholder = "Ví dụ: Overclock",
        modifier = Modifier.fillMaxWidth(),
        singleLine = true
    )
    Spacer(Modifier.height(12.dp))
    TvTextField(
        value = shortcutUrl,
        onValueChange = { shortcutUrl = it },
        label = "Liên kết",
        placeholder = "Ví dụ: http://localhost:3111/f/overclocking-cooling-modding.6/",
        modifier = Modifier.fillMaxWidth(),
        singleLine = true
    )
    if (shortcutError != null) {
        Text(shortcutError.orEmpty(), color = tv.dangerText, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
    Spacer(Modifier.height(10.dp))
    TvButton("Thêm phím tắt", onClick = {
        val err = graph.settings.addShortcut(shortcutName, shortcutUrl)
        shortcutError = err
        if (err == null) {
            shortcutName = ""
            shortcutUrl = ""
        }
    })
}

@Composable
fun FiltersSettingsTab(graph: AppGraph) {
    val tv = tvColors()
    val filters by graph.filters.filters.collectAsState()
    var editingFilter by remember { mutableStateOf<UserFilter?>(null) }
    var showFilterEditor by remember { mutableStateOf(false) }

    Text("${filters.size} bộ lọc", color = tv.dimmed, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
    HintText("Bộ lọc chạy theo thứ tự từ trên xuống dưới — bộ lọc khớp đầu tiên được áp dụng. Kéo thả hoặc dùng nút ↑/↓ trên mobile để đổi ưu tiên.")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tv.surface, RoundedCornerShape(4.dp))
            .border(1.dp, tv.border, RoundedCornerShape(4.dp))
    ) {
        if (filters.isEmpty()) {
            Text(
                "Chưa có bộ lọc nào. Thêm ở nút bên dưới.",
                color = tv.dimmed,
                fontSize = 14.sp,
                modifier = Modifier.fillMaxWidth().padding(14.dp)
            )
        }
        filters.forEachIndexed { index, filter ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = filter.enabled,
                    onCheckedChange = { graph.filters.setEnabled(filter.id, it) },
                    colors = CheckboxDefaults.colors(checkedColor = tv.link, uncheckedColor = tv.dimmed, checkmarkColor = tv.surface)
                )
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(
                        filter.name.ifBlank { "Bộ lọc không tên" },
                        color = tv.link,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "${filter.scopes.joinToString(" + ") { FilterDefs.SCOPES[it] ?: it }} · ${FilterDefs.filterSummary(filter)}",
                        color = tv.dimmed,
                        fontSize = 12.sp,
                        maxLines = 2
                    )
                }
                ReorderButton("↑", index > 0) { graph.filters.move(filter.id, index - 1) }
                Spacer(Modifier.width(3.dp))
                ReorderButton("↓", index < filters.lastIndex) { graph.filters.move(filter.id, index + 1) }
                Spacer(Modifier.width(4.dp))
                Text(
                    "Sửa",
                    color = tv.link,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable {
                        editingFilter = filter
                        showFilterEditor = true
                    }.padding(4.dp)
                )
                Text(
                    "Xoá",
                    color = tv.dangerText,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable { graph.filters.remove(filter.id) }.padding(4.dp)
                )
            }
            if (index != filters.lastIndex) DividerLine(color = tv.border)
        }
    }
    Spacer(Modifier.height(10.dp))
    TvButton("+ Thêm bộ lọc", onClick = {
        editingFilter = null
        showFilterEditor = true
    })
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
    Text("${albums.size} album · ${recent.size} gần đây", color = tv.dimmed, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
    HintText("Album sticker dùng trong nút Sticker ở thanh công cụ soạn thảo. Thêm album từ imgur (tải ảnh về máy dưới dạng base64) hoặc tạo album từ ảnh tự chọn.")
    TvButton("Mở quản lý sticker", onClick = onOpenStickerManager, modifier = Modifier.fillMaxWidth())
}

@Composable
fun ForumSettingsTab(graph: AppGraph, onOpenForumLogin: () -> Unit) {
    val tv = tvColors()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var forumStatus by remember { mutableStateOf("") }
    SectionTitle("Forum & công cụ hỗ trợ", first = true)
    val cookie = graph.prefs.forumCookie
    val xfCount = cookie.split(";").count { it.trim().startsWith("xf_") }
    HintText(
        if (xfCount > 0) "Đã có $xfCount cookie xf_* cho forum proxy." else "Chưa có cookie forum. Đăng nhập qua WebView /forum/login/."
    )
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
    HintText("Push native dùng polling alerts/DM. Web Push cần forum cookie + subscription Web Push chuẩn (Android dùng FCM riêng).")
}