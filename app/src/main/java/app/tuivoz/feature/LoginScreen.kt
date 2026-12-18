/** OAuth PKCE login screen matching TuiVoz web login page. */
package app.tuivoz.feature

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.R
import app.tuivoz.TuiVozApp
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.openUrl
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
    addingAccount: Boolean = false,
    currentUsername: String? = null,
    onGuest: () -> Unit,
    onOAuthUri: (Uri) -> Unit,
    onLoginSuccess: () -> Unit = {},
    onClearError: () -> Unit = {}
) {
    val tv = tvColors()
    val context = LocalContext.current
    val graph = TuiVozApp.graph
    var busy by remember { mutableStateOf(false) }
    var manualBusy by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    var authUrl by remember { mutableStateOf<String?>(null) }
    var manualOpen by remember { mutableStateOf(false) }
    var manualCode by remember { mutableStateOf("") }
    var challengeHint by remember { mutableStateOf(graph.auth.oauthChallenge()) }
    val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

    BackHandler { onGuest() }

    DisposableEffect(Unit) {
        onDispose { scope.cancel() }
    }

    fun clearErrors() {
        localError = null
        graph.appState.clearError()
        onClearError()
    }

    fun startLogin() {
        if (busy) return
        busy = true
        clearErrors()
        scope.launch {
            try {
                val url = graph.auth.startLogin()
                if (url.isBlank()) throw IllegalStateException("Máy chủ không trả về URL đăng nhập.")
                challengeHint = graph.auth.oauthChallenge()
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

    fun startManualAuthorize() {
        if (manualBusy) return
        manualBusy = true
        clearErrors()
        scope.launch {
            try {
                val url = graph.auth.startLogin()
                if (url.isBlank()) throw IllegalStateException("Máy chủ không trả về URL đăng nhập.")
                challengeHint = graph.auth.oauthChallenge()
                openUrl(context, url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                localError = e.message ?: "Không bắt đầu được đăng nhập."
            } finally {
                manualBusy = false
            }
        }
    }

    fun extractCode(raw: String): String? {
        val text = raw.trim()
        if (text.isBlank()) return null
        val match = Regex("[?&]code=([^&\\s]+)").find(text)
        return if (match != null) Uri.decode(match.groupValues[1]) else text
    }

    fun exchangeManual() {
        if (manualBusy) return
        val code = extractCode(manualCode)
        if (code.isNullOrBlank()) {
            localError = "Chưa có code"
            return
        }
        manualBusy = true
        clearErrors()
        scope.launch {
            try {
                val err = graph.auth.completeLogin(code, "")
                if (err == null) {
                    manualCode = ""
                    onLoginSuccess()
                } else {
                    localError = err
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                localError = e.message ?: "Đăng nhập thất bại."
            } finally {
                manualBusy = false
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

    val baseUrl = graph.prefs.baseUrl.trimEnd('/')
    val bold = SpanStyle(fontWeight = FontWeight.Bold)
    val linkStyle = SpanStyle(color = tv.link)
    val codeStyle = SpanStyle(fontFamily = FontFamily.Monospace)
    val shownError = localError ?: error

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
                modifier = Modifier
                    .width(51.dp)
                    .height(26.dp)
                    .clickable { onGuest() }
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 40.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Diễn đàn",
                    color = tv.navFg,
                    fontSize = 14.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.clickable { onGuest() }
                )
                Text(" › ", color = tv.chromeDimmed, fontSize = 14.sp, lineHeight = 15.sp)
                Text("Đăng nhập", color = tv.navFg, fontSize = 14.sp, lineHeight = 15.sp)
            }
            Block(title = if (addingAccount) "Thêm tài khoản voz.vn" else "Đăng nhập bằng voz.vn") {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    if (addingAccount) {
                        val username = currentUsername?.takeIf { it.isNotBlank() } ?: "tài khoản hiện tại"
                        Text(
                            buildAnnotatedString {
                                append("Bạn đang đăng nhập ")
                                withStyle(bold) { append(username) }
                                append(". Để thêm tài khoản khác:")
                            },
                            color = tv.dimmed,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        LoginStep(
                            number = 1,
                            text = buildAnnotatedString {
                                append("Mở ")
                                withStyle(linkStyle) { append("trang chủ voz.vn") }
                                append(" ")
                                withStyle(bold) { append("đăng xuất") }
                                append(" tài khoản hiện tại và ")
                                withStyle(bold) { append("đăng nhập tài khoản mới") }
                                append(" ở đó.")
                            },
                            color = tv.dimmed,
                            modifier = Modifier.clickable { openUrl(context, "$baseUrl/forum") }
                        )
                        LoginStep(
                            number = 2,
                            text = buildAnnotatedString {
                                append("Quay lại đây bấm ")
                                withStyle(bold) { append("Đăng nhập với voz.vn") }
                                append(" — voz sẽ uỷ quyền cho tài khoản mới.")
                            },
                            color = tv.dimmed
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Nếu bỏ qua bước 1, voz sẽ tự uỷ quyền lại đúng tài khoản cũ.",
                            color = tv.dimmed,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                        Spacer(Modifier.height(12.dp))
                    } else {
                        LoginStep(
                            number = 1,
                            text = buildAnnotatedString {
                                append("Bấm ")
                                withStyle(bold) { append("Đăng nhập với voz.vn") }
                                append(" — trình duyệt sẽ chuyển tới trang voz.vn.")
                            },
                            color = tv.text
                        )
                        LoginStep(
                            number = 2,
                            text = buildAnnotatedString {
                                withStyle(bold) { append("Đăng nhập tài khoản voz") }
                                append(" của bạn ở trang đó (nếu chưa đăng nhập).")
                            },
                            color = tv.text
                        )
                        LoginStep(
                            number = 3,
                            text = buildAnnotatedString {
                                append("Sau khi đăng nhập, quay lại đây bấm ")
                                withStyle(bold) { append("Đăng nhập với voz.vn") }
                                append(" thêm một lần nữa là xong.")
                            },
                            color = tv.text
                        )
                        Spacer(Modifier.height(8.dp))
                    }

                    TvButton(
                        text = when {
                            busy -> "Đang mở đăng nhập…"
                            addingAccount -> "Đăng nhập thêm tài khoản"
                            else -> "Đăng nhập với voz.vn"
                        },
                        onClick = { startLogin() },
                        enabled = !busy
                    )
                    Spacer(Modifier.height(12.dp))

                    if (!shownError.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                                .background(tv.dangerBg, RoundedCornerShape(4.dp))
                                .border(1.dp, tv.dangerBorder, RoundedCornerShape(4.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(shownError, color = tv.dangerText, fontSize = 14.sp, lineHeight = 21.sp)
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { manualOpen = !manualOpen }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            if (manualOpen) "▾ " else "▸ ",
                            color = tv.text,
                            fontSize = 16.sp,
                            lineHeight = 24.sp
                        )
                        Text(
                            "Cách cũ (copy mã — nếu luồng tự động không chạy)",
                            color = tv.text,
                            fontSize = 16.sp,
                            lineHeight = 24.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (manualOpen) {
                        Spacer(Modifier.height(6.dp))
                        LoginStep(
                            number = 1,
                            text = buildAnnotatedString {
                                append("Cài userscript ")
                                withStyle(linkStyle) { append("voz-oauth-helper.user.js") }
                                append(" (Tampermonkey / Violentmonkey).")
                            },
                            color = tv.text,
                            modifier = Modifier.clickable {
                                openUrl(context, "$baseUrl/userscript/voz-oauth-helper.user.js")
                            }
                        )
                        LoginStep(
                            number = 2,
                            text = buildAnnotatedString {
                                append("Bấm ")
                                withStyle(bold) { append("Lấy mã uỷ quyền") }
                                append(" — cửa sổ voz.vn mở ra, bấm ")
                                withStyle(bold) { append("Authorize") }
                                append(".")
                            },
                            color = tv.text
                        )
                        LoginStep(
                            number = 3,
                            text = buildAnnotatedString {
                                append("Userscript bắt mã và hiện nút ")
                                withStyle(bold) { append("Copy code") }
                                append(".\n")
                                withStyle(bold) { append("Lưu ý:") }
                                append(" Trình duyệt Firefox có thể sẽ không hiển thị được nút Copy code phải tự copy đường link ")
                                withStyle(codeStyle) { append("vozma26://oauth...") }
                            },
                            color = tv.text
                        )
                        LoginStep(
                            number = 4,
                            text = buildAnnotatedString {
                                append("Dán mã vào ô dưới rồi bấm ")
                                withStyle(bold) { append("Đăng nhập") }
                                append(".")
                            },
                            color = tv.text
                        )
                        Spacer(Modifier.height(8.dp))
                        TvButton(
                            text = "Lấy mã uỷ quyền",
                            onClick = { startManualAuthorize() },
                            primary = false,
                            enabled = !manualBusy
                        )
                        Spacer(Modifier.height(12.dp))
                        Column(Modifier.fillMaxWidth()) {
                            Text(
                                "Mã uỷ quyền (code)",
                                color = tv.text,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                            TvTextField(
                                value = manualCode,
                                onValueChange = {
                                    manualCode = it
                                    localError = null
                                },
                                placeholder = "Dán code hoặc cả URL vozma26://oauth?code=...",
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = false,
                                minHeight = 74.dp,
                                monospace = true
                            )
                            if (challengeHint.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "PKCE challenge: ${challengeHint.take(24)}…",
                                    color = tv.dimmed,
                                    fontSize = 12.sp,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        TvButton(
                            text = if (manualBusy) "Đang đổi token…" else "Đăng nhập",
                            onClick = { exchangeManual() },
                            primary = false,
                            enabled = !manualBusy
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LoginStep(
    number: Int,
    text: AnnotatedString,
    color: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            "$number.",
            color = color,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            modifier = Modifier.width(20.dp)
        )
        Text(
            text,
            color = color,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            modifier = Modifier.weight(1f)
        )
    }
}
