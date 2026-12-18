/** OAuth PKCE login screen. */
package app.tuivoz.feature

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.core.normalizeTuiVozBaseUrl
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(
    error: String?,
    onGuest: () -> Unit
) {
    val tv = tvColors()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val graph = TuiVozApp.graph
    var baseUrl by remember { mutableStateOf(graph.prefs.baseUrl) }
    var busy by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(tv.pageBg)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(40.dp))
        Text("VOZ", color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
        Text("TuiVoz", color = tv.navActive, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(20.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(tv.contentBg, RoundedCornerShape(4.dp))
                .padding(16.dp)
        ) {
            Text("Đăng nhập", color = tv.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Text(
                "Ứng dụng chỉ kết nối tới máy chủ TuiVoz. Đăng nhập bằng OAuth2 + PKCE qua voz.vn.",
                color = tv.dimmed,
                fontSize = 13.sp
            )
            Spacer(Modifier.height(14.dp))
            Text("Máy chủ API (TuiVoz Vercel)", color = tv.text, fontSize = 13.sp)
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
                Text(shownError, color = tv.dangerText, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
            }
            TvButton(
                text = if (busy) "Đang mở trình duyệt…" else "Đăng nhập với voz.vn",
                onClick = {
                    val clean = normalizeTuiVozBaseUrl(baseUrl)
                    if (clean == null) {
                        localError = "Link TuiVoz không hợp lệ. Ví dụ: https://tuivoz.vercel.app"
                        return@TvButton
                    }
                    if (clean != graph.prefs.baseUrl) {
                        graph.prefs.baseUrl = clean
                        graph.catalogs.invalidate()
                    }
                    baseUrl = clean
                    scope.launch {
                        busy = true
                        localError = null
                        try {
                            val url = graph.auth.startLogin()
                            if (url.isBlank()) throw IllegalStateException("Máy chủ không trả về URL đăng nhập.")
                            try {
                                val intent = CustomTabsIntent.Builder()
                                    .setToolbarColor(android.graphics.Color.parseColor("#363D45"))
                                    .setShowTitle(true)
                                    .build()
                                intent.launchUrl(context, Uri.parse(url))
                            } catch (_: Exception) {
                                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        } catch (e: Exception) {
                            localError = e.message ?: "Không bắt đầu được đăng nhập."
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            TvButton(
                text = "Tiếp tục với tư cách khách",
                onClick = onGuest,
                primary = false,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Sau khi bấm Authorize, trình duyệt sẽ quay lại ứng dụng qua vozma26://oauth.",
            color = tv.chromeDimmed,
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )
    }
}
