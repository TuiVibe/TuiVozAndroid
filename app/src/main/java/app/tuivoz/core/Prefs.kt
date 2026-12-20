/** SharedPreferences wrapper for non-secret app state. */
package app.tuivoz.core

import android.content.Context
import android.content.SharedPreferences

class Prefs(context: Context) {
    val raw: SharedPreferences = context.applicationContext.getSharedPreferences("tuivoz_prefs", Context.MODE_PRIVATE)

    var baseUrl: String
        get() = raw.getString("base_url", DEFAULT_BASE_URL)?.trimEnd('/').orEmpty().ifBlank { DEFAULT_BASE_URL }
        set(value) {
            val clean = value.trim().trimEnd('/').ifBlank { DEFAULT_BASE_URL }
            raw.edit().putString("base_url", clean).apply()
        }

    val hasBaseUrl: Boolean
        get() = raw.contains("base_url") && !raw.getString("base_url", "").isNullOrBlank()

    var forumCookie: String
        get() = raw.getString("forum_cookie", "").orEmpty()
        set(value) = raw.edit().putString("forum_cookie", value).apply()

    var activeAccountId: Long
        get() = raw.getLong("active_account_id", 0L)
        set(value) = raw.edit().putLong("active_account_id", value).apply()

    fun getString(key: String, default: String = ""): String = raw.getString(key, default).orEmpty()

    fun putString(key: String, value: String) {
        raw.edit().putString(key, value).apply()
    }

    fun getLong(key: String, default: Long = 0L): Long = raw.getLong(key, default)

    fun putLong(key: String, value: Long) {
        raw.edit().putLong(key, value).apply()
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://tuivoz.vercel.app"
    }
}
