/** In-memory LRU cache of thread pages (thread + posts payloads). Never written to disk. */
package app.tuivoz.cache

import org.json.JSONObject

class PageRamCache(initialMaxPages: Int = DEFAULT_MAX_PAGES) {
    private class Entry(var threadId: Long? = null) {
        var thread: JSONObject? = null
        var posts: JSONObject? = null
        var threadSeq = 0L
        var postsSeq = 0L
        var mergedThread: JSONObject? = null
        var mergedThreadSeq = -1L
        var mergedPostsSeq = -1L
    }

    private val lock = Any()
    private var maxPages = initialMaxPages.coerceIn(MIN_PAGES, MAX_PAGES)
    private var mutationVersion = 0L
    private var requestSeq = 0L
    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)

    fun configure(maxPages: Int) {
        synchronized(lock) {
            this.maxPages = maxPages.coerceIn(MIN_PAGES, MAX_PAGES)
            trimLocked()
        }
    }

    fun nextRequestId(): Long = synchronized(lock) { ++requestSeq }

    fun version(): Long = synchronized(lock) { mutationVersion }

    fun getThread(key: String): JSONObject? = synchronized(lock) {
        val entry = entries[key] ?: return@synchronized null
        val full = entry.thread ?: return@synchronized null
        val latestPosts = entry.posts
            ?.takeIf { entry.postsSeq > entry.threadSeq }
            ?: return@synchronized full
        entry.mergedThread?.takeIf {
            entry.mergedThreadSeq == entry.threadSeq && entry.mergedPostsSeq == entry.postsSeq
        }?.let { return@synchronized it }
        JSONObject().apply {
            val names = full.keys()
            while (names.hasNext()) {
                val name = names.next()
                if (name == "posts" || name == "pagination") continue
                put(name, full.get(name))
            }
            (latestPosts.optJSONArray("posts") ?: full.optJSONArray("posts"))?.let { put("posts", it) }
            (latestPosts.optJSONObject("pagination") ?: full.optJSONObject("pagination"))?.let { put("pagination", it) }
        }.also {
            entry.mergedThread = it
            entry.mergedThreadSeq = entry.threadSeq
            entry.mergedPostsSeq = entry.postsSeq
        }
    }

    fun putThread(
        key: String,
        value: JSONObject,
        threadId: Long? = null,
        expectedVersion: Long? = null,
        requestId: Long? = null
    ) {
        synchronized(lock) {
            if (expectedVersion != null && expectedVersion != mutationVersion) return
            val seq = requestId ?: ++requestSeq
            val entry = entries.getOrPut(key) { Entry(threadId) }
            if (threadId != null) entry.threadId = threadId
            if (seq < entry.threadSeq) return
            entry.thread = value
            entry.threadSeq = seq
            entry.mergedThread = null
            if (entry.postsSeq <= seq) {
                // A newer full-thread response already contains the posts for this page.
                entry.posts = null
                entry.postsSeq = 0L
            }
            trimLocked()
        }
    }

    fun getPosts(key: String): JSONObject? = synchronized(lock) {
        val entry = entries[key] ?: return@synchronized null
        entry.posts?.let { return@synchronized it }
        entry.thread?.let { full ->
            val threadPosts = full.optJSONArray("posts") ?: return@synchronized null
            return@synchronized JSONObject().apply {
                put("posts", threadPosts)
                full.optJSONObject("pagination")?.let { put("pagination", it) }
            }
        }
    }

    fun putPosts(
        key: String,
        value: JSONObject,
        threadId: Long? = null,
        expectedVersion: Long? = null,
        requestId: Long? = null
    ) {
        synchronized(lock) {
            if (expectedVersion != null && expectedVersion != mutationVersion) return
            val seq = requestId ?: ++requestSeq
            val entry = entries.getOrPut(key) { Entry(threadId) }
            if (threadId != null) entry.threadId = threadId
            if (seq < entry.postsSeq) return
            // A newer full-thread payload covers this page's posts.
            if (entry.thread != null && entry.threadSeq > seq) return
            entry.posts = value
            entry.postsSeq = seq
            entry.mergedThread = null
            trimLocked()
        }
    }

    fun invalidateThread(threadId: Long) {
        synchronized(lock) {
            mutationVersion += 1
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                if (iterator.next().value.threadId == threadId) iterator.remove()
            }
        }
    }

    fun invalidatePost(postId: Long) {
        synchronized(lock) {
            mutationVersion += 1
            val keys = ArrayList<String>()
            entries.forEach { (key, entry) ->
                if (containsPost(entry.thread, postId) || containsPost(entry.posts, postId)) keys.add(key)
            }
            keys.forEach { entries.remove(it) }
        }
    }

    fun invalidatePostThread(postId: Long, threadIdHint: Long? = null) {
        synchronized(lock) {
            mutationVersion += 1
            val staleKeys = ArrayList<String>()
            var threadId: Long? = threadIdHint
            entries.forEach { (key, entry) ->
                if (containsPost(entry.thread, postId) || containsPost(entry.posts, postId)) {
                    staleKeys.add(key)
                    if (threadId == null) threadId = entry.threadId
                }
            }
            staleKeys.forEach { entries.remove(it) }
            val resolvedThreadId = threadId ?: return
            // Also invalidate sibling pages of the same thread because pagination shifts after delete.
            val siblingKeys = entries.filter { it.value.threadId == resolvedThreadId }.keys.toList()
            siblingKeys.forEach { entries.remove(it) }
        }
    }

    fun patchThread(threadId: Long, transform: (JSONObject) -> Unit) {
        synchronized(lock) {
            mutationVersion += 1
            entries.values.forEach { entry ->
                if (entry.threadId != threadId) return@forEach
                val current = entry.thread ?: return@forEach
                transform(current)
                entry.mergedThread = null
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
            mutationVersion += 1
        }
    }

    fun size(): Int = synchronized(lock) { entries.size }

    private fun containsPost(payload: JSONObject?, postId: Long): Boolean {
        if (payload == null) return false
        val posts = payload.optJSONArray("posts")
        if (posts != null) {
            for (i in 0 until posts.length()) {
                if (posts.optJSONObject(i)?.optLong("post_id") == postId) return true
            }
        }
        return payload.optJSONObject("post")?.optLong("post_id") == postId
    }

    private fun trimLocked() {
        while (entries.size > maxPages) {
            val eldest = entries.keys.firstOrNull() ?: break
            entries.remove(eldest)
        }
    }

    companion object {
        const val DEFAULT_MAX_PAGES = 5
        const val MIN_PAGES = 1
        const val MAX_PAGES = 50
    }
}
