/** Detects Android network state for the automatic data-saving mode. */
package app.tuivoz.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

/**
 * Mirrors TuiVoz web `lib/dataSaving.js` auto mode: active on cellular
 * (4G/5G) or when Android Data Saver is on; ordinary WiFi stays inactive.
 */
class DataSavingMonitor(context: Context) {
    private val appContext = context.applicationContext
    private val connectivity: ConnectivityManager? =
        appContext.getSystemService(ConnectivityManager::class.java)

    private val _autoActive = kotlinx.coroutines.flow.MutableStateFlow(computeAuto())
    val autoActive: kotlinx.coroutines.flow.StateFlow<Boolean> = _autoActive

    val autoActiveNow: Boolean get() = _autoActive.value

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refresh()
        override fun onLost(network: Network) = refresh()
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = refresh()
    }

    init {
        val _ = runCatching { connectivity?.registerDefaultNetworkCallback(callback) }
    }

    private fun refresh() {
        _autoActive.value = computeAuto()
    }

    private fun computeAuto(): Boolean {
        val cm = connectivity ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return true
        return cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    }

    fun isActive(dataSavingMode: String): Boolean = when (dataSavingMode) {
        "on" -> true
        "off" -> false
        else -> autoActiveNow
    }
}

/** Data-saving swaps attachment images to their low-res thumbnail; other URLs go through normal proxy rules. */
fun dataSavingSafeImageSrc(
    apiBase: String,
    raw: String,
    proxy: Boolean,
    dataSaving: Boolean,
    thumbs: Map<Long, app.tuivoz.core.Attachment>
): String {
    if (dataSaving) {
        val id = Fmt.attachmentIdFromUrl(raw)
        if (id != null) {
            val att = thumbs[id]
            if (att != null && !att.isVideo && !att.isAudio && att.thumbnailUrl.isNotBlank() && att.thumbnailUrl != att.url) {
                return Fmt.imageSrc(apiBase, att.thumbnailUrl, proxy)
            }
        }
    }
    return Fmt.postImageUrl(apiBase, raw, proxy)
}

fun app.tuivoz.settings.AppSettings.isDataSavingActive(autoActive: Boolean): Boolean = when (dataSaving) {
    "on" -> true
    "off" -> false
    else -> autoActive
}
