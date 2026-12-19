/** Settings shell: web-style header note, tabs, and tab routing. */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.DividerLine
import app.tuivoz.ui.components.rememberRestorableListState
import app.tuivoz.ui.components.tvColors

private val TABS = listOf(
    "appearance" to "Giao diện",
    "system" to "Hệ thống",
    "shortcuts" to "Phím tắt",
    "filters" to "Bộ lọc",
    "stickers" to "Sticker",
    "backup" to "Sao lưu / phục hồi",
    "forum" to "Forum",
    "account" to "Tài khoản"
)

@Composable
fun SettingsScreen(
    onOpenForumLogin: () -> Unit,
    onLoggedOut: () -> Unit
) {
    val tv = tvColors()
    val graph = TuiVozApp.graph
    var tab by rememberSaveable { mutableStateOf("appearance") }

    val listState = rememberRestorableListState(ready = true, resetKey = "settings-$tab")
    ScreenReadyWhen(true)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = PaddingValues(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Block(title = "Cài đặt") {
                Text(
                    "Các thiết lập dưới đây chỉ lưu trên thiết bị này, không gửi lên voz.vn.",
                    color = tv.dimmed,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }
        item {
            Block {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(tv.contentBgAlt)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.Bottom
                    ) {
                        TABS.forEach { (id, label) ->
                            val active = tab == id
                            Column(
                                modifier = Modifier
                                    .clickable { tab = id }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    label,
                                    color = if (active) tv.link else tv.dimmed,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .background(if (active) tv.link else Color.Transparent)
                                )
                            }
                        }
                    }
                    DividerLine(color = tv.border)
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        when (tab) {
                            "appearance" -> AppearanceSettingsTab(graph)
                            "system" -> SystemSettingsTab(graph)
                            "shortcuts" -> ShortcutsSettingsTab(graph)
                            "filters" -> FiltersSettingsTab(graph)
                            "stickers" -> StickersSettingsTab(graph)
                            "backup" -> BackupSettingsTab(graph)
                            "forum" -> ForumSettingsTab(graph, onOpenForumLogin)
                            "account" -> AccountSettingsTab(graph, onLoggedOut)
                        }
                    }
                }
            }
        }
    }
}