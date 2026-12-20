/** Memory + controlled disk cache for Voz smilie images (same URLs as web imgSrc). */
package app.tuivoz.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import app.tuivoz.TuiVozApp
import app.tuivoz.cache.ContentCache
import app.tuivoz.core.Fmt
import app.tuivoz.core.Smilie
import app.tuivoz.data.TuiVozApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object SmilieCache {
    data class Entry(val url: String, val fallbackUrl: String = "")

    private val memory: LruCache<String, Bitmap> by lazy {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024L / 64L).toInt().coerceIn(1024, 8192)
        object : LruCache<String, Bitmap>(maxKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = maxOf(1, value.byteCount / 1024)
        }
    }
    private val locks = Array(64) { Any() }
    private val queued = ConcurrentHashMap.newKeySet<String>()
    private val fallbacks = ConcurrentHashMap<String, String>()
    private val logicalSizes = ConcurrentHashMap<String, Pair<Int, Int>>()
    private val sharper = ConcurrentHashMap<String, String>()
    private const val MAX_METADATA_ENTRIES = 4096
    private const val MAX_PREFETCH_QUEUE = 256
    private val prefetchLock = Any()
    private val registerLock = Any()
    @Volatile private var registeredSource: java.lang.ref.WeakReference<List<Smilie>>? = null

    private fun <K, V> putMetadata(map: ConcurrentHashMap<K, V>, key: K, value: V) {
        if (!map.containsKey(key) && map.size >= MAX_METADATA_ENTRIES) map.clear()
        map[key] = value
    }
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "tuivoz-smilies").apply { isDaemon = true }
    }
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private fun contentCache(): ContentCache? =
        runCatching { TuiVozApp.graph.contentCache }.getOrNull()

    private fun memoryKey(url: String): String = url.trim()

    fun cached(url: String): Bitmap? {
        val key = memoryKey(url)
        if (key.isEmpty()) return null
        val hit = memory.get(key)
        return hit?.takeIf { !it.isRecycled }
    }

    fun register(smilies: List<Smilie>) {
        if (registeredSource?.get() === smilies) return
        synchronized(registerLock) {
            if (registeredSource?.get() === smilies) return
            for (smilie in smilies) {
                val url1x = smilie.imageUrl.trim()
                if (!url1x.startsWith("https://data.voz.vn/")) continue
                val url2x = smilie.imageUrl2x.trim()
                val size = (smilie.width.takeIf { it > 0 } ?: 24) to (smilie.height.takeIf { it > 0 } ?: 24)
                putMetadata(logicalSizes, url1x, size)
                if (url2x.startsWith("https://data.voz.vn/")) {
                    putMetadata(logicalSizes, url2x, size)
                    putMetadata(fallbacks, url2x, url1x)
                    putMetadata(sharper, url1x, url2x)
                }
            }
            registeredSource = java.lang.ref.WeakReference(smilies)
        }
    }

    fun fallbackFor(url: String): String = fallbacks[url.trim()] ?: ""

    fun logicalSize(url: String): Pair<Int, Int>? = logicalSizes[url.trim()]

    fun sharpUrl(url: String): String {
        val key = url.trim()
        return sharper[key] ?: key
    }

    private fun decode(bytes: ByteArray?): Bitmap? {
        if (bytes == null || bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        if (bounds.outWidth.toLong() * bounds.outHeight > 16_000_000L) return null
        return app.tuivoz.stickers.ImageCodec.decodeScaled(bytes, 512)
    }

    /** Drops catalog-derived metadata after logout/base-URL change to release stale smilie lists. */
    fun reset() {
        synchronized(registerLock) {
            registeredSource = null
        }
        logicalSizes.clear()
        fallbacks.clear()
        sharper.clear()
        queued.clear()
        memory.evictAll()
    }

    private fun loadBlocking(
        context: Context,
        apiBase: String,
        url: String,
        fallbackUrl: String,
        proxy: Boolean
    ): Bitmap? {
        val key = url.trim()
        if (key.isEmpty()) return null
        cached(key)?.let { return it }
        val lock = locks[(key.hashCode() and Int.MAX_VALUE) % locks.size]
        synchronized(lock) {
            cached(key)?.let { return it }
            val cache = contentCache()
            cache?.get(ContentCache.NAMESPACE_SMILIE, key)?.let { disk ->
                decode(disk.bytes)?.let { bitmap ->
                    memory.put(key, bitmap)
                    return bitmap
                }
            }
            val fallback = fallbackUrl.trim().ifEmpty { fallbackFor(key) }
            if (fallback.isNotEmpty() && fallback != key) {
                cache?.get(ContentCache.NAMESPACE_SMILIE, fallback)?.let { disk ->
                    decode(disk.bytes)?.let { bitmap ->
                        memory.put(key, bitmap)
                        memory.put(fallback, bitmap)
                        return bitmap
                    }
                }
            }
            var resolvedKey = key
            var bytes = fetch(apiBase, resolvedKey, proxy)
            if (bytes == null && fallback.isNotEmpty() && fallback != key) {
                bytes = fetch(apiBase, fallback, proxy)
                if (bytes != null) resolvedKey = fallback
            }
            val rawBytes = bytes ?: return null
            val bitmap = decode(rawBytes) ?: return null
            if (cache != null && cache.isEnabled) {
                cache.put(ContentCache.NAMESPACE_SMILIE, resolvedKey, rawBytes, "image/*")
            }
            memory.put(key, bitmap)
            if (resolvedKey != key) memory.put(resolvedKey, bitmap)
            return bitmap
        }
    }

    suspend fun load(
        context: Context,
        apiBase: String,
        url: String,
        fallbackUrl: String,
        proxy: Boolean
    ): Bitmap? = withContext(Dispatchers.IO) { loadBlocking(context, apiBase, url, fallbackUrl, proxy) }

    fun prefetch(context: Context, apiBase: String, entries: List<Entry>, proxy: Boolean) {
        if (entries.isEmpty()) return
        val appContext = context.applicationContext
        for (entry in entries) {
            val key = entry.url.trim()
            if (key.isEmpty() || cached(key) != null) continue
            val accepted = synchronized(prefetchLock) {
                if (queued.size >= MAX_PREFETCH_QUEUE) false else queued.add(key)
            }
            if (!accepted) continue
            executor.execute {
                try {
                    loadBlocking(appContext, apiBase, key, entry.fallbackUrl, proxy)
                } finally {
                    queued.remove(key)
                }
            }
        }
    }

    private fun fetch(apiBase: String, url: String, proxy: Boolean): ByteArray? {
        val resolved = Fmt.imageSrc(apiBase, url, proxy)
        val request = Request.Builder()
            .url(resolved)
            .header("Accept", "image/*")
            .header("User-Agent", TuiVozApi.BROWSER_UA)
            .build()
        return try {
            client.newCall(request).execute().use { res ->
                if (!res.isSuccessful) return null
                val type = res.header("Content-Type").orEmpty()
                if (type.isNotBlank() && !type.startsWith("image/")) return null
                res.body?.byteStream()?.use { stream ->
                    val maxBytes = 8L * 1024L * 1024L
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > maxBytes) return null
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
