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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class AppGraph(context: Context) {
    private val appContext = context.applicationContext
    val prefs = Prefs(context)
    val dataSaving = DataSavingMonitor(context)
    val secure = SecureSessionStore(context)
    val webProfiles = WebProfileStore(context)
    val settings = SettingsStore(context)
    val readingPosition = ReadingPositionStore(prefs)
    val contentCache = app.tuivoz.cache.ContentCache(context)
    val networkClients = NetworkClients()
    val pageCache = PageRamCache(settings.settings.value.ramPages)
    val api = TuiVozApi(prefs, secure, pageCache, networkClients.standard)
    val catalogs = CatalogRepository(api)
    val appState = AppState(api, prefs, webProfiles, catalogs)
    val auth = AuthRepository(api, prefs, appState, webProfiles)
    val banned by lazy { BannedUsers(appContext, api, settings) }
    val filters by lazy { FilterStore(appContext) }
    val stickers by lazy { StickerStore(appContext) }
    val updater = AppUpdater(appContext, prefs, settings, networkClients.updater)

    private val requestScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val startupCleanupStarted = AtomicBoolean(false)

    init {
        api.onSessionExpired = { appState.markExpired() }

        val initialSettings = settings.settings.value
        pageCache.configure(initialSettings.ramPages)
        contentCache.configure(
            initialSettings.tempCacheEnabled,
            initialSettings.tempCacheDays,
            initialSettings.tempCacheMaxMb,
            performMaintenance = false
        )

        requestScope.launch {
            settings.settings
                .distinctUntilChanged { old, new ->
                    old.ramPages == new.ramPages &&
                        old.tempCacheEnabled == new.tempCacheEnabled &&
                        old.tempCacheDays == new.tempCacheDays &&
                        old.tempCacheMaxMb == new.tempCacheMaxMb
                }
                .collect { s ->
                    pageCache.configure(s.ramPages)
                    contentCache.configure(s.tempCacheEnabled, s.tempCacheDays, s.tempCacheMaxMb)
                }
        }
    }

    fun onInitialContentReady() {
        if (!startupCleanupStarted.compareAndSet(false, true)) return
        requestScope.launch(Dispatchers.IO) {
            cleanupLegacyStorage()
            contentCache.cleanupLegacy()
            val currentSettings = settings.settings.value
            contentCache.configure(
                currentSettings.tempCacheEnabled,
                currentSettings.tempCacheDays,
                currentSettings.tempCacheMaxMb
            )
        }
    }

    private fun cleanupLegacyStorage() {
        val _ = runCatching {
            val legacyKeys = prefs.raw.all.keys.filter { it.startsWith("catalog_") }
            if (legacyKeys.isNotEmpty()) {
                val editor = prefs.raw.edit()
                legacyKeys.forEach(editor::remove)
                editor.apply()
            }
        }
        val _ = runCatching {
            appContext.getSharedPreferences("tuivoz_banned", Context.MODE_PRIVATE).edit().clear().apply()
        }
        val _ = runCatching {
            File(appContext.filesDir, "smilie_cache").deleteRecursively()
            File(appContext.cacheDir, "smilie_cache").deleteRecursively()
        }
    }
}
