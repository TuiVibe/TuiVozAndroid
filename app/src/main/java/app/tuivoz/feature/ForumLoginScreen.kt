/** Proxied forum login WebView; extracts xf_* cookies for forum proxy endpoints. */
package app.tuivoz.feature

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.tuivoz.TuiVozApp
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.tvColors

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ForumLoginScreen(onBack: () -> Unit) {
    val tv = tvColors()
    val context = LocalContext.current
    val graph = TuiVozApp.graph
    val baseUrl = graph.api.baseUrl.trimEnd('/')
    val loginUrl = "$baseUrl/forum/login/"
    var cookieStatus by remember { mutableStateOf("Chưa có cookie xf_*.") }
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    val cm = CookieManager.getInstance()
                    cm.flush()
                    val raw = (cm.getCookie(baseUrl).orEmpty() + "; " + cm.getCookie(url.orEmpty()).orEmpty())
                    val map = LinkedHashMap<String, String>()
                    raw.split(";").forEach { part ->
                        val idx = part.indexOf('=')
                        if (idx > 0) {
                            val key = part.substring(0, idx).trim()
                            val value = part.substring(idx + 1).trim()
                            if (key.startsWith("xf_")) map[key] = value
                        }
                    }
                    if (map.isNotEmpty()) {
                        graph.setForumCookies(map)
                        cookieStatus = "Đã lưu ${map.size} cookie xf_*."
                    } else {
                        cookieStatus = "Chưa có cookie xf_* — hãy đăng nhập xong trên trang."
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { webView.loadUrl(loginUrl) }
    DisposableEffect(Unit) { onDispose { webView.destroy() } }

    Column(Modifier.fillMaxSize().background(tv.pageBg)) {
        Block(title = "Đăng nhập forum voz", extra = cookieStatus) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TvButton("Xong", onClick = onBack, small = true)
                TvButton("Tải lại", onClick = { webView.loadUrl(loginUrl) }, primary = false, small = true)
                Text(
                    "Dùng cookie xf_* cho keep-alive, push, beacon, SAM.",
                    color = tv.dimmed,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(4.dp)
                )
            }
        }
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxWidth().weight(1f)
        )
    }
}
