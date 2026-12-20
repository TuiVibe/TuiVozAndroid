/** Create-thread and dedicated reply screens. */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.core.int
import app.tuivoz.core.obj
import app.tuivoz.core.objList
import app.tuivoz.core.str
import app.tuivoz.data.threadIdFrom
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.ChoiceChip
import app.tuivoz.ui.components.RichEditor
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun ComposeThreadScreen(
    nodeId: Long,
    nodeTitle: String,
    onCreated: (Long) -> Unit,
    onBack: () -> Unit
) {
    val tv = tvColors()
    val context = LocalContext.current.applicationContext
    val graph = TuiVozApp.graph
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var attachmentKey by remember { mutableStateOf<String?>(null) }
    var prefixId by remember { mutableStateOf("") }
    var prefixes by remember { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    var sending by remember { mutableStateOf(false) }
    var forumTitle by remember { mutableStateOf(nodeTitle) }

    LaunchedEffect(nodeId) {
        try {
            val res = graph.api.forum(nodeId)
            val forum = res.obj("forum") ?: res
            forumTitle = forum.str("title").ifBlank { nodeTitle }
            prefixes = forum.objList("prefixes").mapNotNull { p ->
                val id = p.int("prefix_id")
                if (id > 0) id to p.str("title") else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { }
    }

    ScreenReadyWhen(true)

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = PaddingValues(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Block(title = "Tạo chủ đề mới", extra = forumTitle.ifBlank { "Diễn đàn #$nodeId" }) {
                Column(Modifier.padding(12.dp)) {
                    TvTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = "Tiêu đề chủ đề",
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (prefixes.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Prefix (tuỳ chọn)", color = tv.dimmed, fontSize = 12.sp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            prefixes.take(8).forEach { (id, label) ->
                                val active = prefixId == id.toString()
                                ChoiceChip(label, active) { prefixId = if (active) "" else id.toString() }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    RichEditor(
                        value = message,
                        onValueChange = { message = it },
                        placeholder = "Nội dung chủ đề (BBCode)…",
                        attachmentContext = mapOf("node_id" to nodeId),
                        onAttachmentKeyChange = { attachmentKey = it },
                        minLines = 8
                    )
                    Spacer(Modifier.height(10.dp))
                    TvButton(
                        text = if (sending) "Đang tạo…" else "Tạo chủ đề",
                        onClick = {
                            if (title.isBlank() || message.isBlank()) {
                                toast(context, "Nhập tiêu đề và nội dung.")
                                return@TvButton
                            }
                            scope.launch {
                                sending = true
                                try {
                                    val res = graph.api.createThread(
                                        nodeId, title.trim(), message,
                                        prefixId.toIntOrNull(), attachmentKey
                                    )
                                    val threadId = threadIdFrom(res)
                                    toast(context, "Đã tạo chủ đề.")
                                    if (threadId != null && threadId > 0L) onCreated(threadId) else onBack()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    toast(context, e.message ?: "Tạo chủ đề thất bại.")
                                } finally {
                                    sending = false
                                }
                            }
                        },
                        enabled = !sending,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
