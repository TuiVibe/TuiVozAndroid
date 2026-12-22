/** In-memory reading position; persisted only when the app leaves the foreground. */
package app.tuivoz.core

import android.util.Log
import org.json.JSONObject
import java.util.concurrent.Executors

data class ReadingPosition(
    val threadId: Long,
    val page: Int,
    val postId: Long,
    val baseUrl: String = "",
    val scrollOffset: Int = 0
)

data class LaunchResume(
    val position: ReadingPosition,
    val auto: Boolean
)

class ReadingPositionStore(private val prefs: Prefs) {
    @Volatile
    var current: ReadingPosition? = null
        private set

    private var launchSnapshot: ReadingPosition? = null
    private var lastPersisted: ReadingPosition? = null
    private var persistedOnce = false
    private var loaded = false
    @Volatile
    private var enabled = false
    private val writer by lazy {
        Executors.newSingleThreadExecutor { task ->
            java.lang.Thread(task, "reading-position").apply { isDaemon = true }
        }
    }

    fun update(threadId: Long, page: Int, postId: Long, scrollOffset: Int = 0) {
        if (!enabled || threadId <= 0L || postId <= 0L) return
        val safePage = page.coerceAtLeast(1)
        val cur = current
        val host = prefs.baseUrl
        if (cur != null && cur.threadId == threadId && cur.page == safePage && cur.postId == postId &&
            cur.scrollOffset == scrollOffset && cur.baseUrl == host) return
        current = ReadingPosition(threadId, safePage, postId, host, scrollOffset)
        lastPersisted = null
    }

    fun clear(threadId: Long) {
        if (current?.threadId == threadId) current = null
    }

    fun clearAll() {
        current = null
    }

    fun launchResume(auto: Boolean, hint: Boolean, baseUrl: String): LaunchResume? {
        enabled = auto || hint
        if (!enabled) {
            // Both resume options are off: do not touch disk and drop any stale snapshot.
            current = null
            launchSnapshot = null
            return null
        }
        if (!loaded) {
            launchSnapshot = load()
            current = launchSnapshot
            lastPersisted = launchSnapshot
            persistedOnce = true
            loaded = true
        }
        val snapshot = launchSnapshot ?: return null
        if (snapshot.baseUrl != baseUrl) return null
        return LaunchResume(snapshot, auto)
    }

    fun configure(auto: Boolean, hint: Boolean) {
        enabled = auto || hint
    }

    fun persist() {
        if (!enabled) return
        val pos = current
        writer.execute {
            if (persistedOnce && pos == lastPersisted) return@execute
            val editor = prefs.raw.edit()
            if (pos == null) editor.remove(KEY) else editor.putString(KEY, encode(pos))
            if (editor.commit()) {
                persistedOnce = true
                lastPersisted = pos
            } else {
                Log.e("ReadingPosition", "Could not save reading position")
            }
        }
    }

    private fun load(): ReadingPosition? {
        val raw = prefs.getString(KEY)
        if (raw.isBlank()) return null
        return try {
            val obj = JSONObject(raw)
            val threadId = obj.optLong("thread_id", 0L)
            val postId = obj.optLong("post_id", 0L)
            if (threadId <= 0L || postId <= 0L) return null
            ReadingPosition(
                threadId = threadId,
                page = obj.optInt("page", 1).coerceAtLeast(1),
                postId = postId,
                baseUrl = obj.optString("base_url", ""),
                scrollOffset = obj.optInt("scroll_offset", 0)
            )
        } catch (e: org.json.JSONException) {
            Log.w("ReadingPosition", "Invalid saved reading position", e)
            null
        }
    }

    private fun encode(pos: ReadingPosition): String = JSONObject()
        .put("thread_id", pos.threadId)
        .put("page", pos.page)
        .put("post_id", pos.postId)
        .put("base_url", pos.baseUrl)
        .put("scroll_offset", pos.scrollOffset)
        .toString()

    companion object {
        private const val KEY = "reading_position_v1"
    }
}
