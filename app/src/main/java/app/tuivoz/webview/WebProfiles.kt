/** Isolates WebView cookies + localStorage per account. */
package app.tuivoz.webview

import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import app.tuivoz.TuiVozApp
import app.tuivoz.core.Cookies
import app.tuivoz.core.WebProfile
import org.json.JSONObject
import org.json.JSONTokener

object WebProfiles {
    /** Guest forum sessions reuse the lowest account slot; real accounts are always > 0. */
    private const val GUEST_PROFILE_ID = 0L

    private var activeAccountId: Long? = null
    private var guestMode = false
    private var restoreLocalStorage: String? = null
    private var localStorageInjected = false
    private var sessionId = 0

    private fun store() = TuiVozApp.graph.webProfiles

    fun prepare(origin: String, accountId: Long? = null, guest: Boolean = false) {
        sessionId += 1
        clearWebViewData()
        guestMode = guest
        activeAccountId = accountId?.takeIf { it > 0L }
        localStorageInjected = false
        restoreLocalStorage = null
        if (guest) {
            store().clearPending()
            loadInto(origin, GUEST_PROFILE_ID)
        } else if (activeAccountId == null) {
            // Unfinished OAuth flow: resume from the pending profile.
            store().pendingProfile()?.let { applyProfile(origin, it) }
        } else {
            loadInto(origin, activeAccountId!!)
        }
    }

    private fun loadInto(origin: String, profileId: Long) {
        store().load(profileId)?.let { applyProfile(origin, it) }
    }

    private fun applyProfile(origin: String, profile: WebProfile) {
        applyCookies(origin, profile.cookies)
        restoreLocalStorage = profile.localStorage.takeIf { it.isNotBlank() && it != "{}" }
    }

    private fun applyCookies(origin: String, cookies: String) {
        if (cookies.isBlank()) return
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        Cookies.parse(cookies).forEach { (key, value) ->
            cm.setCookie(origin, "$key=$value; Path=/")
        }
        cm.flush()
    }

    fun onPageFinished(webView: WebView?, origin: String) {
        if (webView == null) return
        val session = sessionId
        val restore = restoreLocalStorage
        if (!localStorageInjected && !restore.isNullOrBlank()) {
            localStorageInjected = true
            restoreLocalStorage = null
            webView.evaluateJavascript(restoreLocalStorageJs(restore)) {
                if (session == sessionId) capture(webView, origin, session)
            }
        } else {
            capture(webView, origin, session)
        }
    }

    fun captureCookiesNow(webView: WebView?, origin: String) {
        if (webView == null) return
        val cookies = currentCookies(origin)
        if (cookies.isBlank()) return
        val existing = currentProfile()
        saveProfile(WebProfile(cookies, existing?.localStorage.orEmpty()))
    }

    private fun capture(webView: WebView, origin: String, session: Int) {
        val cookies = currentCookies(origin)
        webView.evaluateJavascript(DUMP_LOCAL_STORAGE_JS) { value ->
            if (session != sessionId) return@evaluateJavascript
            val localStorage = decodeJsString(value)
            val existing = currentProfile()
            saveProfile(
                WebProfile(
                    cookies = cookies.ifBlank { existing?.cookies.orEmpty() },
                    localStorage = localStorage.ifBlank { existing?.localStorage.orEmpty() }
                )
            )
        }
    }

    private fun currentCookies(origin: String): String {
        val cm = CookieManager.getInstance()
        cm.flush()
        return cm.getCookie(origin).orEmpty()
    }

    private fun currentProfile(): WebProfile? {
        val id = activeAccountId
        if (id != null) return store().load(id)
        if (guestMode) return store().load(GUEST_PROFILE_ID)
        return store().pendingProfile()
    }

    private fun saveProfile(profile: WebProfile) {
        val id = activeAccountId
        if (id != null) {
            store().save(id, profile)
            if (id == TuiVozApp.graph.prefs.activeAccountId) {
                TuiVozApp.graph.prefs.forumCookie = Cookies.forumHeader(profile.cookies)
            }
        } else if (guestMode) {
            store().save(GUEST_PROFILE_ID, profile)
            TuiVozApp.graph.prefs.forumCookie = Cookies.forumHeader(profile.cookies)
        } else {
            store().updatePending(profile)
        }
    }

    fun onSessionClosed(webView: WebView?, origin: String) {
        val id = activeAccountId
        if (webView != null && (id != null || guestMode)) {
            val cookies = currentCookies(origin)
            if (cookies.isNotBlank()) {
                val existing = currentProfile()
                saveProfile(WebProfile(cookies, existing?.localStorage.orEmpty()))
            }
        }
        sessionId += 1
        clearWebViewData()
        activeAccountId = null
        guestMode = false
        restoreLocalStorage = null
        localStorageInjected = false
    }

    fun deleteAccount(accountId: Long) {
        store().delete(accountId)
        if (activeAccountId == accountId) {
            sessionId += 1
            clearWebViewData()
            activeAccountId = null
        }
    }

    fun clearAll() {
        sessionId += 1
        store().clearAll()
        clearWebViewData()
        activeAccountId = null
        guestMode = false
        restoreLocalStorage = null
        localStorageInjected = false
    }

    fun clearWebViewData() {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies(null)
        cm.flush()
        WebStorage.getInstance().deleteAllData()
    }

    private fun decodeJsString(raw: String?): String {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value == "null") return ""
        return try {
            val parsed = JSONTokener(value).nextValue()
            when (parsed) {
                is String -> parsed
                is JSONObject -> parsed.toString()
                else -> ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun restoreLocalStorageJs(json: String): String {
        val quoted = JSONObject.quote(json)
        return "(function(){try{var o=JSON.parse($quoted);if(o&&typeof o==='object'){for(var k in o){if(Object.prototype.hasOwnProperty.call(o,k))localStorage.setItem(k,o[k]);}}}catch(e){}})();"
    }

    private const val DUMP_LOCAL_STORAGE_JS =
        "(function(){try{var o={};for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);o[k]=localStorage.getItem(k);}return JSON.stringify(o);}catch(e){return '{}';}})();"
}
