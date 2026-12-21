/** Manual dependency graph (modular service locator). */
package app.tuivoz.core

import android.content.Context
import app.tuivoz.cache.PageRamCache
import app.tuivoz.data.AppState
import app.tuivoz.data.AuthRepository
import app.tuivoz.data.BannedUsers
import app.tuivoz.data.CatalogRepository
import app.tuivoz.data.TuiVozApi
import app.tuivoz.filters.FilterStore
import app.tuivoz.settings.SettingsStore
import app.tuivoz.stickers.StickerStore
import app.tuivoz.update.AppUpdater

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppGraph(context: Context) {
    private val appContext = context.applicationContext
    val prefs = Prefs(context)
    val dataSaving = DataSavingMonitor(context)
    val secure = SecureSessionStore(context)
    val webProfiles = WebProfileStore(context)
    val settings = SettingsStore(context)
    val contentCache = app.tuivoz.cache.ContentCache(context)
    val pageCache = PageRamCache(settings.settings.value.ramPages)
    val api = TuiVozApi(prefs, secure, pageCache)
    val catalogs = CatalogRepository(api)
    val appState = AppState(api, prefs, webProfiles, catalogs)
    val auth = AuthRepository(api, prefs, appState, webProfiles)
    val banned = BannedUsers(context, api, settings)
    val filters = FilterStore(context)
    val stickers = StickerStore(context)
    val updater = AppUpdater(context, prefs, settings)

    private val requestScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        api.onSessionExpired = { appState.markExpired() }
        cleanupLegacyStorage()
        syncCache()
        requestScope.launch {
            settings.settings.collect { syncCache() }
        }
    }

    private fun cleanupLegacyStorage() {
        val _ = runCatching {
            val editor = prefs.raw.edit()
            prefs.raw.all.keys.filter { it.startsWith("catalog_") }.forEach { editor.remove(it) }
            editor.apply()
        }
        val _ = runCatching {
            appContext.getSharedPreferences("tuivoz_banned", Context.MODE_PRIVATE).edit().clear().apply()
        }
        val _ = runCatching {
            java.io.File(appContext.filesDir, "smilie_cache").deleteRecursively()
            java.io.File(appContext.cacheDir, "smilie_cache").deleteRecursively()
        }
    }

    private fun syncCache() {
        val s = settings.settings.value
        contentCache.configure(s.tempCacheEnabled, s.tempCacheDays, s.tempCacheMaxMb)
        pageCache.configure(s.ramPages)
    }
}
