/** Proxied forum login WebView; profile cookies are captured by WebProfiles. */
package app.tuivoz.feature

import android.graphics.Bitmap
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import app.tuivoz.TuiVozApp
import app.tuivoz.webview.BaseWebViewScreen
import app.tuivoz.webview.WebProfiles

@Composable
fun ForumLoginScreen(onBack: () -> Unit) {
    ScreenReadyWhen(true)
    val graph = TuiVozApp.graph
    val baseUrl = graph.prefs.baseUrl.trimEnd('/')
    val accountId = graph.prefs.activeAccountId
    val guest = accountId <= 0L

    BaseWebViewScreen(
        url = "$baseUrl/forum/login/",
        title = "Đăng nhập forum voz",
        onClose = onBack,
        profileBaseUrl = baseUrl,
        profileAccountId = accountId.takeIf { !guest },
        profileGuest = guest,
        createClient = { onError ->
            object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    onError(null)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    WebProfiles.onPageFinished(view, baseUrl)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        onError(error?.description?.toString()?.ifBlank { null } ?: "Không tải được trang diễn đàn.")
                    }
                }
            }
        }
    )
}
