/** Manual dependency graph (modular service locator). */
package app.tuivoz.core

import android.content.Context
import app.tuivoz.data.AppState
import app.tuivoz.data.AuthRepository
import app.tuivoz.data.CatalogRepository
import app.tuivoz.data.TuiVozApi
import app.tuivoz.filters.FilterStore
import app.tuivoz.settings.SettingsStore
import app.tuivoz.stickers.StickerStore

class AppGraph(context: Context) {
    val prefs = Prefs(context)
    val secure = SecureSessionStore(context)
    val webProfiles = WebProfileStore(context)
    val api = TuiVozApi(prefs, secure)
    val settings = SettingsStore(context)
    val filters = FilterStore(context)
    val stickers = StickerStore(context)
    val appState = AppState(api, secure, prefs, webProfiles)
    val auth = AuthRepository(api, prefs, appState, webProfiles)
    val catalogs = CatalogRepository(api, prefs)

    init {
        api.onSessionExpired = { appState.markExpired() }
    }

    fun forumCookieHeader(): String = prefs.forumCookie

    fun setForumCookies(cookies: Map<String, String>) {
        val parts = cookies.filterKeys { it.startsWith("xf_") }.map { "${it.key}=${it.value}" }
        prefs.forumCookie = parts.joinToString("; ")
    }
}
