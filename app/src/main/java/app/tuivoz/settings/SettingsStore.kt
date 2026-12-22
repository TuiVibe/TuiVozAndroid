/** Persistent settings store. */
package app.tuivoz.settings

import android.content.Context
import app.tuivoz.core.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

class SettingsStore(context: Context) {
    private val prefs = Prefs(context)
    private val key = "settings_v1"
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings

    private fun load(): AppSettings {
        val raw = prefs.getString(key)
        if (raw.isBlank()) return SettingsDefaults.fromJson(null)
        return try {
            SettingsDefaults.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            AppSettings(navShortcuts = SettingsDefaults.DEFAULT_SHORTCUTS)
        }
    }

    fun save(next: AppSettings) {
        val json = SettingsDefaults.toJson(next)
        val normalized = SettingsDefaults.fromJson(json)
        val stored = if (normalized == next) json else SettingsDefaults.toJson(normalized)
        prefs.putString(key, stored.toString())
        _settings.value = normalized
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        save(transform(_settings.value))
    }

    fun setTheme(mode: String) = update { it.copy(theme = mode.takeIf { m -> m in SettingsDefaults.THEME_MODES } ?: "auto") }
    fun setFont(font: String) = update { it.copy(font = font.takeIf { f -> f in SettingsDefaults.FONTS } ?: "be-vietnam") }
    fun setPostSize(value: Int) = update { it.copy(postSize = SettingsDefaults.normalizeFontScale(value)) }
    fun setUiSize(value: Int) = update { it.copy(uiSize = SettingsDefaults.normalizeFontScale(value)) }
    fun setInfiniteScroll(mode: String) = update { it.copy(infiniteScroll = mode) }
    fun setDataSaving(mode: String) = update { it.copy(dataSaving = mode) }
    fun setEmbedPlayback(mode: String) = update { it.copy(embedPlayback = mode.takeIf { m -> m in SettingsDefaults.EMBED_PLAYBACK_MODES } ?: "click") }
    fun setTempCacheEnabled(v: Boolean) = update { it.copy(tempCacheEnabled = v) }
    fun setTempCacheDays(days: Int) = update { it.copy(tempCacheDays = days.coerceIn(SettingsDefaults.TEMP_CACHE_DAYS_MIN, SettingsDefaults.TEMP_CACHE_DAYS_MAX)) }
    fun setTempCacheMaxMb(mb: Int) = update { it.copy(tempCacheMaxMb = mb.coerceIn(SettingsDefaults.TEMP_CACHE_MB_MIN, SettingsDefaults.TEMP_CACHE_MB_MAX)) }
    fun setRamPages(pages: Int) = update { it.copy(ramPages = pages.coerceIn(SettingsDefaults.RAM_PAGES_MIN, SettingsDefaults.RAM_PAGES_MAX)) }
    fun setImageDownload(v: Boolean) = update { it.copy(imageDownload = v) }
    fun setPostScreenshot(v: Boolean) = update { it.copy(postScreenshot = v) }
    fun setStaticAvatars(v: Boolean) = update { it.copy(staticAvatars = v) }
    fun setBannedUsers(mode: String) = update { it.copy(bannedUsers = mode) }
    fun setFullNumbers(mode: String) = update { it.copy(fullNumbers = mode) }
    fun setVozSupport(v: Boolean) = update { it.copy(vozSupport = v) }
    fun setReactorNames(v: Boolean) = update { it.copy(reactorNames = v) }
    fun setProxyImages(v: Boolean) = update { it.copy(proxyImages = v) }
    fun setImageOptimize(v: Boolean) = update { it.copy(imageOptimize = v) }
    fun setAutoHideChrome(v: Boolean) = update { it.copy(autoHideChrome = v) }
    fun setMergeShortcuts(v: Boolean) = update { it.copy(mergeShortcuts = v) }
    fun setAnonMode(mode: String) = update { it.copy(anonMode = mode) }
    fun setAnonMimic(m: AnonMimic?) = update { it.copy(anonMimic = m) }
    fun setAnonHideReply(v: Boolean) = update { it.copy(anonHideReply = v) }
    fun setResumeThreadMode(mode: String) = update { it.copy(resumeThreadMode = mode.takeIf { m -> m in SettingsDefaults.RESUME_THREAD_MODES } ?: "off") }
    fun setResumeThreadHint(v: Boolean) = update { it.copy(resumeThreadHint = v) }
    fun setUpdateCheckEnabled(v: Boolean) = update { it.copy(updateCheckEnabled = v) }
    fun setUpdateCheckIntervalHours(hours: Int) = update {
        it.copy(
            updateCheckIntervalHours = hours.takeIf { h -> h in SettingsDefaults.UPDATE_CHECK_INTERVALS }
                ?: SettingsDefaults.UPDATE_CHECK_INTERVAL_DEFAULT
        )
    }

    fun addShortcut(name: String, url: String): String? {
        val shortcut = SettingsDefaults.normalizeShortcut(JSONObject().put("name", name).put("url", url))
            ?: return "Nhập tên và liên kết http(s) hoặc đường dẫn bắt đầu bằng /."
        val current = _settings.value
        if (current.navShortcuts.size >= SettingsDefaults.MAX_SHORTCUTS) return "Tối đa ${SettingsDefaults.MAX_SHORTCUTS} phím tắt."
        save(current.copy(navShortcuts = current.navShortcuts + shortcut))
        return null
    }

    fun removeShortcut(id: String) = update { s -> s.copy(navShortcuts = s.navShortcuts.filterNot { it.id == id }) }

    fun moveShortcut(id: String, toIndex: Int) = update { s ->
        val list = s.navShortcuts.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return@update s
        val item = list.removeAt(from)
        list.add(toIndex.coerceIn(0, list.size), item)
        s.copy(navShortcuts = list)
    }

    fun restoreShortcuts(list: List<NavShortcut>, addOnly: Boolean) = update { s ->
        if (!addOnly) return@update s.copy(navShortcuts = list)
        val ids = s.navShortcuts.map { it.id }.toSet()
        s.copy(navShortcuts = s.navShortcuts + list.filterNot { it.id in ids })
    }
}
