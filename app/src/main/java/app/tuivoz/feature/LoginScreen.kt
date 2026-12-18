/** OAuth PKCE login screen. */
package app.tuivoz.feature

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.R
import app.tuivoz.TuiVozApp
import app.tuivoz.core.normalizeTuiVozBaseUrl
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(
    error: String?,
    onGuest: () -> Unit,
    onOAuthUri: (Uri) -> Unit
) {
    val tv = tvColors()
    val graph = TuiVozApp.graph
    var baseUrl by remember { mutableStateOf(graph.prefs.baseUrl) }
    var busy by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var authUrl by remember { mutableStateOf<String?>(null) }
    val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

    BackHandler { onGuest() }

    DisposableEffect(Unit) {
        onDispose { scope.cancel() }
    }

    fun startLogin() {
        if (busy) return
        busy = true
        localError = null
        graph.appState.clearError()
        scope.launch {
            try {
                val url = graph.auth.startLogin()
                if (url.isBlank()) throw IllegalStateException("Máy chủ không trả về URL đăng nhập.")
                authUrl = url
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                localError = e.message ?: "Không bắt đầu được đăng nhập."
            } finally {
                busy = false
            }
        }
    }

    val currentAuthUrl = authUrl
    if (currentAuthUrl != null) {
        OAuthWebViewScreen(
            url = currentAuthUrl,
            baseUrl = graph.prefs.baseUrl.trimEnd('/'),
            onOAuthUri = { uri ->
                authUrl = null
                onOAuthUri(uri)
            },
            onClose = { authUrl = null }
        )
        return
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
            Image(
                painter = painterResource(R.drawable.voz_lockup),
                contentDescription = "VOZ",
                contentScale = ContentScale.Fit,
                modifier = Modifier.width(51.dp).height(26.dp)
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 14.dp, bottom = 40.dp)
        ) {
            Block(title = "Đăng nhập bằng voz.vn") {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(
                        "Ứng dụng chỉ kết nối tới máy chủ TuiVoz. Đăng nhập bằng OAuth2 + PKCE qua voz.vn.",
                        color = tv.dimmed,
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Máy chủ API (TuiVoz Vercel)", color = tv.text, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                    TvTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(Modifier.height(14.dp))
                    val shownError = localError ?: error
                    if (!shownError.isNullOrBlank()) {
                        Text(
                            shownError,
                            color = tv.dangerText,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    TvButton(
                        text = if (busy) "Đang mở đăng nhập…" else "Đăng nhập với voz.vn",
                        onClick = {
                            val clean = normalizeTuiVozBaseUrl(baseUrl)
                            if (clean == null) {
                                localError = "Link TuiVoz không hợp lệ."
                                return@TvButton
                            }
                            if (clean != graph.prefs.baseUrl) {
                                graph.prefs.baseUrl = clean
                                graph.catalogs.invalidate()
                            }
                            baseUrl = clean
                            startLogin()
                        },
                        enabled = !busy
                    )
                    Spacer(Modifier.height(8.dp))
                    TvButton(
                        text = "Tiếp tục với tư cách khách",
                        onClick = onGuest,
                        primary = false
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "Sau khi bấm Authorize, ứng dụng sẽ tự nhận mã đăng nhập qua vozma26://oauth.",
                color = tv.chromeDimmed,
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
            )
        }
    }
}
