/** Alerts screen with mark-read and deep navigation. */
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.core.Alert
import app.tuivoz.core.Fmt
import app.tuivoz.core.Pagination
import app.tuivoz.core.obj
import app.tuivoz.core.objList
import app.tuivoz.core.str
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.ui.components.Avatar
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.DividerLine
import app.tuivoz.ui.components.EmptyBox
import app.tuivoz.ui.components.ErrorBox
import app.tuivoz.ui.components.LoadingBox
import app.tuivoz.ui.components.PaginationBar
import app.tuivoz.ui.components.rememberRestorableListState
import app.tuivoz.ui.components.TvHeaderButton
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun AlertsScreen(
    onOpenThread: (Long, Long?) -> Unit,
    onOpenProfilePost: (Long) -> Unit,
    onOpenConversation: (Long) -> Unit,
    onOpenUser: (Long) -> Unit
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val graph = TuiVozApp.graph
    val scope = rememberCoroutineScope()
    var alerts by remember { mutableStateOf<List<Alert>>(emptyList()) }
    var pagination by remember { mutableStateOf(Pagination(1, 1, 0, 20)) }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(page, reload) {
        loading = true
        error = null
        try {
            val res = graph.api.alerts(page)
            alerts = res.objList("alerts").map { Alert.from(it) }
            pagination = Pagination.from(res.obj("pagination"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Không tải được thông báo."
        } finally {
            loading = false
        }
    }

    fun openAlert(alert: Alert) {
        if (alert.isUnread) {
            alerts = alerts.map { if (it.alertId == alert.alertId) it.copy(readDate = System.currentTimeMillis() / 1000L) else it }
            scope.launch {
                try {
                    graph.api.markAlert(alert.alertId, true)
                    graph.appState.refreshUnread()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) { }
            }
        }
        scope.launch {
            try {
                when (alert.contentType) {
                    "post" -> {
                        val res = graph.api.post(alert.contentId)
                        val post = res.obj("post") ?: res
                        val threadId = post.str("thread_id").toLongOrNull() ?: 0L
                        if (threadId > 0L) onOpenThread(threadId, alert.contentId) else onOpenUser(alert.userId)
                    }
                    "profile_post" -> onOpenProfilePost(alert.contentId)
                    "profile_post_comment" -> {
                        val res = graph.api.profilePostComment(alert.contentId)
                        val comment = res.obj("profile_post_comment") ?: res
                        val postId = comment.str("profile_post_id").toLongOrNull()
                        if (postId != null && postId > 0) onOpenProfilePost(postId) else onOpenUser(alert.userId)
                    }
                    "conversation_message" -> {
                        val res = graph.api.conversationMessage(alert.contentId)
                        val msg = res.obj("message") ?: res.obj("conversation_message") ?: res
                        val convId = msg.str("conversation_id").toLongOrNull() ?: 0L
                        if (convId > 0L) onOpenConversation(convId) else onOpenUser(alert.userId)
                    }
                    else -> onOpenUser(alert.userId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (alert.userId > 0) onOpenUser(alert.userId)
            }
        }
    }

    val listState = rememberRestorableListState(
        ready = !loading && alerts.isNotEmpty(),
        resetKey = "alerts-$page"
    )
    ScreenReadyWhen(!loading || error != null)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = PaddingValues(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (loading && alerts.isEmpty()) item { LoadingBox() }
        if (error != null) item { ErrorBox(error.orEmpty()) { reload++ } }
        item {
            Block(
                title = "Thông báo",
                extra = Fmt.num(pagination.total),
                headerAction = {
                    if (alerts.any { it.isUnread }) {
                        TvHeaderButton("Đọc tất cả", onClick = {
                            scope.launch {
                                val unread = alerts.filter { it.isUnread }
                                unread.forEach { alert ->
                                    try { graph.api.markAlert(alert.alertId, true) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
                                }
                                alerts = alerts.map { it.copy(readDate = System.currentTimeMillis() / 1000L) }
                                graph.appState.refreshUnread()
                            }
                        })
                    }
                }
            ) {
                Column {
                    if (alerts.isEmpty() && !loading) EmptyBox("Không có thông báo.")
                    alerts.forEachIndexed { index, alert ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (alert.isUnread) tv.unreadBg else tv.contentBg)
                                .clickable { openAlert(alert) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Avatar(user = alert.user, size = 36.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = alert.alertText.ifBlank {
                                        buildString {
                                            if (alert.username.isNotBlank()) append(alert.username)
                                            if (alert.contentAction.isNotBlank()) {
                                                if (isNotEmpty()) append(" ")
                                                append(alert.contentAction.replace('_', ' '))
                                            }
                                            if (alert.contentTitle.isNotBlank()) append(" — ${alert.contentTitle}")
                                        }
                                    }.ifBlank { "Thông báo #${alert.alertId}" },
                                    color = tv.text,
                                    fontSize = (14 * uiScale).sp,
                                    fontWeight = if (alert.isUnread) FontWeight.Medium else FontWeight.Normal
                                )
                                Text(Fmt.timeAgo(alert.eventDate), color = tv.dimmed, fontSize = (12 * uiScale).sp)
                            }
                        }
                        if (index != alerts.lastIndex) DividerLine()
                    }
                }
            }
        }
        item { PaginationBar(pagination, onPage = { page = it }) }
    }
}
