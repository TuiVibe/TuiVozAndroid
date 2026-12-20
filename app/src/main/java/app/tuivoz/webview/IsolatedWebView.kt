/** Reusable isolated WebView for embedded post media. Stores nothing (cookies/dom/cache disabled). */
package app.tuivoz.webview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebViewDatabase
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewFeature

object IsolatedWebView {
    private var activeCount = 0
    private var savedAcceptCookie: Boolean? = null
    private var savedServiceWorker: ServiceWorkerSnapshot? = null
    private val lock = Any()

    private data class ServiceWorkerSnapshot(
        val cacheMode: Int? = null,
        val contentAccess: Boolean? = null,
        val fileAccess: Boolean? = null,
        val blockNetworkLoads: Boolean? = null
    )

    private fun captureServiceWorker(): ServiceWorkerSnapshot? {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)) return null
        return runCatching {
            val settings = ServiceWorkerControllerCompat.getInstance().serviceWorkerWebSettings
            ServiceWorkerSnapshot(
                cacheMode = if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_CACHE_MODE)) {
                    runCatching { settings.cacheMode }.getOrNull()
                } else null,
                contentAccess = if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_CONTENT_ACCESS)) {
                    runCatching { settings.allowContentAccess }.getOrNull()
                } else null,
                fileAccess = if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_FILE_ACCESS)) {
                    runCatching { settings.allowFileAccess }.getOrNull()
                } else null,
                blockNetworkLoads = if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BLOCK_NETWORK_LOADS)) {
                    runCatching { settings.blockNetworkLoads }.getOrNull()
                } else null
            )
        }.getOrNull()
    }

    private fun hardenServiceWorker() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)) return
        runCatching {
            val settings = ServiceWorkerControllerCompat.getInstance().serviceWorkerWebSettings
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_CACHE_MODE)) {
                runCatching { settings.cacheMode = WebSettings.LOAD_NO_CACHE }
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_CONTENT_ACCESS)) {
                runCatching { settings.allowContentAccess = false }
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_FILE_ACCESS)) {
                runCatching { settings.allowFileAccess = false }
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BLOCK_NETWORK_LOADS)) {
                runCatching { settings.blockNetworkLoads = true }
            }
        }
    }

    private fun restoreServiceWorker(snapshot: ServiceWorkerSnapshot?) {
        if (snapshot == null || !WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)) return
        runCatching {
            val settings = ServiceWorkerControllerCompat.getInstance().serviceWorkerWebSettings
            snapshot.cacheMode?.let { runCatching { settings.cacheMode = it } }
            snapshot.contentAccess?.let { runCatching { settings.allowContentAccess = it } }
            snapshot.fileAccess?.let { runCatching { settings.allowFileAccess = it } }
            snapshot.blockNetworkLoads?.let { runCatching { settings.blockNetworkLoads = it } }
        }
    }

    private fun acquireStorageLock() {
        synchronized(lock) {
            if (activeCount == 0) {
                val manager = CookieManager.getInstance()
                savedAcceptCookie = runCatching { manager.acceptCookie() }.getOrNull()
                savedServiceWorker = captureServiceWorker()
            }
            runCatching { CookieManager.getInstance().setAcceptCookie(false) }
            hardenServiceWorker()
            activeCount += 1
        }
    }

    private fun releaseStorageLock(): Boolean {
        synchronized(lock) {
            if (activeCount > 0) activeCount -= 1
            if (activeCount == 0) {
                val restore = savedAcceptCookie
                savedAcceptCookie = null
                if (restore != null) runCatching { CookieManager.getInstance().setAcceptCookie(restore) }
                val swSnapshot = savedServiceWorker
                savedServiceWorker = null
                restoreServiceWorker(swSnapshot)
                return true
            }
            return false
        }
    }

    fun hasActiveWebViews(): Boolean = synchronized(lock) { activeCount > 0 }

    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION")
    fun create(
        context: Context,
        backgroundColor: Int = Color.TRANSPARENT,
        configure: (WebView) -> Unit = {}
    ): WebView {
        acquireStorageLock()
        try {
            return WebView(context).apply {
                setBackgroundColor(backgroundColor)
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    databaseEnabled = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    loadsImagesAutomatically = true
                    mediaPlaybackRequiresUserGesture = true
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    setSupportZoom(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                    loadWithOverviewMode = true
                    useWideViewPort = true
                    allowFileAccess = false
                    allowContentAccess = false
                    allowFileAccessFromFileURLs = false
                    allowUniversalAccessFromFileURLs = false
                    saveFormData = false
                    setGeolocationEnabled(false)
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }
                runCatching { clearCache(true) }
                runCatching { clearFormData() }
                CookieManager.getInstance().setAcceptCookie(false)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val url = request?.url?.toString().orEmpty()
                        if (request?.isForMainFrame == true) return true
                        val scheme = runCatching { Uri.parse(url).scheme?.lowercase() }.getOrNull()
                        return scheme != "http" && scheme != "https" && scheme != "about"
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val scheme = request?.url?.scheme?.lowercase()
                        if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "data" || scheme == "blob") {
                            return super.shouldInterceptRequest(view, request)
                        }
                        return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                    }
                }
                configure(this)
            }
        } catch (t: Throwable) {
            releaseStorageLock()
            throw t
        }
    }

    fun destroy(webView: WebView?) {
        val view = webView ?: return
        val appContext = view.context.applicationContext
        var last = false
        try {
            runCatching {
                view.onPause()
                view.stopLoading()
                view.webChromeClient = WebChromeClient()
                view.webViewClient = WebViewClient()
                view.loadUrl("about:blank")
                view.clearHistory()
                view.removeAllViews()
                runCatching { view.clearFormData() }
                runCatching { view.clearCache(true) }
            }
            (view.parent as? ViewGroup)?.removeView(view)
            runCatching { view.destroy() }
        } finally {
            last = releaseStorageLock()
        }
        if (last) {
            runCatching { WebViewDatabase.getInstance(appContext).clearFormData() }
            runCatching { WebViewDatabase.getInstance(appContext).clearHttpAuthUsernamePassword() }
        }
        Unit
    }
}
