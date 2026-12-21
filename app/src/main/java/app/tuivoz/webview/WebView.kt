/** Shared in-app WebView screen: toolbar, error retry, back handling, common settings. */
package app.tuivoz.webview

import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.tuivoz.ui.components.LocalTopChromeInset
import app.tuivoz.ui.components.tvColors

private fun originOf(raw: String): String {
    val uri = Uri.parse(raw.trim())
    val scheme = uri.scheme?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return raw.trimEnd('/')
    val host = uri.host ?: return raw.trimEnd('/')
    val port = if (uri.port > 0) ":${uri.port}" else ""
    return "$scheme://$host$port"
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BaseWebViewScreen(
    url: String,
    title: String,
    onClose: () -> Unit,
    profileBaseUrl: String? = null,
    profileAccountId: Long? = null,
    profileGuest: Boolean = false,
    createClient: (onError: (String?) -> Unit) -> WebViewClient
) {
    val tv = tvColors()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val screenActive by rememberUpdatedState(app.tuivoz.ui.components.LocalScreenActive.current)
    val errorState = remember { mutableStateOf<String?>(null) }
    val profileOrigin = remember(profileBaseUrl, url) {
        originOf(profileBaseUrl?.takeIf { it.isNotBlank() } ?: url)
    }

    val webView = remember(profileOrigin, profileAccountId, profileGuest) {
        WebProfiles.prepare(profileOrigin, profileAccountId, profileGuest)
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
            webViewClient = createClient { message -> errorState.value = message }
        }
    }

    LaunchedEffect(url, webView) {
        errorState.value = null
        webView.loadUrl(url)
    }

    DisposableEffect(webView, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    webView.onPause()
                    webView.stopLoading()
                }
                Lifecycle.Event.ON_RESUME -> if (screenActive) webView.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(screenActive, webView) {
        if (screenActive && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            webView.onResume()
        } else {
            webView.onPause()
            webView.stopLoading()
        }
    }

    DisposableEffect(webView) {
        onDispose {
            webView.onPause()
            webView.stopLoading()
            WebProfiles.onSessionClosed(webView, profileOrigin)
            webView.webChromeClient = WebChromeClient()
            webView.webViewClient = WebViewClient()
            webView.loadUrl("about:blank")
            webView.clearHistory()
            webView.removeAllViews()
            (webView.parent as? ViewGroup)?.removeView(webView)
            val _ = runCatching { webView.clearFormData() }
            val _ = runCatching { webView.clearCache(true) }
            webView.destroy()
        }
    }

    BackHandler {
        if (webView.canGoBack()) webView.goBack() else onClose()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tv.pageBg)
            .statusBarsPadding()
            .padding(top = LocalTopChromeInset.current)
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
                title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
