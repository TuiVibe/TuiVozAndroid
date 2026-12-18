/** Settings shell: tab navigation and tab routing. */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.ChoiceChip
import app.tuivoz.ui.components.tvColors

private val TABS = listOf(
    "appearance" to "Giao diện",
    "system" to "Hệ thống",
    "shortcuts" to "Phím tắt",
    "filters" to "Bộ lọc",
    "stickers" to "Sticker",
    "forum" to "Forum",
    "backup" to "Sao lưu",
    "account" to "Tài khoản"
)

@Composable
fun SettingsScreen(
    onOpenForumLogin: () -> Unit,
    onOpenStickerManager: () -> Unit,
    onLoggedOut: () -> Unit
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val graph = TuiVozApp.graph
    var tab by remember { mutableStateOf("appearance") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = PaddingValues(bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Block(title = "Cài đặt") {
                Text(
                    "Các thiết lập chỉ lưu trên thiết bị này, không gửi lên voz.vn.",
                    color = tv.dimmed,
                    fontSize = (12 * uiScale).sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TABS.forEach { (id, label) ->
                    ChoiceChip(label, tab == id) { tab = id }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth()) {
                when (tab) {
                    "appearance" -> AppearanceSettingsTab(graph)
                    "system" -> SystemSettingsTab(graph)
                    "shortcuts" -> ShortcutsSettingsTab(graph)
                    "filters" -> FiltersSettingsTab(graph)
                    "stickers" -> StickersSettingsTab(graph, onOpenStickerManager)
                    "forum" -> ForumSettingsTab(graph, onOpenForumLogin)
                    "backup" -> BackupSettingsTab(graph)
                    "account" -> AccountSettingsTab(graph, onLoggedOut)
                }
            }
        }
    }
}
