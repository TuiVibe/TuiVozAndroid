/** Reusable isolated WebView host for rendered <iframe> media embeds. */
package app.tuivoz.webview

import android.graphics.Color
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

private fun escapeHtmlAttr(value: String): String = value
    .replace("&", "&amp;")
    .replace("\"", "&quot;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("'", "&#39;")

fun buildEmbedHtml(src: String): String {
    val safeSrc = escapeHtmlAttr(src.trim())
    return """
        <!doctype html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
          <style>
            html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden;background:transparent;}
            iframe{display:block;width:100%;height:100%;border:0;background:transparent;}
          </style>
        </head>
        <body>
          <iframe src="$safeSrc"
            title="Nội dung media nhúng"
            loading="lazy"
            referrerpolicy="strict-origin-when-cross-origin"
            sandbox="allow-scripts allow-same-origin allow-presentation allow-popups"
            allow="fullscreen; picture-in-picture; encrypted-media"
            allowfullscreen></iframe>
        </body>
        </html>
    """.trimIndent()
}

private class EmbedHost(
    private val context: android.content.Context,
    private val src: String,
    private val baseUrl: String,
    backgroundColor: Int
) {
    val root = FrameLayout(context).apply { setBackgroundColor(backgroundColor) }
    private var webView: WebView? = null

    fun start() {
        if (webView != null) return
        val view = IsolatedWebView.create(context, backgroundColor = 0)
        webView = view
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        view.loadDataWithBaseURL(
            baseUrl.trimEnd('/') + "/",
            buildEmbedHtml(src),
            "text/html",
            "UTF-8",
            null
        )
    }

    fun stop() {
        val view = webView ?: return
        webView = null
        IsolatedWebView.destroy(view)
    }

    fun pause() {
        webView?.onPause()
    }

    fun resume() {
        webView?.onResume()
    }
}

@Composable
fun EmbedWebView(
    src: String?,
    modifier: Modifier = Modifier.fillMaxWidth(),
    baseUrl: String = "https://tuivoz.vercel.app/",
    backgroundColor: Int = Color.TRANSPARENT,
    active: Boolean = true
) {
    if (src.isNullOrBlank()) return
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val host = remember(context, src, baseUrl, backgroundColor) {
        EmbedHost(context, src, baseUrl, backgroundColor)
    }
    DisposableEffect(host, lifecycleOwner, active) {
        if (!active) {
            host.stop()
            onDispose {}
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> host.resume()
                    Lifecycle.Event.ON_PAUSE -> host.pause()
                    Lifecycle.Event.ON_START -> host.start()
                    Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> host.stop()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) host.start()
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) host.resume()
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                host.stop()
            }
        }
    }
    if (!active) return
    key(host) {
        AndroidView(
            factory = { host.root },
            modifier = modifier
        )
    }
}
