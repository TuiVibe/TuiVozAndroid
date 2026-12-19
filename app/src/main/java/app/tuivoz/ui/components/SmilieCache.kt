/** Memory + disk cache for Voz smilie images (same URLs as web imgSrc). */
package app.tuivoz.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import app.tuivoz.core.Fmt
import app.tuivoz.core.Smilie
import app.tuivoz.data.TuiVozApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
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
    private val locks = ConcurrentHashMap<String, Any>()
    private val queued = ConcurrentHashMap.newKeySet<String>()
    private val fallbacks = ConcurrentHashMap<String, String>()
    private val logicalSizes = ConcurrentHashMap<String, Pair<Int, Int>>()
    private val sharper = ConcurrentHashMap<String, String>()
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "tuivoz-smilies").apply { isDaemon = true }
    }
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    fun cached(url: String): Bitmap? {
        val key = url.trim()
        if (key.isEmpty()) return null
        val hit = memory.get(key)
        return hit?.takeIf { !it.isRecycled }
    }

    fun register(smilies: List<Smilie>) {
        for (smilie in smilies) {
            val url1x = smilie.imageUrl.trim()
            if (!url1x.startsWith("https://data.voz.vn/")) continue
            val url2x = smilie.imageUrl2x.trim()
            val size = (smilie.width.takeIf { it > 0 } ?: 24) to (smilie.height.takeIf { it > 0 } ?: 24)
            logicalSizes[url1x] = size
            if (url2x.startsWith("https://data.voz.vn/")) {
                logicalSizes[url2x] = size
                fallbacks[url2x] = url1x
                sharper[url1x] = url2x
            }
        }
    }

    fun fallbackFor(url: String): String = fallbacks[url.trim()] ?: ""

    fun logicalSize(url: String): Pair<Int, Int>? = logicalSizes[url.trim()]

    fun sharpUrl(url: String): String {
        val key = url.trim()
        return sharper[key] ?: key
    }

    private fun diskFile(context: Context, url: String): File {
        val dir = File(context.applicationContext.filesDir, "smilie_cache")
        if (!dir.exists()) dir.mkdirs()
        val digest = MessageDigest.getInstance("SHA-1").digest(url.toByteArray(Charsets.UTF_8))
        val name = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(dir, name)
    }

    private fun decode(bytes: ByteArray?): Bitmap? {
        if (bytes == null || bytes.isEmpty()) return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    private fun writeDisk(file: File, bytes: ByteArray) {
        runCatching {
            val dir = file.parentFile ?: return@runCatching
            if (!dir.exists()) dir.mkdirs()
            val tmp = File(dir, file.name + ".tmp")
            tmp.writeBytes(bytes)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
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
        val lock = locks.computeIfAbsent(key) { Any() }
        synchronized(lock) {
            cached(key)?.let { return it }
            val file = diskFile(context, key)
            if (file.isFile && file.length() > 0L) {
                val bytes = runCatching { file.readBytes() }.getOrNull()
                val diskBitmap = decode(bytes)
                if (diskBitmap != null) {
                    memory.put(key, diskBitmap)
                    return diskBitmap
                }
                runCatching { file.delete() }
            }
            val fallback = fallbackUrl.trim().ifEmpty { fallbackFor(key) }
            val bytes = fetch(apiBase, key, proxy)
                ?: fallback.takeIf { it.isNotEmpty() && it != key }?.let { fetch(apiBase, it, proxy) }
                ?: return null
            val bitmap = decode(bytes) ?: return null
            writeDisk(file, bytes)
            memory.put(key, bitmap)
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
        val appContext = context.applicationContext
        for (entry in entries) {
            val key = entry.url.trim()
            if (key.isEmpty() || cached(key) != null) continue
            if (!queued.add(key)) continue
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
                res.body?.bytes()
            }
        } catch (_: Exception) {
            null
        }
    }
}
