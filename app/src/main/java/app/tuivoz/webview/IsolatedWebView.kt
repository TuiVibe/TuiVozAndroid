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
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

object IsolatedWebView {
    private var activeCount = 0
    private var savedAcceptCookie: Boolean? = null
    private val lock = Any()

    private fun acquireStorageLock() {
        synchronized(lock) {
            if (activeCount == 0) {
                val manager = CookieManager.getInstance()
                savedAcceptCookie = runCatching { manager.acceptCookie() }.getOrNull()
                runCatching { manager.setAcceptCookie(false) }
            }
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
                return true
            }
            return false
        }
    }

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
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val url = request?.url?.toString().orEmpty()
                        if (request?.isForMainFrame == true) return true
                        val scheme = runCatching { Uri.parse(url).scheme?.lowercase() }.getOrNull()
                        return scheme != "http" && scheme != "https" && scheme != "about"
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
        runCatching {
            view.stopLoading()
            view.webChromeClient = WebChromeClient()
            view.webViewClient = WebViewClient()
            view.loadUrl("about:blank")
            view.clearHistory()
            view.removeAllViews()
        }
        runCatching {
            view.clearFormData()
        }
        (view.parent as? ViewGroup)?.removeView(view)
        val last = releaseStorageLock()
        runCatching {
            if (last) view.clearCache(true)
            view.destroy()
        }
        Unit
    }
}
