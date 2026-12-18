/** First-run screen asking for the TuiVoz API host. */
package app.tuivoz.feature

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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.core.normalizeTuiVozBaseUrl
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
            Text("Thiết lập TuiVoz", color = tv.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Text(
                "Nhập link TuiVoz của bạn. Có thể dán domain hoặc link đầy đủ; app sẽ tự lấy domain gốc.",
                color = tv.dimmed,
                fontSize = 13.sp
            )
            Spacer(Modifier.height(14.dp))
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
        Spacer(Modifier.height(16.dp))
        Text(
            "Bạn có thể đổi link sau trong Cài đặt → Hệ thống.",
            color = tv.chromeDimmed,
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )
    }
}
