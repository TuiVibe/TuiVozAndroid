/** In-app updater: checks GitHub releases and installs the latest APK. */
package app.tuivoz.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import app.tuivoz.BuildConfig
import app.tuivoz.core.Prefs
import app.tuivoz.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val tag: String,
    val versionName: String,
    val apkUrl: String,
    val releaseUrl: String,
    val notes: String
)

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(val progress: Float?) : UpdateDownloadState
    data object Installing : UpdateDownloadState
    data class PermissionNeeded(val apkFile: File) : UpdateDownloadState
    data class Error(val message: String) : UpdateDownloadState
}

class AppUpdater(
    context: Context,
    private val prefs: Prefs,
    private val settings: SettingsStore
) {
    private val appContext = context.applicationContext
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _available = MutableStateFlow<UpdateInfo?>(null)
    val available: StateFlow<UpdateInfo?> = _available

    private val _state = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val state: StateFlow<UpdateDownloadState> = _state

    @Volatile
    private var checking = false

    @Volatile
    private var downloading = false

    @Volatile
    private var pendingInstall: File? = null

    @Volatile
    private var permissionRequested = false

    private val updatesDir: File
        get() = File(appContext.cacheDir, "updates").apply { mkdirs() }

    private val apkFile: File
        get() = File(updatesDir, "Tuivoz-update.apk")

    /** Called once at app launch: clears stale APK, then checks if the interval has elapsed. */
    suspend fun checkOnLaunch() {
        cleanupDownloaded()
        val current = settings.settings.value
        if (!current.updateCheckEnabled) return
        val intervalMs = current.updateCheckIntervalHours.coerceAtLeast(1) * 60L * 60L * 1000L
        val last = prefs.getLong(KEY_LAST_CHECK)
        val now = System.currentTimeMillis()
        if (last > 0L && now - last < intervalMs) return
        runCheck()
    }

    /** Manual check triggered from Settings. */
    suspend fun checkNow(): UpdateInfo? = runCheck()

    fun dismiss() {
        _available.value = null
        if (!downloading) _state.value = UpdateDownloadState.Idle
    }

    /** Deletes any downloaded APK left in the cache folder. */
    suspend fun cleanupDownloaded() {
        pendingInstall = null
        permissionRequested = false
        if (!downloading) {
            withContext(Dispatchers.IO) {
                val _ = runCatching { File(appContext.cacheDir, "updates").deleteRecursively() }
                prefs.putString(KEY_PENDING_TAG, "")
            }
            _state.value = UpdateDownloadState.Idle
        }
    }

    suspend fun downloadAndInstall(context: Context) {
        val info = _available.value ?: return
        if (downloading) return
        downloading = true
        try {
            val file = withContext(Dispatchers.IO) {
                val target = apkFile
                val alreadyDownloaded = target.exists() && target.length() > 0L &&
                    prefs.getString(KEY_PENDING_TAG) == info.tag
                if (alreadyDownloaded) {
                    _state.value = UpdateDownloadState.Downloading(1f)
                    return@withContext target
                }
                _state.value = UpdateDownloadState.Downloading(null)
                downloadApk(info.apkUrl, target)
                target
            }
            prefs.putString(KEY_PENDING_TAG, info.tag)
            pendingInstall = file
            installApk(context, file)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = UpdateDownloadState.Error(e.message ?: "Không tải được bản cập nhật.")
        } finally {
            downloading = false
        }
    }

    fun requestPermission(context: Context) {
        if (canInstallPackages()) return
        permissionRequested = true
        openInstallPermissionSettings(context)
    }

    /** Called from Activity.onResume so install resumes after the user grants permission. */
    fun onResume(context: Context) {
        if (!permissionRequested) return
        permissionRequested = false
        if (!canInstallPackages()) return
        val file = pendingInstall ?: return
        if (!file.exists()) {
            pendingInstall = null
            _state.value = UpdateDownloadState.Error("Tệp cập nhật không còn tồn tại.")
            return
        }
        installApk(context, file)
    }

    private suspend fun runCheck(): UpdateInfo? {
        if (checking) return _available.value
        checking = true
        var result: UpdateInfo? = null
        var succeeded = false
        try {
            result = withContext(Dispatchers.IO) { fetchLatestUpdate() }
            succeeded = true
            _available.value = result
            if (result == null) {
                if (_state.value !is UpdateDownloadState.Installing) _state.value = UpdateDownloadState.Idle
            }
        } finally {
            if (succeeded) prefs.putLong(KEY_LAST_CHECK, System.currentTimeMillis())
            checking = false
        }
        return result
    }

    private fun fetchLatestUpdate(): UpdateInfo? {
        val request = Request.Builder()
            .url(RELEASES_API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "TuiVozAndroid/${BuildConfig.VERSION_NAME}")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("GitHub trả về HTTP ${response.code}.")
            val text = response.body.string()
            val releases = JSONArray(text)
            val currentParts = versionParts(BuildConfig.VERSION_NAME)
            var best: UpdateInfo? = null
            var bestParts: List<Int>? = null
            for (i in 0 until releases.length()) {
                val release = releases.optJSONObject(i) ?: continue
                if (release.optBoolean("draft", false) || release.optBoolean("prerelease", false)) continue
                val tag = release.optString("tag_name").trim()
                if (tag.isEmpty()) continue
                val parts = versionParts(tag)
                if (parts.isEmpty()) continue
                if (compareVersions(parts, currentParts) <= 0) continue
                val asset = pickApkAsset(release) ?: continue
                val apkUrl = asset.optString("browser_download_url").trim()
                if (apkUrl.isEmpty()) continue
                if (bestParts == null || compareVersions(parts, bestParts) > 0) {
                    bestParts = parts
                    best = UpdateInfo(
                        tag = tag,
                        versionName = tag.removePrefix("v").removePrefix("V"),
                        apkUrl = apkUrl,
                        releaseUrl = release.optString("html_url"),
                        notes = release.optString("body").orEmpty()
                    )
                }
            }
            return best
        }
    }

    private fun pickApkAsset(release: JSONObject): JSONObject? {
        val assets = release.optJSONArray("assets") ?: return null
        val apks = mutableListOf<JSONObject>()
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name")
            if (name.endsWith(".apk", ignoreCase = true)) apks.add(asset)
        }
        if (apks.isEmpty()) return null
        apks.firstOrNull { it.optString("name").equals("Tuivoz.apk", ignoreCase = true) }?.let { return it }
        apks.firstOrNull { it.optString("name").contains("universal", ignoreCase = true) }?.let { return it }
        val arm64 = Build.SUPPORTED_ABIS?.any { it.equals("arm64-v8a", ignoreCase = true) } == true
        if (!arm64) return null
        return apks.firstOrNull { it.optString("name").contains("arm64", ignoreCase = true) }
    }

    private fun downloadApk(url: String, target: File) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, target.name + ".part")
        if (temp.exists()) temp.delete()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.android.package-archive")
            .header("User-Agent", "TuiVozAndroid/${BuildConfig.VERSION_NAME}")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("Tải bản cập nhật thất bại (HTTP ${response.code}).")
            val body = response.body
            val total = body.contentLength()
            body.byteStream().use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var copied = 0L
                    var lastPercent = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (total > 0L) {
                            val percent = ((copied * 100L) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                _state.value = UpdateDownloadState.Downloading(percent / 100f)
                            }
                        }
                    }
                    output.flush()
                    if (copied <= 0L) throw IllegalStateException("Tệp cập nhật rỗng.")
                }
            }
        }
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }

    private fun installApk(context: Context, file: File) {
        if (!canInstallPackages()) {
            _state.value = UpdateDownloadState.PermissionNeeded(file)
            requestPermission(context)
            return
        }
        try {
            val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            _state.value = UpdateDownloadState.Installing
        } catch (e: Exception) {
            _state.value = UpdateDownloadState.Error(e.message ?: "Không mở được trình cài đặt.")
        }
    }

    private fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || appContext.packageManager.canRequestPackageInstalls()

    private fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appContext.packageName}")
            )
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            _state.value = UpdateDownloadState.Error("Không mở được cài đặt quyền cài đặt ứng dụng.")
        }
    }

    companion object {
        private const val OWNER = "TuiVibe"
        private const val REPO = "TuiVozAndroid"
        private const val RELEASES_API = "https://api.github.com/repos/$OWNER/$REPO/releases?per_page=30"
        private const val KEY_LAST_CHECK = "update_last_check_ms"
        private const val KEY_PENDING_TAG = "update_pending_tag"

        private val versionDigitsRe = Regex("\\d+")

        fun versionParts(raw: String): List<Int> {
            val cleaned = raw.trim().removePrefix("v").removePrefix("V")
            return versionDigitsRe.findAll(cleaned).map { it.value.toIntOrNull() ?: 0 }.toList()
        }

        fun compareVersions(a: List<Int>, b: List<Int>): Int {
            val count = maxOf(a.size, b.size)
            for (i in 0 until count) {
                val left = a.getOrElse(i) { 0 }
                val right = b.getOrElse(i) { 0 }
                if (left != right) return left.compareTo(right)
            }
            return 0
        }
    }
}
