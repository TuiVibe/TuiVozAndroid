/** Banned-member verdicts, mirroring TuiVoz web lib/bannedUsers.js. */
package app.tuivoz.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import app.tuivoz.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

class BannedUsers(
    context: Context,
    private val api: TuiVozApi,
    private val settings: SettingsStore
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("tuivoz_banned", Context.MODE_PRIVATE)
    private val ttlMs = 7L * 24 * 60 * 60 * 1000
    private val cache = ConcurrentHashMap<Long, Verdict>()
    private val inFlight = ConcurrentHashMap<Long, CompletableDeferred<Boolean>>()
    @Volatile
    private var loaded = false
    @Volatile
    private var rateWarned = false

    private data class Verdict(val banned: Boolean, val at: Long)

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            try {
                val raw = prefs.getString("verdicts", "").orEmpty()
                if (raw.isNotBlank()) {
                    val obj = JSONObject(raw)
                    val now = System.currentTimeMillis()
                    val keys = obj.keys()
                    val expired = ArrayList<String>()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val id = key.toLongOrNull() ?: continue
                        val row = obj.optJSONObject(key) ?: continue
                        val at = row.optLong("at", 0L)
                        if (now - at > ttlMs) {
                            expired.add(key)
                            continue
                        }
                        cache[id] = Verdict(row.optBoolean("banned", false), at)
                    }
                    if (expired.isNotEmpty()) {
                        expired.forEach { obj.remove(it) }
                        prefs.edit().putString("verdicts", obj.toString()).apply()
                    }
                }
            } catch (_: Exception) { }
            loaded = true
        }
    }

    private fun persist() {
        try {
            val obj = JSONObject()
            for ((id, verdict) in cache) {
                obj.put(
                    id.toString(),
                    JSONObject().put("banned", verdict.banned).put("at", verdict.at)
                )
            }
            prefs.edit().putString("verdicts", obj.toString()).apply()
        } catch (_: Exception) { }
    }

    private fun store(id: Long, banned: Boolean) {
        cache[id] = Verdict(banned, System.currentTimeMillis())
        persist()
    }

    suspend fun check(userId: Long): Boolean {
        if (userId <= 0L || settings.settings.value.bannedUsers == "off") return false
        withContext(Dispatchers.IO) { ensureLoaded() }
        val hit = cache[userId]
        if (hit != null && System.currentTimeMillis() - hit.at < ttlMs) return hit.banned
        val pending = CompletableDeferred<Boolean>()
        val existing = inFlight.putIfAbsent(userId, pending)
        if (existing != null) return existing.await()
        try {
            val result = lookup(userId)
            pending.complete(result)
            return result
        } catch (e: CancellationException) {
            pending.cancel(e)
            throw e
        } catch (e: Exception) {
            pending.completeExceptionally(e)
            throw e
        } finally {
            inFlight.remove(userId, pending)
        }
    }

    private suspend fun lookup(userId: Long): Boolean {
        return try {
            api.profilePosts(userId, 1)
            store(userId, false)
            false
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            when {
                e.code == "this_users_profile_is_not_available" -> {
                    store(userId, true)
                    true
                }
                e.code == "member_limits_viewing_profile" -> {
                    store(userId, false)
                    false
                }
                e.status == 429 -> {
                    warnRateLimited()
                    false
                }
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun warnRateLimited() {
        if (rateWarned) return
        rateWarned = true
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(
                appContext,
                "voz.vn đang giới hạn lượt gọi — tạm dừng kiểm tra nick bị ban, thử lại sau ít phút.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }
}
