/** Top-bar preview menus: inbox, alerts, quick search (mirrors TuiVoz web header menus). */
package app.tuivoz.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.R
import app.tuivoz.TuiVozApp
import app.tuivoz.core.Alert
import app.tuivoz.core.Conversation
import app.tuivoz.core.Fmt
import app.tuivoz.core.Reaction
import app.tuivoz.core.User
import app.tuivoz.core.obj
import app.tuivoz.core.objList
import app.tuivoz.core.str
import app.tuivoz.data.findUserByName
import app.tuivoz.data.searchIdFrom
import app.tuivoz.ui.components.Avatar
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvImage
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.tvColors
import app.tuivoz.ui.components.uiSp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

private fun nowSeconds(): Long = System.currentTimeMillis() / 1000L

private fun previewUser(user: User?, fallbackId: Long, fallbackName: String): User =
    user ?: User(fallbackId, fallbackName, emptyMap(), "", 0, 0, 0, false, true, false, "")

private fun sortedAlerts(list: List<Alert>): List<Alert> =
    list.sortedWith(
        compareBy<Alert> { if (it.isUnread) 0 else 1 }
            .thenByDescending { it.eventDate }
    )

@Composable
internal fun DmHeaderMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    loggedIn: Boolean,
    onLogin: () -> Unit,
    onOpenConversation: (Long) -> Unit,
    onOpenUser: (Long) -> Unit,
    onOpenAll: () -> Unit,
    scope: CoroutineScope
) {
    HeaderMenuShell(expanded = expanded, onDismiss = onDismiss, title = "Hộp thư") {
        DmMenuBody(
            expanded = expanded,
            loggedIn = loggedIn,
            onLogin = onLogin,
            onDismiss = onDismiss,
            onOpenConversation = onOpenConversation,
            onOpenUser = onOpenUser,
            scope = scope
        )
        MenuFooter("Xem tất cả hộp thư", onOpenAll)
    }
}

@Composable
private fun DmMenuBody(
    expanded: Boolean,
    loggedIn: Boolean,
    onLogin: () -> Unit,
    onDismiss: () -> Unit,
    onOpenConversation: (Long) -> Unit,
    onOpenUser: (Long) -> Unit,
    scope: CoroutineScope
) {
    val tv = tvColors()
    val graph = TuiVozApp.graph
    var items by remember { mutableStateOf<List<Conversation>>(emptyList()) }
    var loading by remember { mutableStateOf(loggedIn) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(expanded, loggedIn) {
        if (!expanded || !loggedIn) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        notice = null
        items = emptyList()
        var loaded = false
        try {
            val res = graph.api.conversations(1)
            items = res.objList("conversations").mapNotNull { Conversation.from(it) }.take(6)
            loaded = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Không tải được hộp thư."
        } finally {
            loading = false
        }
        if (!loaded) return@LaunchedEffect
        val visible = items
        scope.launch {
            var failed = false
            visible.filter { it.isUnread }.forEach { conv ->
                try {
                    graph.api.markConversationRead(conv.conversationId, conv.lastMessageDate)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed = true
                }
            }
            if (failed) notice = "Không đánh dấu đã xem được. Hãy mở lại menu để thử lại."
            try {
                graph.appState.refreshUnread()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    when {
        !loggedIn -> MenuLoginMessage(onLogin)
        loading -> MenuMessage("Đang tải…")
        error != null -> MenuMessage(error.orEmpty())
        items.isEmpty() -> MenuMessage("Chưa có mục nào.")
        else -> {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                items.forEachIndexed { index, item ->
                    val user = previewUser(item.starter, item.userId, item.username)
                    val avatarClick: (() -> Unit)? = if (user.userId > 0L) {
                        {
                            onDismiss()
                            onOpenUser(user.userId)
                        }
                    } else null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (item.isUnread) tv.unreadBgStrong else Color.Transparent)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Avatar(user = user, size = 36.dp, onClick = avatarClick)
                        Column(
                            Modifier
                                .weight(1f)
                                .clickable {
                                    onDismiss()
                                    onOpenConversation(item.conversationId)
                                }
                        ) {
                            Text(
                                item.title.ifBlank { "Hội thoại #${item.conversationId}" },
                                color = tv.link,
                                fontSize = uiSp(14)
                            )
                            Text(
                                "${user.username.ifBlank { item.username }.ifBlank { item.otherNames }} · ${Fmt.timeAgo(item.lastMessageDate)}",
                                color = tv.dimmed,
                                fontSize = uiSp(13)
                            )
                        }
                    }
                    if (index != items.lastIndex) MenuDivider()
                }
            }
            if (notice != null) MenuMessage(notice.orEmpty())
        }
    }
}

@Composable
internal fun AlertsHeaderMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    loggedIn: Boolean,
    onLogin: () -> Unit,
    onOpenThread: (Long, Long?) -> Unit,
    onOpenProfilePost: (Long) -> Unit,
    onOpenConversation: (Long) -> Unit,
    onOpenUser: (Long) -> Unit,
    onOpenAll: () -> Unit,
    scope: CoroutineScope
) {
    HeaderMenuShell(expanded = expanded, onDismiss = onDismiss, title = "Thông báo") {
        AlertsMenuBody(
            expanded = expanded,
            loggedIn = loggedIn,
            onLogin = onLogin,
            onDismiss = onDismiss,
            onOpenThread = onOpenThread,
            onOpenProfilePost = onOpenProfilePost,
            onOpenConversation = onOpenConversation,
            onOpenUser = onOpenUser,
            scope = scope
        )
        MenuFooter("Xem tất cả thông báo", onOpenAll)
    }
}

@Composable
private fun AlertsMenuBody(
    expanded: Boolean,
    loggedIn: Boolean,
    onLogin: () -> Unit,
    onDismiss: () -> Unit,
    onOpenThread: (Long, Long?) -> Unit,
    onOpenProfilePost: (Long) -> Unit,
    onOpenConversation: (Long) -> Unit,
    onOpenUser: (Long) -> Unit,
    scope: CoroutineScope
) {
    val tv = tvColors()
    val graph = TuiVozApp.graph
    var alerts by remember { mutableStateOf<List<Alert>>(emptyList()) }
    var reactions by remember { mutableStateOf<List<Reaction>>(emptyList()) }
    var loading by remember { mutableStateOf(loggedIn) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingId by remember { mutableStateOf<Long?>(null) }

    fun openAlert(alert: Alert) {
        if (alert.isUnread) {
            alerts = sortedAlerts(alerts.map {
                if (it.alertId == alert.alertId) it.copy(readDate = nowSeconds()) else it
            })
            scope.launch {
                try {
                    graph.api.markAlert(alert.alertId, true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                try {
                    graph.appState.refreshUnread()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
        onDismiss()
        val contentType = alert.contentType
        val contentId = alert.contentId
        val userId = alert.userId
        scope.launch {
            try {
                when (contentType) {
                    "post" -> {
                        val res = graph.api.post(contentId)
                        val post = res.obj("post") ?: res
                        val threadId = post.str("thread_id").toLongOrNull() ?: 0L
                        if (threadId > 0L) onOpenThread(threadId, contentId) else onOpenUser(userId)
                    }
                    "profile_post" -> onOpenProfilePost(contentId)
                    "profile_post_comment" -> {
                        val res = graph.api.profilePostComment(contentId)
                        val comment = res.obj("profile_post_comment") ?: res
                        val postId = comment.str("profile_post_id").toLongOrNull()
                        if (postId != null && postId > 0L) onOpenProfilePost(postId) else onOpenUser(userId)
                    }
                    "conversation_message" -> {
                        val res = graph.api.conversationMessage(contentId)
                        val msg = res.obj("message") ?: res.obj("conversation_message") ?: res
                        val convId = msg.str("conversation_id").toLongOrNull() ?: 0L
                        if (convId > 0L) onOpenConversation(convId) else onOpenUser(userId)
                    }
                    else -> if (userId > 0L) onOpenUser(userId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (userId > 0L) onOpenUser(userId)
            }
        }
    }

    fun toggleRead(alert: Alert) {
        val markRead = alert.isUnread
        pendingId = alert.alertId
        scope.launch {
            try {
                graph.api.markAlert(alert.alertId, markRead)
                val newReadDate = if (markRead) nowSeconds() else 0L
                alerts = sortedAlerts(alerts.map {
                    if (it.alertId == alert.alertId) it.copy(readDate = newReadDate) else it
                })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                pendingId = null
                try {
                    graph.appState.refreshUnread()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    LaunchedEffect(expanded, loggedIn) {
        if (!expanded || !loggedIn) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        alerts = emptyList()
        try {
            val res = graph.api.alerts(1)
            val loaded = sortedAlerts(res.objList("alerts").map { Alert.from(it) }).take(6)
            alerts = loaded
            if (loaded.any { it.action == "reaction" && it.reactionTitle.isNotBlank() }) {
                try {
                    reactions = graph.catalogs.reactions()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Không tải được thông báo."
        } finally {
            loading = false
        }
    }

    when {
        !loggedIn -> MenuLoginMessage(onLogin)
        loading -> MenuMessage("Đang tải…")
        error != null -> MenuMessage(error.orEmpty())
        alerts.isEmpty() -> MenuMessage("Chưa có mục nào.")
        else -> {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                alerts.forEachIndexed { index, alert ->
                    val user = previewUser(alert.user, alert.userId, alert.username)
                    val avatarClick: (() -> Unit)? = if (user.userId > 0L) {
                        {
                            onDismiss()
                            onOpenUser(user.userId)
                        }
                    } else null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (alert.isUnread) tv.unreadBgStrong else Color.Transparent)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Avatar(user = user, size = 36.dp, onClick = avatarClick)
                        Column(
                            Modifier
                                .weight(1f)
                                .clickable { openAlert(alert) }
                        ) {
                            AlertPreviewTitle(alert, reactions)
                            Text(
                                "${user.username.ifBlank { alert.username }} · ${Fmt.timeAgo(alert.eventDate)}",
                                color = tv.dimmed,
                                fontSize = uiSp(13)
                            )
                        }
                        val unread = alert.isUnread
                        val label = if (unread) "Đánh dấu đã đọc" else "Đánh dấu chưa đọc"
                        val isPending = pendingId == alert.alertId
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .size(24.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .clickable(enabled = !isPending) { toggleRead(alert) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(if (unread) R.drawable.ic_circle else R.drawable.ic_check_circle),
                                contentDescription = label,
                                tint = tv.dimmed,
                                modifier = Modifier.size(16.dp).alpha(if (isPending) 0.4f else 1f)
                            )
                        }
                    }
                    if (index != alerts.lastIndex) MenuDivider()
                }
            }
        }
    }
}

@Composable
private fun AlertPreviewTitle(alert: Alert, reactions: List<Reaction>) {
    val tv = tvColors()
    val text = alert.alertText.ifBlank { alert.contentTitle }
    val suffix = if (alert.reactionTitle.isNotBlank()) "with ${alert.reactionTitle}." else ""
    val reaction = if (alert.action == "reaction" && alert.reactionTitle.isNotBlank()) {
        reactions.firstOrNull { it.title == alert.reactionTitle }
    } else null
    if (reaction != null && text.endsWith(suffix)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text.dropLast(suffix.length),
                color = tv.link,
                fontSize = uiSp(14),
                modifier = Modifier.weight(1f, fill = false)
            )
            TvImage(
                url = reaction.imageUrl,
                contentDescription = reaction.title,
                modifier = Modifier.padding(start = 3.dp).size(18.dp),
                contentScale = ContentScale.Fit
            )
        }
    } else {
        Text(
            text.ifBlank { "Thông báo" },
            color = tv.link,
            fontSize = uiSp(14)
        )
    }
}

@Composable
internal fun SearchHeaderMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onOpenResults: (Long, String, String) -> Unit,
    onOpenSearchPage: () -> Unit,
    onOpenAdvanced: () -> Unit,
    scope: CoroutineScope
) {
    val tv = tvColors()
    val graph = TuiVozApp.graph
    var keywords by remember { mutableStateOf("") }
    var member by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    HeaderMenuShell(expanded = expanded, onDismiss = onDismiss, title = "Tìm kiếm") {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TvTextField(
                value = keywords,
                onValueChange = { keywords = it },
                placeholder = "Từ khoá…",
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            TvTextField(
                value = member,
                onValueChange = { member = it },
                placeholder = "Bởi: tên thành viên",
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "Nhập từ khoá hoặc thành viên. Kết hợp bộ lọc: dùng tìm nâng cao.",
                color = tv.dimmed,
                fontSize = uiSp(13)
            )
            if (!error.isNullOrBlank()) {
                Text(error.orEmpty(), color = tv.dangerText, fontSize = uiSp(13))
            }
            TvButton(
                text = if (busy) "Đang tìm…" else "Tìm kiếm",
                onClick = {
                    val kw = keywords.trim()
                    val m = member.trim()
                    if (kw.isBlank() && m.isBlank()) return@TvButton
                    if (kw.isNotBlank() && m.isNotBlank()) {
                        error = "API không hỗ trợ kết hợp từ khoá với thành viên. Hãy tìm riêng từng loại."
                        return@TvButton
                    }
                    scope.launch {
                        busy = true
                        error = null
                        try {
                            val searchId: Long
                            if (m.isNotBlank()) {
                                val exact = graph.api.findUserByName(m)
                                val created = graph.api.searchMember(exact.userId, "post")
                                searchId = searchIdFrom(created) ?: throw IllegalStateException("Không tạo được tìm kiếm.")
                                onDismiss()
                                onOpenResults(searchId, kw, m)
                            } else {
                                val body = JSONObject().put("keywords", kw).put("search_type", "post").put("order", "date")
                                val created = graph.api.search(body)
                                searchId = searchIdFrom(created) ?: throw IllegalStateException("Không tạo được tìm kiếm.")
                                onDismiss()
                                onOpenResults(searchId, kw, "")
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = e.message ?: "Tìm kiếm thất bại."
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "Tìm kiếm nâng cao…",
                color = tv.link,
                fontSize = uiSp(14),
                modifier = Modifier.clickable { onOpenAdvanced() }
            )
            Text(
                "Trang tìm kiếm",
                color = tv.link,
                fontSize = uiSp(14),
                modifier = Modifier.clickable { onOpenSearchPage() }
            )
        }
    }
}

@Composable
private fun HeaderMenuShell(
    expanded: Boolean,
    onDismiss: () -> Unit,
    title: String,
    content: @Composable () -> Unit
) {
    val tv = tvColors()
    val screenWidth = LocalConfiguration.current.screenWidthDp
    val menuWidth = minOf(340, (screenWidth - 24).coerceAtLeast(240)).dp
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .width(menuWidth)
            .background(tv.contentBg)
            .border(1.dp, tv.border, RoundedCornerShape(4.dp))
    ) {
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(tv.quoteBorder))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tv.contentBgAlt)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text(title, color = tv.link, fontSize = 16.sp)
            }
            MenuDivider()
            content()
        }
    }
}

@Composable
private fun MenuDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(tvColors().border))
}

@Composable
private fun MenuFooter(label: String, onClick: () -> Unit) {
    val tv = tvColors()
    MenuDivider()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(tv.contentBgAlt)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = tv.link, fontSize = uiSp(14), textAlign = TextAlign.Center)
    }
}

@Composable
private fun MenuMessage(text: String) {
    val tv = tvColors()
    Box(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(text, color = tv.text, fontSize = uiSp(14))
    }
}

@Composable
private fun MenuLoginMessage(onLogin: () -> Unit) {
    val tv = tvColors()
    Box(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(
            "Đăng nhập để xem",
            color = tv.link,
            fontSize = uiSp(14),
            modifier = Modifier.clickable { onLogin() }
        )
    }
}
