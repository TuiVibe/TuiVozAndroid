/** Per-account WebView profile storage (cookies + localStorage). */
package app.tuivoz.core

import android.content.Context
import org.json.JSONObject

data class WebProfile(
    val cookies: String = "",
    val localStorage: String = ""
)

class WebProfileStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("tuivoz_web_profiles", Context.MODE_PRIVATE)

    private var pending: WebProfile? = null

    fun load(accountId: Long): WebProfile? {
        if (accountId <= 0L) return null
        val raw = prefs.getString(key(accountId), null) ?: return null
        return try {
            val json = JSONObject(raw)
            WebProfile(
                cookies = json.optString("cookies", ""),
                localStorage = json.optString("localStorage", "")
            )
        } catch (_: Exception) {
            null
        }
    }

    fun save(accountId: Long, profile: WebProfile) {
        if (accountId <= 0L) return
        val json = JSONObject()
            .put("cookies", profile.cookies)
            .put("localStorage", profile.localStorage)
        prefs.edit().putString(key(accountId), json.toString()).apply()
    }

    fun delete(accountId: Long) {
        if (accountId <= 0L) return
        prefs.edit().remove(key(accountId)).apply()
    }

    fun clearAll() {
        pending = null
        prefs.edit().clear().apply()
    }

    fun forumCookie(accountId: Long): String = forumCookieFrom(load(accountId)?.cookies.orEmpty())

    fun updatePending(profile: WebProfile) {
        val prev = pending
        pending = WebProfile(
            cookies = profile.cookies.ifBlank { prev?.cookies.orEmpty() },
            localStorage = profile.localStorage.ifBlank { prev?.localStorage.orEmpty() }
        )
    }

    fun pendingProfile(): WebProfile? = pending

    fun commitPending(accountId: Long): WebProfile? {
        if (accountId <= 0L) return null
        val p = pending ?: return null
        val existing = load(accountId)
        val merged = WebProfile(
            cookies = p.cookies.ifBlank { existing?.cookies.orEmpty() },
            localStorage = p.localStorage.ifBlank { existing?.localStorage.orEmpty() }
        )
        save(accountId, merged)
        pending = null
        return merged
    }

    fun clearPending() {
        pending = null
    }

    companion object {
        private fun key(accountId: Long) = "profile_$accountId"

        fun forumCookieFrom(cookies: String): String {
            return cookies.split(";").mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val key = part.substring(0, idx).trim()
                val value = part.substring(idx + 1).trim()
                if (key.startsWith("xf_") && value.isNotEmpty()) "$key=$value" else null
            }.joinToString("; ")
        }
    }
}
