/** Appearance and system settings tabs. */
package app.tuivoz.feature

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.core.AppGraph
import app.tuivoz.core.normalizeTuiVozBaseUrl
import app.tuivoz.data.findUserByName
import app.tuivoz.settings.AnonMimic as SettingsAnonMimic
import app.tuivoz.settings.SettingsDefaults
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.launch

@Composable
fun AppearanceSettingsTab(graph: AppGraph) {
    val settings by graph.settings.settings.collectAsState()
    Block(title = "Giao diện") {
        Column(Modifier.padding(12.dp)) {
            SectionTitle("Chọn giao diện")
            SettingsDefaults.THEME_MODES.forEach { mode ->
                OptionRow(
                    label = SettingsDefaults.THEME_LABELS[mode] ?: mode,
                    selected = settings.theme == mode,
                    desc = when (mode) {
                        "auto" -> "Theo thiết lập sáng/tối của hệ điều hành."
                        "light" -> "Luôn dùng bảng màu sáng."
                        "dark" -> "Luôn dùng bảng màu tối cho vùng nội dung. Thanh trên cùng giữ nguyên."
                        else -> "Bảng màu tối Catppuccin Mocha."
                    }
                ) { graph.settings.setTheme(mode) }
            }
            Spacer(Modifier.height(10.dp))
            SectionTitle("Phông chữ")
            SettingsDefaults.FONTS.forEach { font ->
                OptionRow(
                    label = SettingsDefaults.FONT_LABELS[font] ?: font,
                    selected = settings.font == font,
                    desc = when (font) {
                        "system" -> "Dùng phông có sẵn của máy."
                        "be-vietnam", "be-vietnam-pro" -> "Phông mặc định của TuiVoz (fallback hệ thống trên Android)."
                        "segoe-ui" -> "Segoe UI / sans-serif hệ thống."
                        "cantarell" -> "Cantarell / sans-serif hệ thống."
                        "roboto" -> "Roboto / sans-serif hệ thống."
                        else -> "SF Pro Display / sans-serif hệ thống."
                    }
                ) { graph.settings.setFont(font) }
            }
            Spacer(Modifier.height(10.dp))
            SectionTitle("Cỡ chữ")
            SizeSlider(
                label = "Cỡ chữ bài viết",
                value = settings.postSize,
                hint = "Cỡ chữ phần nội dung bài viết, tính theo % so với mặc định."
            ) { graph.settings.setPostSize(it) }
            Spacer(Modifier.height(8.dp))
            SizeSlider(
                label = "Cỡ chữ giao diện",
                value = settings.uiSize,
                hint = "Cỡ chữ danh sách chủ đề, thanh trên cùng, nút, biểu mẫu và cài đặt."
            ) { graph.settings.setUiSize(it) }
        }
    }
}

@Composable
fun SystemSettingsTab(graph: AppGraph) {
    val tv = tvColors()
    val context = LocalContext.current
    val settings by graph.settings.settings.collectAsState()
    val scope = rememberCoroutineScope()
    var mimicInput by remember { mutableStateOf("") }
    var mimicError by remember { mutableStateOf<String?>(null) }
    var baseUrl by remember { mutableStateOf(graph.prefs.baseUrl) }
    var baseUrlError by remember { mutableStateOf<String?>(null) }
    Block(title = "Hệ thống") {
        Column(Modifier.padding(12.dp)) {
            SectionTitle("Máy chủ API")
            Text(
                "Link TuiVoz dùng để gọi API. Có thể dán domain hoặc link đầy đủ; app sẽ tự lấy domain gốc.",
                color = tv.dimmed,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(4.dp))
            TvTextField(
                value = baseUrl,
                onValueChange = {
                    baseUrl = it
                    baseUrlError = null
                },
                label = "Link TuiVoz",
                placeholder = "https://tuivoz.vercel.app",
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            if (baseUrlError != null) Text(baseUrlError.orEmpty(), color = tv.dangerText, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            TvButton("Lưu máy chủ", onClick = {
                val clean = normalizeTuiVozBaseUrl(baseUrl)
                if (clean == null) {
                    baseUrlError = "Link TuiVoz không hợp lệ. Ví dụ: https://tuivoz.vercel.app"
                } else {
                    graph.prefs.baseUrl = clean
                    graph.catalogs.invalidate()
                    baseUrl = graph.prefs.baseUrl
                    baseUrlError = null
                    toast(context, "Đã lưu máy chủ.")
                }
            }, small = true)
            Spacer(Modifier.height(10.dp))
            SectionTitle("Cuộn vô hạn")
            SettingsDefaults.SCROLL_MODES.forEach { mode ->
                OptionRow(
                    label = SettingsDefaults.SCROLL_LABELS[mode] ?: mode,
                    selected = settings.infiniteScroll == mode,
                    desc = when (mode) {
                        "on" -> "Tự nối trang kế tiếp khi cuộn tới cuối."
                        "manual" -> "Hiện nút trong thanh số trang."
                        else -> "Chỉ dùng thanh số trang."
                    }
                ) { graph.settings.setInfiniteScroll(mode) }
            }
            Spacer(Modifier.height(10.dp))
            SectionTitle("Tiết kiệm dữ liệu")
            SettingsDefaults.DATA_SAVING_MODES.forEach { mode ->
                OptionRow(
                    label = SettingsDefaults.DATA_SAVING_LABELS[mode] ?: mode,
                    selected = settings.dataSaving == mode,
                    desc = when (mode) {
                        "auto" -> "Bật khi thiết bị dùng dữ liệu di động / Data Saver."
                        "on" -> "Áp dụng mọi biện pháp tiết kiệm ở mọi nơi."
                        else -> "Không bao giờ tiết kiệm."
                    }
                ) { graph.settings.setDataSaving(mode) }
            }
            Spacer(Modifier.height(10.dp))
            SectionTitle("Thành viên bị ban (KIA)")
            SettingsDefaults.BANNED_USER_MODES.forEach { mode ->
                OptionRow(
                    label = SettingsDefaults.BANNED_USERS_LABELS[mode] ?: mode,
                    selected = settings.bannedUsers == mode,
                    desc = when (mode) {
                        "off" -> "Tên nick hiện như bình thường."
                        "smart" -> "Chỉ kiểm tra khi mở hồ sơ."
                        else -> "Gạch ngang mọi nick bị ban (tốn API nhất)."
                    }
                ) { graph.settings.setBannedUsers(mode) }
            }
            Spacer(Modifier.height(10.dp))
            SectionTitle("Số liệu đầy đủ")
            SettingsDefaults.FULL_NUMBERS_MODES.forEach { mode ->
                OptionRow(
                    label = SettingsDefaults.FULL_NUMBERS_LABELS[mode] ?: mode,
                    selected = settings.fullNumbers == mode
                ) { graph.settings.setFullNumbers(mode) }
            }
            Spacer(Modifier.height(10.dp))
            SectionTitle("Tính năng")
            SettingSwitch("Tải ảnh về máy", settings.imageDownload) { graph.settings.setImageDownload(it) }
            SettingSwitch("Nút chụp ảnh bài viết", settings.postScreenshot) { graph.settings.setPostScreenshot(it) }
            SettingSwitch("Avatar tĩnh", settings.staticAvatars) { graph.settings.setStaticAvatars(it) }
            SettingSwitch("Ủng hộ voz.vn (beacon)", settings.vozSupport) { graph.settings.setVozSupport(it) }
            SettingSwitch("Bật thông báo đẩy (polling)", settings.pushEnabled) { graph.settings.setPushEnabled(it) }
            SettingSwitch("Hiện tên người thả cảm xúc", settings.reactorNames) { graph.settings.setReactorNames(it) }
            SettingSwitch("Proxy ảnh qua TuiVoz", settings.proxyImages) { graph.settings.setProxyImages(it) }
            SettingSwitch("Tối ưu ảnh bài viết", settings.imageOptimize) { graph.settings.setImageOptimize(it) }
            SettingSwitch("Tự ẩn thanh trên cùng khi cuộn", settings.autoHideChrome) { graph.settings.setAutoHideChrome(it) }
            SettingSwitch("Gộp phím tắt vào header", settings.mergeShortcuts) { graph.settings.setMergeShortcuts(it) }
            Spacer(Modifier.height(10.dp))
            SectionTitle("Chế độ ẩn danh")
            SettingsDefaults.ANON_MODES.forEach { mode ->
                OptionRow(
                    label = SettingsDefaults.ANON_LABELS[mode] ?: mode,
                    selected = settings.anonMode == mode,
                    desc = when (mode) {
                        "off" -> "Hiện đúng tên và ảnh đại diện của bạn."
                        "hide" -> "Ẩn tên và ảnh đại diện của bạn ở thanh trên cùng."
                        else -> "Dùng tên và ảnh đại diện thành viên khác."
                    }
                ) { graph.settings.setAnonMode(mode) }
            }
            if (settings.anonMode == "mimic") {
                Spacer(Modifier.height(6.dp))
                settings.anonMimic?.let { mimic ->
                    Text("Đang giả: ${mimic.username}", color = tv.dimmed, fontSize = 12.sp)
                }
                TvTextField(
                    value = mimicInput,
                    onValueChange = { mimicInput = it },
                    label = "Tên thành viên hoặc link hồ sơ",
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                if (mimicError != null) Text(mimicError.orEmpty(), color = tv.dangerText, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                TvButton("Đặt người giả", onClick = {
                    val input = mimicInput.trim()
                    if (input.isBlank()) return@TvButton
                    scope.launch {
                        try {
                            val username = if (input.startsWith("http")) {
                                Regex("/u/([^/?#]+)").find(input)?.groupValues?.get(1)
                                    ?: throw IllegalStateException("Link hồ sơ không hợp lệ.")
                            } else input.trimStart('@')
                            val user = graph.api.findUserByName(username)
                            graph.settings.setAnonMimic(SettingsAnonMimic(user.userId, user.username, user.avatarUrls))
                            mimicError = null
                            mimicInput = ""
                        } catch (e: Exception) {
                            mimicError = e.message ?: "Không đặt được."
                        }
                    }
                }, small = true)
            }
            SettingSwitch("Ẩn cột trả lời nhanh khi ẩn danh", settings.anonHideReply) { graph.settings.setAnonHideReply(it) }
        }
    }
}
