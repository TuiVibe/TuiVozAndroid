/** Disk cache for post, avatar and smilie images only, stored in app cacheDir so Android may clear it. API JSON is never written to disk; thread pages live only in PageRamCache. */
package app.tuivoz.cache

import android.content.Context
import android.util.LruCache
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class ContentCache(context: Context) {
    data class Entry(val bytes: ByteArray, val mime: String)

    private val dir = File(context.applicationContext.cacheDir, "tuivoz_content_cache")
    private val lock = ReentrantLock()
    @Volatile private var enabled = true
    @Volatile private var ttlMillis = 7L * 24L * 60L * 60L * 1000L
    @Volatile private var maxBytes = 1000L * 1024L * 1024L
    private var knownSize = -1L
    private var lastScanAt = 0L
    private var lastPruneAt = 0L
    private val maintenanceQueued = AtomicBoolean(false)
    private val maintenanceExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "tuivoz-content-cache").apply { isDaemon = true }
    }
    private var lastEnabled: Boolean? = null
    private var lastDays = -1
    private var lastMaxMb = -1

    /** Removes legacy thread JSON cache from older builds; call off the main thread. */
    fun cleanupLegacy() {
        val _ = runCatching {
            dir.listFiles()?.forEach { file ->
                if (file.name.startsWith("thread_")) {
                    val _ = runCatching { file.deleteRecursively() }
                }
            }
        }
    }

    fun configure(enabled: Boolean, retentionDays: Int, maxMb: Int, performMaintenance: Boolean = true) {
        val days = retentionDays.coerceIn(1, 365)
        val mb = maxMb.coerceIn(10, 10000)
        lock.withLock {
            if (lastEnabled == enabled && lastDays == days && lastMaxMb == mb) return
            lastEnabled = enabled
            lastDays = days
            lastMaxMb = mb
            this.enabled = enabled
            ttlMillis = days * 24L * 60L * 60L * 1000L
            maxBytes = mb * 1024L * 1024L
            if (!enabled) {
                clearAllLocked()
            } else {
                // Drop memory-only fallback entries from disabled mode; disk cache is authoritative now.
                memoryEntry.evictAll()
                if (performMaintenance) scheduleMaintenance(force = true)
            }
        }
    }

    val isEnabled: Boolean get() = enabled

    fun get(namespace: String, key: String): Entry? {
        if (!enabled) return null
        return lock.withLock {
            if (!enabled) return@withLock null
            if (!dir.exists()) {
                knownSize = 0L
                return@withLock null
            }
            val file = fileFor(namespace, key)
            if (!file.isFile) return@withLock null
            val now = System.currentTimeMillis()
            if (now - file.lastModified() > ttlMillis) {
                deleteFileLocked(file)
                return@withLock null
            }
            memoryEntry.get(memoryKey(namespace, key))?.let { cached ->
                file.setLastModified(now)
                return@withLock cached
            }
            val entry = runCatching { readEntry(file) }.getOrNull()
            if (entry == null) {
                deleteFileLocked(file)
                return@withLock null
            }
            file.setLastModified(now)
            memoryEntry.put(memoryKey(namespace, key), entry)
            entry
        }
    }

    fun put(namespace: String, key: String, bytes: ByteArray, mime: String) {
        if (!enabled || bytes.isEmpty() || bytes.size > 64 * 1024 * 1024) return
        lock.withLock {
            if (!enabled) return
            if (!dir.exists()) {
                knownSize = 0L
                dir.mkdirs()
            }
            val file = fileFor(namespace, key)
            val oldLength = if (file.isFile) file.length() else 0L
            val tmp = File(dir, file.name + ".tmp")
            val ok = runCatching {
                writeEntry(tmp, bytes, mime)
                if (file.exists()) file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            }.isSuccess
            if (!ok) {
                val _ = runCatching { tmp.delete() }
                return
            }
            file.setLastModified(System.currentTimeMillis())
            memoryEntry.put(memoryKey(namespace, key), Entry(bytes, mime))
            if (knownSize >= 0L) {
                knownSize = (knownSize - oldLength + file.length()).coerceAtLeast(0L)
                if (knownSize > maxBytes) scheduleMaintenance(force = true)
            } else {
                scheduleMaintenance()
            }
        }
    }

    fun clear() {
        lock.withLock { clearAllLocked() }
    }

    private val memoryEntry = object : LruCache<String, Entry>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Entry): Int = value.bytes.size + key.length
    }

    private fun scheduleMaintenance(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastScanAt < SCAN_INTERVAL_MS || now - lastPruneAt < PRUNE_INTERVAL_MS)) return
        if (!maintenanceQueued.compareAndSet(false, true)) return
        maintenanceExecutor.execute {
            try {
                lock.withLock {
                    if (!enabled) return@withLock
                    val at = System.currentTimeMillis()
                    knownSize = scanSizeLocked()
                    lastScanAt = at
                    if (force || knownSize > maxBytes || at - lastPruneAt >= PRUNE_INTERVAL_MS) {
                        pruneLocked()
                        lastPruneAt = at
                    }
                }
            } finally {
                maintenanceQueued.set(false)
            }
        }
    }

    private fun clearDiskLocked() {
        if (dir.exists()) {
            dir.listFiles()?.forEach { val _ = runCatching { it.deleteRecursively() } }
        }
        knownSize = 0L
    }
    private fun clearAllLocked() {
        clearDiskLocked()
        memoryEntry.evictAll()
    }

    private fun memoryKey(namespace: String, key: String): String = "${safeNamespace(namespace)}|$key"

    fun getMemory(namespace: String, key: String): Entry? = memoryEntry.get(memoryKey(namespace, key))

    fun putMemory(namespace: String, key: String, entry: Entry) {
        memoryEntry.put(memoryKey(namespace, key), entry)
    }

    private fun pruneLocked() {
        if (!dir.exists()) {
            knownSize = 0L
            return
        }
        val now = System.currentTimeMillis()
        val alive = ArrayList<File>()
        var total = 0L
        dir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            if (file.name.endsWith(".tmp") || now - file.lastModified() > ttlMillis) {
                val _ = runCatching { file.delete() }
                return@forEach
            }
            total += file.length()
            alive.add(file)
        }
        if (total > maxBytes) {
            alive.sortBy { it.lastModified() }
            for (file in alive) {
                if (total <= maxBytes) break
                val length = file.length()
                if (runCatching { file.delete() }.getOrDefault(false)) total -= length
            }
        }
        knownSize = total.coerceAtLeast(0L)
    }

    private fun scanSizeLocked(): Long =
        dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }?.sumOf { it.length() } ?: 0L

    private fun deleteFileLocked(file: File) {
        val length = file.length()
        if (runCatching { file.delete() }.getOrDefault(false) && knownSize >= 0L) {
            knownSize = (knownSize - length).coerceAtLeast(0L)
        }
    }

    private fun safeNamespace(namespace: String): String =
        namespace.replace(namespaceBadCharsRe, "_").ifBlank { "cache" }

    private fun fileFor(namespace: String, key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hash = digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(dir, "${safeNamespace(namespace)}_$hash.bin")
    }

    private fun writeEntry(file: File, bytes: ByteArray, mime: String) {
        val mimeBytes = mime.take(120).toByteArray(Charsets.UTF_8)
        DataOutputStream(BufferedOutputStream(FileOutputStream(file))).use { out ->
            out.writeInt(mimeBytes.size)
            out.write(mimeBytes)
            out.write(bytes)
        }
    }

    private fun readEntry(file: File): Entry? {
        DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
            val mimeLength = input.readInt()
            if (mimeLength < 0 || mimeLength > 4096) return null
            val mimeBytes = ByteArray(mimeLength)
            input.readFully(mimeBytes)
            val maxBytes = 64L * 1024L * 1024L
            val payloadLength = file.length() - 4L - mimeLength
            if (payloadLength <= 0L || payloadLength > maxBytes) return null
            val bytes = ByteArray(payloadLength.toInt())
            input.readFully(bytes)
            if (bytes.isEmpty()) return null
            return Entry(bytes, String(mimeBytes, Charsets.UTF_8))
        }
    }

    companion object {
        private val namespaceBadCharsRe = Regex("[^A-Za-z0-9_-]")
        private const val SCAN_INTERVAL_MS = 60_000L
        private const val PRUNE_INTERVAL_MS = 5 * 60_000L
        const val NAMESPACE_IMAGE = "image"
        const val NAMESPACE_SMILIE = "smilie"
    }
}
