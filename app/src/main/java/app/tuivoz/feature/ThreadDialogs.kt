/** Dialogs used by the thread detail screen. */
package app.tuivoz.feature

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.core.Fmt
import app.tuivoz.core.Reaction
import app.tuivoz.core.ReactionUser
import app.tuivoz.core.Thread
import app.tuivoz.core.User
import app.tuivoz.core.long
import app.tuivoz.core.str
import app.tuivoz.ui.components.Avatar
import app.tuivoz.ui.components.LoadingBox
import app.tuivoz.ui.components.TvImage
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.tvColors
import org.json.JSONObject

@Composable
fun ReportPostDialog(onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Báo cáo bài viết") },
        text = {
            TvTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "Lý do báo cáo…"
            )
        },
        confirmButton = { TextButton(onClick = { onSend(text) }) { Text("Gửi báo cáo") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } }
    )
}

@Composable
fun WarnPostDialog(warnings: List<JSONObject>, onDismiss: () -> Unit, onWarn: (Long) -> Unit) {
    val tv = tvColors()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cảnh cáo bài viết") },
        text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                warnings.forEach { w ->
                    Text(
                        text = w.str("title").ifBlank { "Cảnh cáo #${w.long("warning_definition_id")}" },
                        color = tv.text,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onWarn(w.long("warning_definition_id")) }
                            .padding(vertical = 8.dp)
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } }
    )
}

@Composable
fun ReactorsDialog(users: List<ReactionUser>, reactions: List<Reaction>, loading: Boolean, onDismiss: () -> Unit) {
    val tv = tvColors()
    val byId = remember(reactions) { reactions.associateBy { it.reactionId } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Người đã bày tỏ cảm xúc") },
        text = {
            if (loading) {
                LoadingBox()
            } else if (users.isEmpty()) {
                Text("Chưa có ai bày tỏ cảm xúc.", color = tv.dimmed)
            } else {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    users.forEach { u ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Avatar(
                                user = User(
                                    u.userId,
                                    u.username,
                                    if (u.avatarUrl.isNotBlank()) mapOf("s" to u.avatarUrl) else emptyMap(),
                                    "", 0, 0, 0, false, true, false, ""
                                ),
                                size = 28.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(u.username, color = tv.link, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            val reaction = byId[u.reactionId]
                            if (reaction != null && reaction.imageUrl.isNotBlank()) {
                                TvImage(
                                    url = Fmt.avatarUrl(reaction.imageUrl),
                                    contentDescription = reaction.title.ifBlank { u.reactionTitle },
                                    modifier = Modifier.size(18.dp),
                                    contentScale = ContentScale.Fit
                                )
                            } else if (u.reactionTitle.isNotBlank()) {
                                Text(u.reactionTitle, color = tv.dimmed, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } }
    )
}

@Composable
fun ThreadMenuDialog(
    thread: Thread,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onOpenForum: (Long, String) -> Unit
) {
    val tv = tvColors()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tuỳ chọn chủ đề") },
        text = {
            Column {
                Text("Sửa tiêu đề / trạng thái", color = tv.link, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable { onEdit() }.padding(vertical = 8.dp))
                Text("Di chuyển chủ đề", color = tv.link, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable { onMove() }.padding(vertical = 8.dp))
                Text("Xoá chủ đề", color = tv.dangerText, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable { onDelete() }.padding(vertical = 8.dp))
                if (thread.nodeId > 0L) {
                    Text("Mở diễn đàn", color = tv.link, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().clickable { onOpenForum(thread.nodeId, thread.forumTitle) }.padding(vertical = 8.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } }
    )
}

@Composable
fun EditThreadDialog(
    thread: Thread,
    onDismiss: () -> Unit,
    onSave: (String, Boolean, Boolean) -> Unit
) {
    val tv = tvColors()
    var title by remember(thread.threadId) { mutableStateOf(thread.title) }
    var open by remember(thread.threadId) { mutableStateOf(thread.discussionOpen) }
    var sticky by remember(thread.threadId) { mutableStateOf(thread.sticky) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sửa chủ đề") },
        text = {
            Column {
                TvTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = "Tiêu đề",
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Mở thảo luận", color = tv.text, modifier = Modifier.weight(1f))
                    Switch(checked = open, onCheckedChange = { open = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Ghim chủ đề", color = tv.text, modifier = Modifier.weight(1f))
                    Switch(checked = sticky, onCheckedChange = { sticky = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(title, open, sticky) }) { Text("Lưu") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } }
    )
}

@Composable
fun MoveThreadDialog(onDismiss: () -> Unit, onMove: (Long, Boolean) -> Unit) {
    val tv = tvColors()
    var nodeId by remember { mutableStateOf("") }
    var alert by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Di chuyển chủ đề") },
        text = {
            Column {
                TvTextField(
                    value = nodeId,
                    onValueChange = { nodeId = it.filter { ch -> ch.isDigit() }; error = null },
                    label = "Node ID đích",
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = alert, onCheckedChange = { alert = it })
                    Text("Thông báo cho chủ chủ đề", color = tv.text, fontSize = 13.sp)
                }
                if (error != null) Text(error.orEmpty(), color = tv.dangerText, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val target = nodeId.toLongOrNull()
                if (target == null) {
                    error = "Node ID không hợp lệ."
                    return@TextButton
                }
                onMove(target, alert)
            }) { Text("Di chuyển") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } }
    )
}

@Composable
fun DeleteThreadDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val tv = tvColors()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Xoá chủ đề") },
        text = { Text("Bạn có chắc muốn xoá chủ đề này?", color = tv.text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Xoá", color = tv.dangerText) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } }
    )
}

@Composable
fun DeletePostDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val tv = tvColors()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Xoá bài viết") },
        text = { Text("Bạn có chắc muốn xoá bài viết này?", color = tv.text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Xoá", color = tv.dangerText) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } }
    )
}
