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
import kotlinx.coroutines.flow.collectLatest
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
    val banned by lazy { BannedUsers(appContext, api, settings) }
    val filters by lazy { FilterStore(appContext) }
    val stickers by lazy { StickerStore(appContext) }
    val updater = AppUpdater(appContext, prefs, settings)

    private val requestScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        api.onSessionExpired = { appState.markExpired() }
        requestScope.launch(Dispatchers.IO) {
            cleanupLegacyStorage()
            contentCache.cleanupLegacy()
            settings.settings.collectLatest { s ->
                pageCache.configure(s.ramPages)
                contentCache.configure(s.tempCacheEnabled, s.tempCacheDays, s.tempCacheMaxMb)
            }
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
}
