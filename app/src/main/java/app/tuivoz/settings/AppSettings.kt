/** App settings model mirroring TuiVoz web defaults. */
package app.tuivoz.settings

import app.tuivoz.core.bool
import app.tuivoz.core.int
import app.tuivoz.core.jsonOf
import app.tuivoz.core.long
import app.tuivoz.core.obj
import app.tuivoz.core.objList
import app.tuivoz.core.str
import app.tuivoz.core.stringMap
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

data class NavShortcut(
    val id: String,
    val name: String,
    val url: String
)

data class AnonMimic(
    val userId: Long,
    val username: String,
    val avatarUrls: Map<String, String>
)

data class AppSettings(
    val version: Int = 1,
    val navShortcuts: List<NavShortcut> = emptyList(),
    val infiniteScroll: String = "manual",
    val theme: String = "auto",
    val font: String = "be-vietnam",
    val postSize: Int = 100,
    val uiSize: Int = 100,
    val imageDownload: Boolean = false,
    val postScreenshot: Boolean = true,
    val staticAvatars: Boolean = false,
    val bannedUsers: String = "off",
    val fullNumbers: String = "off",
    val dataSaving: String = "auto",
    val embedPlayback: String = "click",
    val tempCacheEnabled: Boolean = true,
    val tempCacheDays: Int = 7,
    val tempCacheMaxMb: Int = 1000,
    val ramPages: Int = 5,
    val vozSupport: Boolean = false,
    val reactorNames: Boolean = false,
    val proxyImages: Boolean = false,
    val imageOptimize: Boolean = false,
    val autoHideChrome: Boolean = true,
    val mergeShortcuts: Boolean = true,
    val anonMode: String = "off",
    val anonMimic: AnonMimic? = null,
    val anonHideReply: Boolean = false,
    val resumeThreadMode: String = "off",
    val resumeThreadHint: Boolean = false,
    val updateCheckEnabled: Boolean = true,
    val updateCheckIntervalHours: Int = 24
)

object SettingsDefaults {
    private val shortcutBadCharsRe = Regex("[\\s\"<>`]")
    private val whitespaceRe = Regex("\\s+")

    const val MAX_SHORTCUTS = 200
    const val MAX_NAME = 40

    val THEME_MODES = listOf("auto", "light", "dark", "catppuccin-mocha")
    val THEME_LABELS = linkedMapOf(
        "auto" to "Tự động theo hệ thống",
        "light" to "Sáng",
        "dark" to "Tối",
        "catppuccin-mocha" to "Catppuccin Mocha"
    )
    val FONTS = listOf("be-vietnam", "be-vietnam-pro", "system", "segoe-ui", "cantarell", "roboto", "sf-pro-display")
    val FONT_LABELS = linkedMapOf(
        "be-vietnam" to "Be Vietnam",
        "be-vietnam-pro" to "Be Vietnam Pro",
        "system" to "Hệ thống",
        "segoe-ui" to "Segoe UI",
        "cantarell" to "Cantarell",
        "roboto" to "Roboto",
        "sf-pro-display" to "SF Pro Display"
    )
    const val FONT_SCALE_MIN = 80
    const val FONT_SCALE_MAX = 200
    const val FONT_SCALE_STEP = 5
    const val FONT_SCALE_DEFAULT = 100

    val BANNED_USER_MODES = listOf("off", "smart", "all")
    val BANNED_USERS_LABELS = linkedMapOf("off" to "Tắt", "smart" to "Chế độ thông minh", "all" to "Luôn hiển thị")
    val FULL_NUMBERS_MODES = listOf("off", "thread", "all")
    val FULL_NUMBERS_LABELS = linkedMapOf("off" to "Tắt — rút gọn như voz.vn", "thread" to "Áp dụng cho bên trong thread", "all" to "Áp dụng cho toàn bộ app")
    val DATA_SAVING_MODES = listOf("auto", "on", "off")
    val DATA_SAVING_LABELS = linkedMapOf("auto" to "Tự động theo thiết bị", "on" to "Luôn bật", "off" to "Tắt")
    val EMBED_PLAYBACK_MODES = listOf("click", "auto")
    val EMBED_PLAYBACK_LABELS = linkedMapOf("click" to "Bấm để tải embed", "auto" to "Luôn chạy embed")
    const val TEMP_CACHE_DAYS_MIN = 1
    const val TEMP_CACHE_DAYS_MAX = 365
    const val TEMP_CACHE_DAYS_DEFAULT = 7
    const val TEMP_CACHE_MB_MIN = 10
    const val TEMP_CACHE_MB_MAX = 10000
    const val TEMP_CACHE_MB_STEP = 10
    const val TEMP_CACHE_MB_DEFAULT = 1000
    const val RAM_PAGES_MIN = 1
    const val RAM_PAGES_MAX = 50
    const val RAM_PAGES_DEFAULT = 5
    val SCROLL_MODES = listOf("on", "manual", "off")
    val SCROLL_LABELS = linkedMapOf("on" to "Bật", "manual" to "Kích hoạt theo người dùng yêu cầu", "off" to "Tắt")
    val ANON_MODES = listOf("off", "hide", "mimic")
    val ANON_LABELS = linkedMapOf("off" to "Tắt", "hide" to "Bật", "mimic" to "Tự chọn")
    val RESUME_THREAD_MODES = listOf("off", "on")
    val RESUME_THREAD_LABELS = linkedMapOf("off" to "Tắt", "on" to "Bật")
    const val UPDATE_CHECK_INTERVAL_DEFAULT = 24
    val UPDATE_CHECK_INTERVALS = listOf(6, 12, 24, 72, 168)
    val UPDATE_CHECK_INTERVAL_LABELS = linkedMapOf(
        6 to "6 giờ",
        12 to "12 giờ",
        24 to "24 giờ",
        72 to "3 ngày",
        168 to "7 ngày"
    )

    val DEFAULT_SHORTCUTS = listOf(
        NavShortcut("f33", "F33", "/f/diem-bao.33/"),
        NavShortcut("f17", "F17", "/f/chuyen-tro-linh-tinh.17/")
    )

    fun makeId(prefix: String = "s"): String =
        "$prefix${System.currentTimeMillis().toString(36)}${(10000..99999).random()}"

    fun normalizeFontScale(value: Int): Int {
        val rounded = (value / FONT_SCALE_STEP.toDouble()).roundToInt() * FONT_SCALE_STEP
        return rounded.coerceIn(FONT_SCALE_MIN, FONT_SCALE_MAX)
    }

    fun normalizeUrl(value: String?): String? {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty() || raw.length > 500) return null
        if (raw.startsWith("/") && !raw.startsWith("//")) return raw.replace(shortcutBadCharsRe, "")
        return try {
            val uri = java.net.URI(raw)
            if (uri.scheme != "http" && uri.scheme != "https") return null
            if (uri.userInfo != null) return null
            raw
        } catch (_: Exception) {
            null
        }
    }

    fun normalizeShortcut(raw: JSONObject?): NavShortcut? {
        if (raw == null) return null
        val name = raw.str("name").replace(whitespaceRe, " ").trim().take(MAX_NAME)
        val url = normalizeUrl(raw.str("url")) ?: return null
        if (name.isEmpty()) return null
        val id = raw.str("id").take(64).ifBlank { makeId() }
        return NavShortcut(id, name, url)
    }

    fun normalizeMimic(raw: JSONObject?): AnonMimic? {
        if (raw == null) return null
        val userId = raw.long("user_id")
        val username = raw.str("username").trim().take(60)
        if (userId == 0L || username.isEmpty()) return null
        val avatars = raw.stringMap("avatar_urls").filterValues { it.startsWith("https://") }
        return AnonMimic(userId, username, avatars)
    }

    fun fromJson(raw: JSONObject?): AppSettings {
        val base = AppSettings()
        if (raw == null) return base.copy(navShortcuts = DEFAULT_SHORTCUTS)
        val shortcuts = raw.objList("navShortcuts").mapNotNull { normalizeShortcut(it) }.distinctBy { it.id }.take(MAX_SHORTCUTS)
        val postScreenshot = if (raw.has("postScreenshot")) raw.bool("postScreenshot") else true
        return AppSettings(
            version = 1,
            navShortcuts = shortcuts,
            infiniteScroll = raw.str("infiniteScroll").takeIf { it in SCROLL_MODES } ?: base.infiniteScroll,
            theme = raw.str("theme").takeIf { it in THEME_MODES } ?: base.theme,
            font = raw.str("font").takeIf { it in FONTS } ?: base.font,
            postSize = normalizeFontScale(raw.int("postSize", FONT_SCALE_DEFAULT)),
            uiSize = normalizeFontScale(raw.int("uiSize", FONT_SCALE_DEFAULT)),
            imageDownload = raw.bool("imageDownload"),
            postScreenshot = postScreenshot,
            staticAvatars = raw.bool("staticAvatars"),
            bannedUsers = raw.str("bannedUsers").takeIf { it in BANNED_USER_MODES } ?: base.bannedUsers,
            fullNumbers = raw.str("fullNumbers").takeIf { it in FULL_NUMBERS_MODES } ?: base.fullNumbers,
            dataSaving = raw.str("dataSaving").takeIf { it in DATA_SAVING_MODES } ?: base.dataSaving,
            embedPlayback = raw.str("embedPlayback").takeIf { it in EMBED_PLAYBACK_MODES } ?: base.embedPlayback,
            tempCacheEnabled = if (raw.has("tempCacheEnabled")) raw.bool("tempCacheEnabled") else base.tempCacheEnabled,
            tempCacheDays = raw.int("tempCacheDays", TEMP_CACHE_DAYS_DEFAULT).coerceIn(TEMP_CACHE_DAYS_MIN, TEMP_CACHE_DAYS_MAX),
            tempCacheMaxMb = raw.int("tempCacheMaxMb", TEMP_CACHE_MB_DEFAULT).coerceIn(TEMP_CACHE_MB_MIN, TEMP_CACHE_MB_MAX),
            ramPages = raw.int("ramPages", RAM_PAGES_DEFAULT).coerceIn(RAM_PAGES_MIN, RAM_PAGES_MAX),
            vozSupport = raw.bool("vozSupport"),
            reactorNames = raw.bool("reactorNames"),
            proxyImages = raw.bool("proxyImages"),
            imageOptimize = raw.bool("imageOptimize"),
            autoHideChrome = if (raw.has("autoHideChrome")) raw.bool("autoHideChrome") else true,
            mergeShortcuts = if (raw.has("mergeShortcuts")) raw.bool("mergeShortcuts") else true,
            anonMode = raw.str("anonMode").takeIf { it in ANON_MODES } ?: base.anonMode,
            anonMimic = normalizeMimic(raw.obj("anonMimic")),
            anonHideReply = raw.bool("anonHideReply"),
            resumeThreadMode = raw.str("resumeThreadMode").takeIf { it in RESUME_THREAD_MODES } ?: base.resumeThreadMode,
            resumeThreadHint = if (raw.has("resumeThreadHint")) raw.bool("resumeThreadHint") else base.resumeThreadHint,
            updateCheckEnabled = if (raw.has("updateCheckEnabled")) raw.bool("updateCheckEnabled") else base.updateCheckEnabled,
            updateCheckIntervalHours = raw.int("updateCheckIntervalHours", UPDATE_CHECK_INTERVAL_DEFAULT)
                .takeIf { it in UPDATE_CHECK_INTERVALS } ?: UPDATE_CHECK_INTERVAL_DEFAULT
        )
    }

    fun toJson(s: AppSettings): JSONObject {
        val shortcuts = JSONArray()
        s.navShortcuts.forEach { shortcuts.put(jsonOf("id" to it.id, "name" to it.name, "url" to it.url)) }
        val obj = jsonOf(
            "version" to 1,
            "navShortcuts" to shortcuts,
            "infiniteScroll" to s.infiniteScroll,
            "theme" to s.theme,
            "font" to s.font,
            "postSize" to s.postSize,
            "uiSize" to s.uiSize,
            "imageDownload" to s.imageDownload,
            "postScreenshot" to s.postScreenshot,
            "staticAvatars" to s.staticAvatars,
            "bannedUsers" to s.bannedUsers,
            "fullNumbers" to s.fullNumbers,
            "dataSaving" to s.dataSaving,
            "embedPlayback" to s.embedPlayback,
            "tempCacheEnabled" to s.tempCacheEnabled,
            "tempCacheDays" to s.tempCacheDays,
            "tempCacheMaxMb" to s.tempCacheMaxMb,
            "ramPages" to s.ramPages,
            "vozSupport" to s.vozSupport,
            "reactorNames" to s.reactorNames,
            "proxyImages" to s.proxyImages,
            "imageOptimize" to s.imageOptimize,
            "autoHideChrome" to s.autoHideChrome,
            "mergeShortcuts" to s.mergeShortcuts,
            "anonMode" to s.anonMode,
            "anonHideReply" to s.anonHideReply,
            "resumeThreadMode" to s.resumeThreadMode,
            "resumeThreadHint" to s.resumeThreadHint,
            "updateCheckEnabled" to s.updateCheckEnabled,
            "updateCheckIntervalHours" to s.updateCheckIntervalHours
        )
        s.anonMimic?.let { m ->
            val avatars = JSONObject()
            m.avatarUrls.forEach { (k, v) -> avatars.put(k, v) }
            obj.put("anonMimic", jsonOf("user_id" to m.userId, "username" to m.username, "avatar_urls" to avatars))
        }
        return obj
    }
}
