/** Direct messages list, conversation detail, compose/edit. */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.core.Attachment
import app.tuivoz.core.Conversation
import app.tuivoz.core.ConversationMessage
import app.tuivoz.core.Fmt
import app.tuivoz.core.Pagination
import app.tuivoz.core.obj
import app.tuivoz.core.objList
import app.tuivoz.data.conversationIdFrom
import app.tuivoz.data.findUserByName
import app.tuivoz.files.SaveDeviceFileResult
import app.tuivoz.files.rememberSaveAttachment
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.ui.components.Avatar
import app.tuivoz.ui.components.BbCodeView
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.DividerLine
import app.tuivoz.ui.components.EmptyBox
import app.tuivoz.ui.components.ErrorBox
import app.tuivoz.ui.components.LoadingBox
import app.tuivoz.ui.components.PaginationBar
import app.tuivoz.ui.components.RichEditor
import app.tuivoz.ui.components.TvHeaderButton
import app.tuivoz.ui.components.TvImage
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.UserBadges
import app.tuivoz.ui.components.openUrl
import app.tuivoz.ui.components.rememberRestorableListState
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun DmListScreen(onOpenConversation: (Long) -> Unit, onOpenUser: (Long) -> Unit) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val context = LocalContext.current.applicationContext
    val graph = TuiVozApp.graph
    val scope = rememberCoroutineScope()
    var conversations by remember { mutableStateOf<List<Conversation>>(emptyList()) }
    var pagination by remember { mutableStateOf(Pagination(1, 1, 0, 20)) }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var showNew by remember { mutableStateOf(false) }
    var toUser by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(page, reload) {
        loading = true
        error = null
        try {
            val res = graph.api.conversations(page)
            conversations = res.objList("conversations").mapNotNull { Conversation.from(it) }
            pagination = Pagination.from(res.obj("pagination"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Không tải được hộp thư."
        } finally {
            loading = false
        }
    }

    val listState = rememberRestorableListState(
        ready = !loading && conversations.isNotEmpty(),
        resetKey = "dms-$page"
    )
    ScreenReadyWhen(!loading || error != null)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = PaddingValues(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (loading && conversations.isEmpty()) item { LoadingBox() }
        if (error != null) item { ErrorBox(error.orEmpty()) { reload++ } }
        item {
            Block(
                title = "Hộp thư",
                extra = "${Fmt.num(pagination.total)} hội thoại",
                headerAction = { TvHeaderButton("+ Tin nhắn mới", onClick = { showNew = true }) }
            ) {
                Column {
                    if (conversations.isEmpty() && !loading) EmptyBox("Chưa có cuộc trò chuyện nào.")
                    conversations.forEachIndexed { index, conv ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (conv.isUnread) tv.unreadBg else tv.contentBg)
                                .clickable { onOpenConversation(conv.conversationId) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Avatar(
                                user = conv.starter,
                                size = 40.dp,
                                onClick = if (conv.userId > 0) ({ onOpenUser(conv.userId) }) else null
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    conv.title.ifBlank { "(Không tiêu đề)" },
                                    color = tv.link,
                                    fontSize = (15 * uiScale).sp,
                                    fontWeight = if (conv.isUnread) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${conv.otherNames} · ${Fmt.timeAgo(conv.lastMessageDate)} · ${Fmt.num(conv.replyCount)} trả lời",
                                    color = tv.dimmed,
                                    fontSize = (12 * uiScale).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (index != conversations.lastIndex) DividerLine()
                    }
                }
            }
        }
        item { PaginationBar(pagination, onPage = { page = it }) }
    }

    if (showNew) {
        AlertDialog(
            onDismissRequest = { showNew = false },
            title = { Text("Tin nhắn mới") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    TvTextField(
                        value = toUser,
                        onValueChange = { toUser = it },
                        label = "Tên thành viên",
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    TvTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = "Tiêu đề",
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    TvTextField(
                        value = message,
                        onValueChange = { message = it },
                        label = "Nội dung",
                        modifier = Modifier.fillMaxWidth(),
                        minHeight = 110.dp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (toUser.isBlank() || title.isBlank() || message.isBlank()) {
                        toast(context, "Nhập đủ tên thành viên, tiêu đề và nội dung.")
                        return@TextButton
                    }
                    scope.launch {
                        busy = true
                        try {
                            val user = graph.api.findUserByName(toUser)
                            val res = graph.api.createConversation(listOf(user.userId), title.trim(), message)
                            val convId = conversationIdFrom(res)
                            showNew = false
                            toUser = ""
                            title = ""
                            message = ""
                            if (convId != null && convId > 0L) onOpenConversation(convId) else reload++
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            toast(context, e.message ?: "Không gửi được tin nhắn.")
                        } finally {
                            busy = false
                        }
                    }
                }, enabled = !busy) { Text("Gửi") }
            },
            dismissButton = { TextButton(onClick = { showNew = false }) { Text("Huỷ") } }
        )
    }
}

@Composable
fun ConversationScreen(
    conversationId: Long,
    onBack: () -> Unit,
    onOpenUser: (Long) -> Unit
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val context = LocalContext.current.applicationContext
    val graph = TuiVozApp.graph
    val scope = rememberCoroutineScope()
    val settings by graph.settings.settings.collectAsState()
    var conv by remember { mutableStateOf<Conversation?>(null) }
    var messages by remember { mutableStateOf<List<ConversationMessage>>(emptyList()) }
    var pagination by remember { mutableStateOf(Pagination(1, 1, 0, 20)) }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var replyText by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var showLeave by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ConversationMessage?>(null) }
    var editText by remember { mutableStateOf("") }

    LaunchedEffect(conversationId, page, reload) {
        loading = true
        error = null
        try {
            val res = graph.api.conversation(conversationId, page)
            val c = Conversation.from(res.obj("conversation"))
            conv = c
            messages = res.objList("messages").mapNotNull { ConversationMessage.from(it) }
            pagination = Pagination.from(res.obj("pagination"))
            if (c != null && c.isUnread && c.lastMessageDate > 0) {
                try {
                    graph.api.markConversationRead(conversationId, c.lastMessageDate)
                    graph.appState.refreshUnread()
                } catch (_: Exception) { }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Không tải được hội thoại."
        } finally {
            loading = false
        }
    }

    val listState = rememberRestorableListState(
        ready = !loading && messages.isNotEmpty(),
        resetKey = "conv-$conversationId-$page"
    )
    ScreenReadyWhen(!loading || error != null)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = PaddingValues(bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (loading && messages.isEmpty()) item { LoadingBox() }
        if (error != null) item { ErrorBox(error.orEmpty()) { reload++ } }
        val c = conv
        if (c != null) {
            item {
                Block(
                    title = c.title.ifBlank { "(Không tiêu đề)" },
                    extra = "${Fmt.num(c.replyCount, settings.fullNumbers != "off")} trả lời",
                    headerAction = { TvHeaderButton("Rời hội thoại", onClick = { showLeave = true }, danger = true) }
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text("Thành viên: ${c.otherNames}", color = tv.dimmed, fontSize = (13 * uiScale).sp)
                        if (pagination.lastPage > 1) PaginationBar(pagination, onPage = { page = it })
                    }
                }
            }
            items(messages) { msg ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tv.contentBg, RoundedCornerShape(4.dp))
                        .padding(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(
                            user = msg.user,
                            size = 36.dp,
                            onClick = if (msg.userId > 0) ({ onOpenUser(msg.userId) }) else null
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                msg.username,
                                color = tv.link,
                                fontSize = (14 * uiScale).sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable(enabled = msg.userId > 0) { onOpenUser(msg.userId) }
                            )
                            if (!msg.user?.userTitle.isNullOrBlank()) {
                                Text(
                                    msg.user?.userTitle.orEmpty(),
                                    color = tv.text,
                                    fontSize = (12 * uiScale).sp
                                )
                            }
                            if (!msg.user?.banners.isNullOrEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                UserBadges(msg.user)
                            }
                            Text(
                                buildString {
                                    append(Fmt.timeAgo(msg.messageDate))
                                    if (msg.lastEditDate > 0) append(" · Đã sửa ${Fmt.timeAgo(msg.lastEditDate)}")
                                },
                                color = tv.dimmed,
                                fontSize = (11 * uiScale).sp
                            )
                        }
                        if (msg.canEdit) {
                            Text(
                                "Sửa",
                                color = tv.link,
                                fontSize = (12 * uiScale).sp,
                                modifier = Modifier.clickable {
                                    editing = msg
                                    editText = msg.message
                                }.padding(4.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    BbCodeView(html = msg.messageParsed, bbcode = msg.message)
                    if (msg.attachments.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        msg.attachments.forEach { att ->
                            AttachmentRow(att)
                        }
                    }
                }
            }
            item {
                if (pagination.lastPage > 1) Block { PaginationBar(pagination, onPage = { page = it }) }
            }
            item {
                Block(title = "Trả lời") {
                    if (c.canReply) {
                        Column(Modifier.padding(10.dp)) {
                            RichEditor(
                                value = replyText,
                                onValueChange = { replyText = it },
                                placeholder = "Nội dung tin nhắn…",
                                onSubmit = {
                                    if (replyText.isNotBlank() && !sending) {
                                        scope.launch {
                                            sending = true
                                            try {
                                                graph.api.replyConversation(conversationId, replyText)
                                                replyText = ""
                                                reload++
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                toast(context, e.message ?: "Gửi tin nhắn thất bại.")
                                            } finally {
                                                sending = false
                                            }
                                        }
                                    }
                                },
                                submitLabel = "Gửi",
                                sending = sending,
                                minLines = 4,
                                showAttach = false
                            )
                        }
                    } else {
                        EmptyBox("Bạn không thể trả lời hội thoại này.")
                    }
                }
            }
        }
    }

    if (showLeave) {
        AlertDialog(
            onDismissRequest = { showLeave = false },
            title = { Text("Rời hội thoại") },
            text = { Text("Rời hội thoại là thao tác vĩnh viễn. Tiếp tục?", color = tv.text) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            graph.api.leaveConversation(conversationId)
                            showLeave = false
                            toast(context, "Đã rời hội thoại.")
                            onBack()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) { toast(context, e.message ?: "Không rời được hội thoại.") }
                    }
                }) { Text("Rời", color = tv.dangerText) }
            },
            dismissButton = { TextButton(onClick = { showLeave = false }) { Text("Huỷ") } }
        )
    }

    if (editing != null) {
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Sửa tin nhắn") },
            text = {
                TvTextField(
                    value = editText,
                    onValueChange = { editText = it },
                    modifier = Modifier.fillMaxWidth(),
                    minHeight = 120.dp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = editing ?: return@TextButton
                    scope.launch {
                        try {
                            graph.api.editConversationMessage(target.messageId, editText)
                            editing = null
                            reload++
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) { toast(context, e.message ?: "Sửa tin nhắn thất bại.") }
                    }
                }) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Huỷ") } }
        )
    }
}

@Composable
private fun AttachmentRow(att: Attachment) {
    val tv = tvColors()
    val context = LocalContext.current.applicationContext
    val apiBase = TuiVozApp.graph.api.baseUrl
    val url = Fmt.attachmentViewUrl(apiBase, att, inline = att.isImage)
    val saveAttachment = rememberSaveAttachment { result ->
        when (result) {
            is SaveDeviceFileResult.Loading -> toast(context, "Đang tải tệp…")
            is SaveDeviceFileResult.Success -> toast(context, "Đã lưu ${result.name}")
            is SaveDeviceFileResult.Error -> toast(context, result.message)
            SaveDeviceFileResult.Cancelled -> Unit
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .background(tv.surfaceCode, RoundedCornerShape(3.dp))
            .clickable { if (att.isImage) openUrl(context, url) else saveAttachment(att) }
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (att.isImage) {
            TvImage(
                url = att.thumbnailUrl.takeIf { it.isNotBlank() }?.let { Fmt.avatarUrl(it) } ?: url,
                contentDescription = att.filename,
                modifier = Modifier.width(56.dp).height(56.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            att.filename.ifBlank { "attachment-${att.attachmentId}" },
            color = tv.text,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f)
        )
        Text(
            buildString {
                when {
                    att.fileSize > 0 -> append(Fmt.fileSize(att.fileSize))
                }
                if (!att.isImage) {
                    if (isNotEmpty()) append(" · ")
                    append("Tải xuống")
                }
            },
            color = tv.dimmed,
            fontSize = 11.sp
        )
    }
}
