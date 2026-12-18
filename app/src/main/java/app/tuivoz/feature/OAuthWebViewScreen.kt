/** In-app OAuth WebView; captures vozma26://oauth redirects and forum cookies. */
package app.tuivoz.feature

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.tuivoz.TuiVozApp
import app.tuivoz.ui.components.tvColors
import java.util.concurrent.atomic.AtomicBoolean

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun OAuthWebViewScreen(
    url: String,
    baseUrl: String,
    onOAuthUri: (Uri) -> Unit,
    onClose: () -> Unit
) {
    val tv = tvColors()
    val context = LocalContext.current
    val graph = TuiVozApp.graph
    val done = remember { AtomicBoolean(false) }
    val errorState = remember { mutableStateOf<String?>(null) }

    fun extractForumCookies(extraUrl: String? = null) {
        val cm = CookieManager.getInstance()
        cm.flush()
        val raw = listOfNotNull(
            cm.getCookie(baseUrl),
            extraUrl?.takeIf { it.startsWith("http") }?.let { cm.getCookie(it) }
        ).joinToString("; ")
        val map = LinkedHashMap<String, String>()
        raw.split(";").forEach { part ->
            val idx = part.indexOf('=')
            if (idx > 0) {
                val key = part.substring(0, idx).trim()
                val value = part.substring(idx + 1).trim()
                if (key.startsWith("xf_")) map[key] = value
            }
        }
        if (map.isNotEmpty()) graph.setForumCookies(map)
    }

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
                extractForumCookies()
                onOAuthUri(uri)
            }
            return true
        }
        return false
    }

    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            settings.setSupportMultipleWindows(false)
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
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
                    errorState.value = null
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    extractForumCookies(url)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (handleOAuth(request?.url?.toString())) return
                    if (request?.isForMainFrame == true && !done.get()) {
                        errorState.value = error?.description?.toString()?.ifBlank { null }
                            ?: "Không tải được trang đăng nhập."
                    }
                }
            }
        }
    }

    LaunchedEffect(url) {
        errorState.value = null
        webView.loadUrl(url)
    }

    DisposableEffect(Unit) {
        onDispose { webView.destroy() }
    }

    BackHandler {
        if (webView.canGoBack()) webView.goBack() else onClose()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tv.pageBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(tv.headerBg)
                .height(44.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Đăng nhập voz.vn",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                "Đóng",
                color = Color.White,
                fontSize = 14.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onClose() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        errorState.value?.let { message ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tv.dangerBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    message,
                    color = tv.dangerText,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "Thử lại",
                    color = tv.link,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable {
                            errorState.value = null
                            webView.loadUrl(url)
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxWidth().weight(1f)
        )
    }
}
