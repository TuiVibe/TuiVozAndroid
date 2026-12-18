/** First-run screen asking for the TuiVoz API host. */
package app.tuivoz.feature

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.R
import app.tuivoz.core.normalizeTuiVozBaseUrl
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.tvColors

@Composable
fun BaseUrlSetupScreen(onSave: (String) -> Unit) {
    val tv = tvColors()
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val normalized = remember(input) { normalizeTuiVozBaseUrl(input) }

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
            Block(title = "Thiết lập TuiVoz") {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(
                        "Nhập link TuiVoz của bạn. Có thể dán domain hoặc link đầy đủ; app sẽ tự lấy domain gốc.",
                        color = tv.dimmed,
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    TvTextField(
                        value = input,
                        onValueChange = {
                            input = it
                            error = null
                        },
                        label = "Link TuiVoz",
                        placeholder = "https://tuivoz.vercel.app",
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    if (normalized != null) {
                        Spacer(Modifier.height(6.dp))
                        Text("Sẽ dùng: $normalized", color = tv.successText, fontSize = 12.sp)
                    }
                    if (error != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(error.orEmpty(), color = tv.dangerText, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(14.dp))
                    TvButton(
                        text = "Lưu và tiếp tục",
                        onClick = {
                            val clean = normalizeTuiVozBaseUrl(input)
                            if (clean == null) {
                                error = "Link TuiVoz không hợp lệ. Ví dụ: https://tuivoz.vercel.app"
                            } else {
                                error = null
                                onSave(clean)
                            }
                        },
                        enabled = input.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "Bạn có thể đổi link sau trong Cài đặt → Hệ thống.",
                color = tv.chromeDimmed,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
            )
        }
    }
}
