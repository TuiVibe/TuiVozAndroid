/** Thread list row matching TuiVoz web threadRow. */
package app.tuivoz.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.R
import app.tuivoz.TuiVozApp
import app.tuivoz.core.Fmt
import app.tuivoz.core.Thread
import app.tuivoz.filters.UserFilter
import app.tuivoz.settings.LocalUiScale

@Composable
fun ThreadRow(
    thread: Thread,
    modifier: Modifier = Modifier,
    sticky: Boolean = false,
    showForum: Boolean = false,
    onClick: () -> Unit,
    onUserClick: (Long) -> Unit = {},
    onOpenConversation: (Long) -> Unit = {}
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val settings by TuiVozApp.graph.settings.settings.collectAsState()
    val full = settings.fullNumbers == "all"
    val starter = thread.user
    var memberTarget by remember { mutableStateOf<Long?>(null) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(tv.contentBg)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Avatar(
                user = starter,
                size = 36.dp,
                onClick = if (thread.userId > 0) ({ memberTarget = thread.userId }) else null
            )
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                val titleColor = when {
                    sticky -> if (tv.isDark) Color(0xFFFF8A3D) else Color(0xFFFF6600)
                    tv.isDark -> tv.text
                    else -> tv.link
                }
                val prefix = thread.prefixTitle.takeIf { it.isNotBlank() }?.let { "[$it] " } ?: ""
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = prefix + thread.title,
                        color = titleColor,
                        fontSize = (16 * uiScale).sp,
                        lineHeight = (21.6 * uiScale).sp,
                        fontWeight = if (thread.isUnread) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!thread.discussionOpen) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lock),
                            contentDescription = "Đã khóa",
                            tint = tv.dimmed,
                            modifier = Modifier.padding(start = 6.dp, top = 3.dp).height(14.dp).width(12.dp)
                        )
                    }
                    if (sticky) {
                        Icon(
                            painter = painterResource(R.drawable.ic_sticky),
                            contentDescription = "Ghim",
                            tint = tv.dimmed,
                            modifier = Modifier.padding(start = 6.dp, top = 3.dp).height(14.dp).width(12.dp)
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val banned = settings.bannedUsers == "all" && starter?.isBanned == true
                    Text(
                        text = thread.username,
                        color = tv.dimmed,
                        fontSize = (12 * uiScale).sp,
                        textDecoration = if (banned) TextDecoration.LineThrough else null,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(enabled = thread.userId > 0) { memberTarget = thread.userId }
                    )
                    Text(
                        text = buildString {
                            append(" · ")
                            append(Fmt.timeAgo(thread.postDate, full))
                            if (showForum && thread.forumTitle.isNotBlank()) {
                                append(" · ")
                                append(thread.forumTitle)
                            }
                        },
                        color = tv.dimmed,
                        fontSize = (12 * uiScale).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    val target = memberTarget
    if (target != null && target > 0L) {
        MemberCardPopup(
            userId = target,
            fallbackUser = if (thread.userId == target) starter else null,
            onDismiss = { memberTarget = null },
            onOpenProfile = { id ->
                memberTarget = null
                onUserClick(id)
            },
            onOpenConversation = { id ->
                memberTarget = null
                onOpenConversation(id)
            }
        )
    }
}

@Composable
fun FilteredContent(
    filter: UserFilter?,
    noun: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    if (filter == null) {
        Box(modifier) { content() }
        return
    }
    when (filter.action) {
        "delete" -> Unit
        "highlight" -> {
            val color = try { Color(android.graphics.Color.parseColor(filter.color)) } catch (_: Exception) { Color(0xFFFF6600) }
            Box(modifier.border(1.5.dp, color, RoundedCornerShape(4.dp))) { content() }
        }
        else -> {
            var revealed by remember(filter.id) { mutableStateOf(false) }
            Column(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tv.contentBgAlt, RoundedCornerShape(4.dp))
                        .clickable { revealed = !revealed }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (revealed) "👁 Đang hiển $noun — chạm để ẩn lại"
                        else "🚫 Đã ẩn $noun bởi bộ lọc “${filter.name.ifBlank { "Bộ lọc" }}” — Chạm để hiện",
                        color = tv.dimmed,
                        fontSize = (13 * uiScale).sp
                    )
                }
                if (revealed) content()
            }
        }
    }
}
