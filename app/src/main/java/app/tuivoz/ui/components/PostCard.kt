/** Post card matching TuiVoz web post layout. */
package app.tuivoz.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.bbcode.BbCode
import app.tuivoz.core.Attachment
import app.tuivoz.core.Fmt
import app.tuivoz.core.Post
import app.tuivoz.core.Reaction
import app.tuivoz.settings.LocalPostScale
import app.tuivoz.settings.LocalUiScale

@Composable
fun PostCard(
    post: Post,
    reactions: List<Reaction>,
    modifier: Modifier = Modifier,
    canWarn: Boolean = false,
    onUserClick: (Long) -> Unit = {},
    onQuote: () -> Unit = {},
    onReply: () -> Unit = {},
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onReport: () -> Unit = {},
    onWarn: (() -> Unit)? = null,
    onReact: (Int) -> Unit = {},
    onBookmark: () -> Unit = {},
    onReactionsClick: () -> Unit = {}
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val postScale = LocalPostScale.current
    val context = LocalContext.current
    val settings by TuiVozApp.graph.settings.settings.collectAsState()
    val full = settings.fullNumbers != "off"
    val apiBase = TuiVozApp.graph.api.baseUrl
    val user = post.user

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(tv.contentBg, RoundedCornerShape(4.dp))
            .padding(0.dp)
    ) {
        Row(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .width(104.dp)
                    .background(tv.quoteBg, RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp))
                    .padding(horizontal = 6.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Avatar(
                    user = user,
                    size = 64.dp,
                    onClick = if (post.userId > 0) ({ onUserClick(post.userId) }) else null
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = post.username,
                    color = tv.link,
                    fontSize = (13 * uiScale).sp,
                    fontWeight = FontWeight.Medium,
                    textDecoration = if (settings.bannedUsers == "all" && user?.isBanned == true) TextDecoration.LineThrough else null,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(enabled = post.userId > 0) { onUserClick(post.userId) }
                )
                if (!user?.userTitle.isNullOrBlank()) {
                    Text(
                        text = user?.userTitle.orEmpty(),
                        color = tv.text,
                        fontSize = (10 * uiScale).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (user != null) {
                    Spacer(Modifier.height(6.dp))
                    Text("Bài viết  ${Fmt.num(user.messageCount, full)}", color = tv.dimmed, fontSize = (10 * uiScale).sp)
                    Text("Điểm  ${Fmt.num(user.reactionScore, full)}", color = tv.dimmed, fontSize = (10 * uiScale).sp)
                    if (user.registerDate > 0) {
                        Text("Tham gia  ${Fmt.joinDate(user.registerDate)}", color = tv.dimmed, fontSize = (10 * uiScale).sp)
                    }
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = Fmt.timeAgo(post.postDate, full),
                        color = tv.dimmed,
                        fontSize = (12 * uiScale).sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (post.lastEditDate > 0) {
                        Text("· Đã sửa ${Fmt.timeAgo(post.lastEditDate, full)}", color = tv.dimmed, fontSize = (11 * uiScale).sp)
                    }
                    Text(
                        text = if (post.isBookmarked) "★" else "☆",
                        color = if (post.isBookmarked) tv.link else tv.dimmed,
                        fontSize = (18 * uiScale).sp,
                        modifier = Modifier.clickable { onBookmark() }.padding(horizontal = 4.dp)
                    )
                    Text(
                        text = "#${post.position + 1}",
                        color = tv.link,
                        fontSize = (13 * uiScale).sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 2.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                BbCodeView(html = post.messageParsed, bbcode = post.message)
                if (post.attachments.isNotEmpty()) {
                    val inlineIds = BbCode.inlineAttachIds(post.message)
                    val extras = post.attachments.filterNot { inlineIds.contains(it.attachmentId) }
                    if (extras.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text("Tệp đính kèm", color = tv.text, fontSize = (13 * uiScale).sp, fontWeight = FontWeight.Medium)
                        extras.filter { it.isImage }.chunked(2).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.forEach { att ->
                                    val url = Fmt.attachmentViewUrl(apiBase, att, inline = true)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(140.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(tv.surfaceRaised)
                                            .clickable { openUrl(context, url) }
                                    ) {
                                        TvImage(
                                            url = att.thumbnailUrl.takeIf { it.isNotBlank() }?.let { Fmt.avatarUrl(it) } ?: url,
                                            contentDescription = att.filename,
                                            modifier = Modifier.fillMaxWidth().height(140.dp),
                                            contentScale = ContentScale.Fit
                                        )
                                    }
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        extras.filterNot { it.isImage }.forEach { att ->
                            val url = Fmt.attachmentViewUrl(apiBase, att)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .background(tv.surfaceCode, RoundedCornerShape(3.dp))
                                    .clickable { openUrl(context, url) }
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("📎 ${att.filename.ifBlank { "attachment-${att.attachmentId}" }}", color = tv.text, fontSize = (13 * uiScale).sp, modifier = Modifier.weight(1f))
                                Text("${Fmt.fileSize(att.fileSize)} · Tải xuống", color = tv.dimmed, fontSize = (11 * uiScale).sp)
                            }
                        }
                    }
                }
                if (!user?.signature.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(tv.surfaceQuote, RoundedCornerShape(3.dp))
                            .padding(8.dp)
                    ) {
                        BbCodeView(html = null, bbcode = user?.signature.orEmpty())
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ActionText("Báo cáo", onClick = onReport)
                        if (post.canEdit && onEdit != null) ActionText("Sửa", onClick = onEdit)
                        if (post.canSoftDelete && onDelete != null) ActionText("Xoá", onClick = onDelete, danger = true)
                        if (canWarn && onWarn != null && user?.userId != TuiVozApp.graph.appState.session.value.me?.userId) {
                            ActionText("Cảnh cáo", onClick = onWarn)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionText("Trích dẫn", onClick = onQuote)
                        ActionText("Trả lời", onClick = onReply)
                    }
                }
                if (reactions.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val active = reactions.filter { it.active || (post.reactionCounts[it.reactionId.toString()] ?: 0) > 0 }
                        active.forEach { reaction ->
                            val count = post.reactionCounts[reaction.reactionId.toString()] ?: 0
                            val mine = post.visitorReactionId == reaction.reactionId
                            Row(
                                modifier = Modifier
                                    .background(if (mine) tv.surfaceAccent else tv.surfaceCode, RoundedCornerShape(3.dp))
                                    .border(1.dp, if (mine) tv.navActive else tv.borderFaint, RoundedCornerShape(3.dp))
                                    .clickable(enabled = post.canReact) { onReact(reaction.reactionId) }
                                    .padding(horizontal = 5.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TvImage(
                                    url = Fmt.avatarUrl(reaction.imageUrl),
                                    contentDescription = reaction.title,
                                    modifier = Modifier.size(18.dp),
                                    contentScale = ContentScale.Fit
                                )
                                if (count > 0) {
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = count.toString(),
                                        color = tv.text,
                                        fontSize = (12 * uiScale).sp,
                                        modifier = Modifier.clickable { onReactionsClick() }
                                    )
                                }
                            }
                        }
                        if (post.reactionCounts.values.sum() > 0) {
                            Text(
                                text = "Người bày tỏ",
                                color = tv.dimmed,
                                fontSize = (11 * uiScale).sp,
                                modifier = Modifier.clickable { onReactionsClick() }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionText(text: String, onClick: () -> Unit, danger: Boolean = false) {
    Text(
        text = text,
        color = if (danger) tvColors().dangerText else tvColors().dimmed,
        fontSize = (12 * LocalUiScale.current).sp,
        modifier = Modifier.clickable { onClick() }.padding(vertical = 2.dp)
    )
}

fun openUrl(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        toast(context, "Không mở được liên kết.")
    }
}

@Composable
fun AttachmentThumb(attachment: Attachment, modifier: Modifier = Modifier) {
    val tv = tvColors()
    val context = LocalContext.current
    val apiBase = TuiVozApp.graph.api.baseUrl
    val url = Fmt.attachmentViewUrl(apiBase, attachment, inline = true)
    Box(
        modifier = modifier
            .background(tv.surfaceRaised, RoundedCornerShape(3.dp))
            .clickable { openUrl(context, url) }
    ) {
        TvImage(
            url = attachment.thumbnailUrl.takeIf { it.isNotBlank() }?.let { Fmt.avatarUrl(it) } ?: url,
            contentDescription = attachment.filename,
            modifier = Modifier.fillMaxWidth().height(120.dp),
            contentScale = ContentScale.Fit
        )
    }
}
