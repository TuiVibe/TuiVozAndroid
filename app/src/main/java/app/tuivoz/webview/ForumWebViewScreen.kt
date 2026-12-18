/** In-app WebView for TuiVoz forum pages (e.g. logout before adding another account). */
package app.tuivoz.webview

import android.graphics.Bitmap
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import app.tuivoz.TuiVozApp

@Composable
fun ForumWebViewScreen(
    url: String,
    title: String = "Diễn đàn voz.vn",
    onClose: () -> Unit
) {
    val graph = TuiVozApp.graph
    val baseUrl = graph.prefs.baseUrl.trimEnd('/')

    BaseWebViewScreen(
        url = url,
        title = title,
        onClose = onClose,
        profileBaseUrl = baseUrl,
        profileAccountId = graph.prefs.activeAccountId.takeIf { it > 0L },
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
