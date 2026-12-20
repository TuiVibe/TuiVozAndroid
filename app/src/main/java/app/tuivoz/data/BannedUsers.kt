/** Banned-member verdicts, mirroring TuiVoz web lib/bannedUsers.js (memory only; API JSON is not stored on disk). */
package app.tuivoz.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import app.tuivoz.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

class BannedUsers(
    context: Context,
    private val api: TuiVozApi,
    private val settings: SettingsStore
) {
    private val appContext = context.applicationContext
    private val cache = ConcurrentHashMap<Long, Verdict>()
    private val ttlMs = 7L * 24 * 60 * 60 * 1000
    private val inFlight = ConcurrentHashMap<Long, CompletableDeferred<Boolean>>()
    @Volatile
    private var rateWarned = false

    private data class Verdict(val banned: Boolean, val at: Long)

    private companion object {
        const val MAX_CACHE_ENTRIES = 512
    }

    private fun store(id: Long, banned: Boolean) {
        if (cache.size >= MAX_CACHE_ENTRIES) {
            val now = System.currentTimeMillis()
            cache.entries.removeAll { now - it.value.at >= ttlMs }
            if (cache.size >= MAX_CACHE_ENTRIES) {
                cache.keys.take(cache.size - MAX_CACHE_ENTRIES + 1).forEach { cache.remove(it) }
            }
        }
        cache[id] = Verdict(banned, System.currentTimeMillis())
    }

    suspend fun check(userId: Long): Boolean {
        if (userId <= 0L || settings.settings.value.bannedUsers == "off") return false
        val hit = cache[userId]
        if (hit != null) {
            if (System.currentTimeMillis() - hit.at < ttlMs) return hit.banned
            cache.remove(userId, hit)
        }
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
