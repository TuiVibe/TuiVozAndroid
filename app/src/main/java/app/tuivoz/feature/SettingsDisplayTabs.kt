/** Appearance and system settings tabs matching TuiVoz web. */
package app.tuivoz.feature

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.core.AppGraph
import app.tuivoz.core.normalizeTuiVozBaseUrl
import app.tuivoz.data.findUserByName
import app.tuivoz.settings.AnonMimic as SettingsAnonMimic
import app.tuivoz.settings.SettingsDefaults
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.launch

@Composable
fun AppearanceSettingsTab(graph: AppGraph) {
    val settings by graph.settings.settings.collectAsState()
    SectionTitle("Chọn giao diện", first = true)
    HintText("Sáng/tối chỉ áp dụng cho vùng nội dung. Thanh trên cùng và thanh điều hướng giữ nguyên kiểu voz.vn.")
    SettingsDefaults.THEME_MODES.forEach { mode ->
        OptionRow(
            label = SettingsDefaults.THEME_LABELS[mode] ?: mode,
            selected = settings.theme == mode,
            desc = when (mode) {
                "auto" -> "Theo thiết lập sáng/tối của hệ điều hành và đổi theo khi bạn đổi cài đặt hệ thống."
                "light" -> "Luôn dùng bảng màu sáng."
                "dark" -> "Luôn dùng bảng màu tối cho vùng nội dung. Thanh trên cùng và thanh điều hướng giữ nguyên."
                else -> "Bảng màu tối Catppuccin Mocha."
            }
        ) { graph.settings.setTheme(mode) }
    }
    SectionTitle("Phông chữ")
    HintText("Phông nằm trong máy chủ của trang này và chỉ được tải khi bạn chọn, nên mặc định không tốn thêm dữ liệu.")
    SettingsDefaults.FONTS.forEach { font ->
        OptionRow(
            label = SettingsDefaults.FONT_LABELS[font] ?: font,
            selected = settings.font == font,
            desc = when (font) {
                "system" -> "Dùng phông có sẵn của máy, không tải thêm gì."
                "roboto" -> "Tải phông Roboto (400/500/700) kèm chữ Việt, chỉ tải khi bạn chọn."
                "cantarell" -> "Tải phông Cantarell (400/600) kèm chữ Việt, chỉ tải khi bạn chọn."
                "be-vietnam-pro" -> "Tải phông Be Vietnam Pro (400/500/700) kèm chữ Việt, chỉ tải khi bạn chọn."
                "be-vietnam" -> "Tải phông Be Vietnam (400/500/700 + nghiêng) kèm chữ Việt, chỉ tải khi bạn chọn."
                "sf-pro-display" -> "Tải phông SF Pro Display (400/500/700 + nghiêng) kèm chữ Việt, chỉ tải khi bạn chọn."
                else -> "Tải phông Segoe UI (400/600 + nghiêng) kèm chữ Việt, chỉ tải khi bạn chọn. Trên Windows vốn đã có sẵn phông này."
            }
        ) { graph.settings.setFont(font) }
    }
    SectionTitle("Cỡ chữ")
    HintText("Tính theo % so với cỡ mặc định (100%). Hai mục dưới đây độc lập nhau nên có thể chỉnh riêng phần nội dung bài viết.")
    SizeSlider(
        label = "Cỡ chữ nội dung bài viết",
        value = settings.postSize,
        hint = "Cỡ chữ của phần nội dung bài viết, tính theo % so với mặc định. Không ảnh hưởng tới phần tên, ngày tháng hay nút bên dưới bài."
    ) { graph.settings.setPostSize(it) }
    SizeSlider(
        label = "Cỡ chữ những chỗ khác",
        value = settings.uiSize,
        hint = "Cỡ chữ của mọi chỗ khác: danh sách chủ đề, thanh trên cùng, nút, biểu mẫu và trang cài đặt."
    ) { graph.settings.setUiSize(it) }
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

    SectionTitle("Tiết kiệm dữ liệu", first = true)
    HintText("Giảm dữ liệu tiêu thụ khi đọc: dừng đếm thông báo nền, nhúng video chỉ tải khi bấm (YouTube, TikTok, Facebook, Vimeo, Douyin), danh sách cảm xúc hiện số đếm thay vì tải tên từng người, không kiểm tra ảnh đại diện động, không tự nối trang trước khi cần, không gửi số liệu thống kê.")
    SettingsDefaults.DATA_SAVING_MODES.forEach { mode ->
        OptionRow(
            label = SettingsDefaults.DATA_SAVING_LABELS[mode] ?: mode,
            selected = settings.dataSaving == mode,
            desc = when (mode) {
                "auto" -> "Bật khi trình duyệt báo đang dùng dữ liệu di động, Data Saver, hoặc mạng 2G (Chrome và trình duyệt Chromium trên Android). Firefox không đọc được tín hiệu này — dùng Bật/Tắt thủ công. WiFi và máy tính giữ nguyên như bình thường."
                "on" -> "Áp dụng mọi biện pháp tiết kiệm ở mọi nơi, mọi thiết bị."
                else -> "Không bao giờ tiết kiệm, kể cả khi thiết bị báo."
            }
        ) { graph.settings.setDataSaving(mode) }
    }

    SectionTitle("Hiện thị số liệu không rút gọn")
    HintText("voz.vn rút gọn số liệu (13K, 1M) và thời gian tương đối (3 giờ trước). Bật mục này để thấy số đầy đủ và mốc thời gian chính xác.")
    SettingsDefaults.FULL_NUMBERS_MODES.forEach { mode ->
        OptionRow(
            label = SettingsDefaults.FULL_NUMBERS_LABELS[mode] ?: mode,
            selected = settings.fullNumbers == mode,
            desc = when (mode) {
                "off" -> "Giữ nguyên kiểu voz.vn: 13K bài viết, 3 giờ trước, năm tham gia."
                "thread" -> "Chỉ trong chủ đề: số bài viết, điểm, số trả lời/lượt xem và thời gian hiện đầy đủ. Danh sách ngoài chủ đề vẫn rút gọn."
                else -> "Toàn bộ web: mọi số liệu và mốc thời gian đều hiện đầy đủ, kể cả danh sách chủ đề, hồ sơ và trang chủ."
            }
        ) { graph.settings.setFullNumbers(mode) }
    }

    SectionTitle("Thanh trên cùng")
    SettingSwitch(
        label = "Tự ẩn thanh trên cùng khi cuộn xuống",
        checked = settings.autoHideChrome,
        desc = "Thanh chứa logo, phím tắt và avatar tự thu lại khi cuộn xuống, hiện lại khi cuộn lên (giống voz.vn mobile). Tắt mục này để luôn hiển thị."
    ) { graph.settings.setAutoHideChrome(it) }
    SettingSwitch(
        label = "Hiển thị thanh phím tắt chung với tên người dùng",
        checked = settings.mergeShortcuts,
        desc = "Gộp phím tắt lên cùng hàng với tên người dùng, hộp thư, thông báo và tìm kiếm — ẩn logo VOZ và thanh phím tắt riêng. Phím tắt không vừa màn hình tự gom vào nút “…” (không xuống dòng)."
    ) { graph.settings.setMergeShortcuts(it) }

    SectionTitle("Chế độ ẩn danh")
    SettingsDefaults.ANON_MODES.forEach { mode ->
        OptionRow(
            label = SettingsDefaults.ANON_LABELS[mode] ?: mode,
            selected = settings.anonMode == mode,
            desc = when (mode) {
                "off" -> "Hiện đúng tên và ảnh đại diện tài khoản của bạn."
                "hide" -> "Ẩn tên và ảnh đại diện của bạn ở thanh trên cùng và cột trả lời nhanh trong chủ đề."
                else -> "Dùng tên và ảnh đại diện của một thành viên khác thay cho của bạn ở hai vị trí trên. Dán liên kết hồ sơ hoặc nhập tên thành viên vào ô bên dưới."
            }
        ) { graph.settings.setAnonMode(mode) }
    }
    if (settings.anonMode == "mimic") {
        Text(
            "Hồ sơ thành viên muốn giả danh",
            color = tv.text,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
        )
        settings.anonMimic?.let { mimic ->
            Text("Đang giả: ${mimic.username}", color = tv.dimmed, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
        }
        TvTextField(
            value = mimicInput,
            onValueChange = { mimicInput = it },
            placeholder = "https://voz.vn/members/ten.123/ hoặc tên thành viên",
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        if (mimicError != null) Text(mimicError.orEmpty(), color = tv.dangerText, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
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
        })
        HintText("Chỉ thay đổi hiển thị phía bạn: bài viết, bình luận hay hành động vẫn ghi nhận đúng tài khoản thật của bạn.")
    }
    if (settings.anonMode == "hide") {
        SettingSwitch(
            label = "Ẩn toàn bộ khung trả lời",
            checked = settings.anonHideReply,
            desc = "Ẩn hẳn khung trả lời nhanh ở cuối chủ đề — tránh lỡ tay viết bài khi đang ẩn danh (bài viết vẫn ghi nhận tài khoản thật của bạn)."
        ) { graph.settings.setAnonHideReply(it) }
    }

    SectionTitle("Ảnh trong bài viết")
    SettingSwitch(
        label = "Tối ưu ảnh trong bài viết",
        checked = settings.imageOptimize,
        desc = "Giới hạn ảnh tối đa 500px và gom nhiều ảnh liền nhau thành lưới 2 cột để tránh ảnh quá lớn, tràn màn hình trên máy tính. Tắt để ảnh hiển thị rộng tối đa bằng cột nội dung và xếp dọc như cũ — phù hợp trên điện thoại. Mặc định tắt."
    ) { graph.settings.setImageOptimize(it) }
    SettingSwitch(
        label = "Tải ảnh",
        checked = settings.imageDownload,
        desc = "Hiện nút tải ở góc phải ảnh lớn. Ảnh WebP được đổi sang JPG trước khi lưu."
    ) { graph.settings.setImageDownload(it) }

    SectionTitle("Bài viết")
    SettingSwitch(
        label = "Hiển thị nút chụp bài viết",
        checked = settings.postScreenshot,
        desc = "Hiện nút ở góc phải mỗi bài viết; bấm để lưu cả bài (kèm tiêu đề chủ đề, ảnh, liên kết, nhúng) thành một ảnh PNG."
    ) { graph.settings.setPostScreenshot(it) }
    SettingSwitch(
        label = "Tắt ảnh động ảnh đại diện",
        checked = settings.staticAvatars,
        desc = "Ảnh đại diện động (GIF/WebP) chỉ hiện khung hình đầu, không chạy. Ảnh tĩnh giữ nguyên."
    ) { graph.settings.setStaticAvatars(it) }
    SettingSwitch(
        label = "Hiển thị tên người dùng đã thả cảm xúc",
        checked = settings.reactorNames,
        desc = "Hiện tên thành viên ngay dưới mỗi bài viết giống voz.vn. Bật tính năng sẽ gửi thêm dữ liệu tới voz.vn làm chậm và tốn thêm data — mặc định tắt. Bấm vào số lượt cảm xúc cạnh nút ưng/gạch để mở danh sách đầy đủ."
    ) { graph.settings.setReactorNames(it) }
    SettingSwitch(
        label = "Chuyển tiếp toàn bộ dữ liệu ảnh bằng Vercel",
        checked = settings.proxyImages,
        desc = "Giảm thiểu độ trễ voz.vn do dùng CDN Vercel, tuy nhiên sẽ tốn nhiều dữ liệu Vercel — gói free của Vercel có thể quá hạn mức. Mặc định tắt."
    ) { graph.settings.setProxyImages(it) }

    SectionTitle("Thành viên bị ban")
    HintText("Gạch ngang tên nick đã bị ban.")
    SettingsDefaults.BANNED_USER_MODES.forEach { mode ->
        OptionRow(
            label = SettingsDefaults.BANNED_USERS_LABELS[mode] ?: mode,
            selected = settings.bannedUsers == mode,
            desc = when (mode) {
                "off" -> "Tên nick hiện như bình thường, không kiểm tra gì."
                "smart" -> "Chỉ hiển thị thành viên bị ban khi nhấn tooltip của thành viên hoặc khi xem tường nhà của họ."
                else -> "Gạch ngang mọi nick bị ban ngay trong bài viết và danh sách chủ đề. Tốn nhiều lượt gọi API nhất."
            }
        ) { graph.settings.setBannedUsers(mode) }
    }
    WarnNote("Bật mục này khiến TuiVoz gọi thêm một request cho mỗi thành viên để hỏi voz.vn. Bật “Luôn hiển thị” sẽ gọi nhiều hơn hẳn và rất dễ bị voz.vn giới hạn lượt gọi (429) — nếu bị chặn, TuiVoz sẽ tạm dừng kiểm tra và báo bạn thử lại sau. “Chế độ thông minh” là lựa chọn an toàn nhất.")

    SectionTitle("Cuộn trang liên tục")
    HintText("Áp dụng cho danh sách chủ đề và trong chủ đề: khi cuộn tới cuối trang, trang kế tiếp được nối thêm vào bên dưới thay vì phải bấm số trang.")
    SettingsDefaults.SCROLL_MODES.forEach { mode ->
        OptionRow(
            label = SettingsDefaults.SCROLL_LABELS[mode] ?: mode,
            selected = settings.infiniteScroll == mode,
            desc = when (mode) {
                "on" -> "Tự nối trang kế tiếp khi cuộn tới cuối."
                "manual" -> "Hiện nút trong thanh số trang để tải trang kế tiếp."
                else -> "Chỉ dùng thanh số trang."
            }
        ) { graph.settings.setInfiniteScroll(mode) }
    }

    SectionTitle("Hỗ trợ voz.vn")
    SettingSwitch(
        label = "Hỗ trợ tăng điểm voz",
        checked = settings.vozSupport,
        desc = "Khi đăng nhập, mỗi lần chuyển trang TuiVoz gửi một báo cáo “quảng cáo không bị chặn” tới voz.vn qua proxy forum (giống beacon kiểm tra adblock của voz.vn), đồng thời mô phỏng một lượt xem quảng cáo thật mỗi vài giờ (siropu track-view) để lượt dùng app được tính vào điểm ủng hộ như đọc voz.vn trực tiếp. Cần đăng nhập voz qua proxy forum một lần trước. Tắt thì không gửi gì cả."
    ) { graph.settings.setVozSupport(it) }

    SectionTitle("Thông báo đẩy")
    SettingSwitch(
        label = "Nhận thông báo voz",
        checked = settings.pushEnabled,
        desc = "Nhận thông báo từ voz.vn (trả lời, tag, hội thoại) ngay cả khi đóng tab."
    ) { graph.settings.setPushEnabled(it) }

    SectionTitle("Máy chủ API (TuiVoz)")
    HintText("Link TuiVoz dùng để gọi API. Có thể dán domain hoặc link đầy đủ; app sẽ tự lấy domain gốc.")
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
    Spacer(Modifier.height(8.dp))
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
    })
}