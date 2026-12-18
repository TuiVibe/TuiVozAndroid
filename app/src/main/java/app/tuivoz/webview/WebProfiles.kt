/** Isolates WebView cookies + localStorage per account. */
package app.tuivoz.webview

import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import app.tuivoz.TuiVozApp
import app.tuivoz.core.WebProfile
import org.json.JSONObject
import org.json.JSONTokener

object WebProfiles {
    private var activeAccountId: Long? = null
    private var activeOrigin: String = ""
    private var restoreLocalStorage: String? = null
    private var localStorageInjected = false

    private fun store() = TuiVozApp.graph.webProfiles

    fun prepare(origin: String, accountId: Long?) {
        clearWebViewData()
        activeAccountId = accountId
        activeOrigin = origin
        localStorageInjected = false
        restoreLocalStorage = null
        store().clearPending()
        val profile = accountId?.let { store().load(it) }
        if (profile != null) {
            applyCookies(origin, profile.cookies)
            restoreLocalStorage = profile.localStorage.takeIf { it.isNotBlank() && it != "{}" }
        }
    }

    private fun applyCookies(origin: String, cookies: String) {
        if (cookies.isBlank()) return
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cookies.split(";").forEach { part ->
            val idx = part.indexOf('=')
            if (idx > 0) {
                val key = part.substring(0, idx).trim()
                val value = part.substring(idx + 1).trim()
                if (key.isNotEmpty() && value.isNotEmpty()) {
                    cm.setCookie(origin, "$key=$value; Path=/")
                }
            }
        }
        cm.flush()
    }

    fun onPageFinished(webView: WebView?, origin: String) {
        if (webView == null) return
        val restore = restoreLocalStorage
        if (!localStorageInjected && !restore.isNullOrBlank()) {
            localStorageInjected = true
            restoreLocalStorage = null
            webView.evaluateJavascript(restoreLocalStorageJs(restore)) {
                capture(webView, origin)
            }
        } else {
            capture(webView, origin)
        }
    }

    fun captureCookiesNow(webView: WebView?, origin: String) {
        if (webView == null) return
        val cookies = currentCookies(origin)
        if (cookies.isBlank()) return
        val existing = currentProfile()
        saveProfile(WebProfile(cookies, existing?.localStorage.orEmpty()))
    }

    private fun capture(webView: WebView, origin: String) {
        val cookies = currentCookies(origin)
        webView.evaluateJavascript(DUMP_LOCAL_STORAGE_JS) { value ->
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
        return if (id != null) store().load(id) else store().pendingProfile()
    }

    private fun saveProfile(profile: WebProfile) {
        val id = activeAccountId
        if (id != null) store().save(id, profile) else store().updatePending(profile)
    }

    fun onSessionClosed(webView: WebView?, origin: String) {
        if (webView != null) {
            val cookies = currentCookies(origin)
            if (cookies.isNotBlank()) {
                val existing = currentProfile()
                saveProfile(WebProfile(cookies, existing?.localStorage.orEmpty()))
            }
        }
        clearWebViewData()
        activeAccountId = null
        activeOrigin = ""
        restoreLocalStorage = null
        localStorageInjected = false
    }

    fun deleteAccount(accountId: Long) {
        store().delete(accountId)
        if (activeAccountId == accountId) {
            clearWebViewData()
            activeAccountId = null
        }
    }

    fun clearAll() {
        store().clearAll()
        clearWebViewData()
        activeAccountId = null
        restoreLocalStorage = null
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
