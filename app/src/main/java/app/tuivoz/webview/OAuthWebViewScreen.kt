/** In-app OAuth WebView; captures vozma26://oauth redirects and forum cookies. */
package app.tuivoz.webview

import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun OAuthWebViewScreen(
    url: String,
    baseUrl: String,
    onOAuthUri: (Uri) -> Unit,
    onClose: () -> Unit
) {
    val done = remember { AtomicBoolean(false) }

    fun handleOAuth(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val uri = Uri.parse(raw)
        val custom = uri.scheme.equals("vozma26", ignoreCase = true) &&
            uri.host.equals("oauth", ignoreCase = true)
        val proxyCallback = (uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true)) &&
            uri.host.equals(Uri.parse(baseUrl).host, ignoreCase = true) &&
            uri.path?.trimEnd('/') == "/oauth-callback" &&
            (!uri.getQueryParameter("code").isNullOrBlank() ||
                !uri.getQueryParameter("error").isNullOrBlank() ||
                !uri.getQueryParameter("error_description").isNullOrBlank())
        if (custom || proxyCallback) {
            if (done.compareAndSet(false, true)) {
                extractForumCookies(baseUrl)
                onOAuthUri(uri)
            }
            return true
        }
        return false
    }

    BaseWebViewScreen(
        url = url,
        title = "Đăng nhập voz.vn",
        onClose = onClose,
        createClient = { onError ->
            object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    if (handleOAuth(request?.url?.toString())) {
                        view?.stopLoading()
                        return true
                    }
                    return false
                }

                @Deprecated("Deprecated in Java")
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                    if (handleOAuth(url)) {
                        view?.stopLoading()
                        return true
                    }
                    return false
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (handleOAuth(url)) {
                        view?.stopLoading()
                        return
                    }
                    onError(null)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    extractForumCookies(baseUrl, url)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (handleOAuth(request?.url?.toString())) return
                    if (request?.isForMainFrame == true && !done.get()) {
                        onError(error?.description?.toString()?.ifBlank { null } ?: "Không tải được trang đăng nhập.")
                    }
                }
            }
        }
    )
}
