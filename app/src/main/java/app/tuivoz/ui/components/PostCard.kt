/** Post card matching TuiVoz web post layout. */
package app.tuivoz.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.R
import app.tuivoz.TuiVozApp
import app.tuivoz.bbcode.BbCode
import app.tuivoz.core.Fmt
import app.tuivoz.core.Post
import app.tuivoz.core.Reaction
import app.tuivoz.core.ReactorStrip
import app.tuivoz.core.vozPostUrl
import app.tuivoz.core.webPostUrl
import app.tuivoz.files.SaveDeviceFileResult
import app.tuivoz.files.rememberSaveAttachment
import app.tuivoz.settings.LocalPostScale
import app.tuivoz.settings.LocalUiScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PostCard(
    post: Post,
    reactions: List<Reaction>,
    modifier: Modifier = Modifier,
    canWarn: Boolean = false,
    threadId: Long = 0L,
    threadTitle: String = "",
    threadPage: Int = 1,
    onUserClick: (Long) -> Unit = {},
    onOpenConversation: (Long) -> Unit = {},
    onQuote: () -> Unit = {},
    onReply: () -> Unit = {},
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onReport: () -> Unit = {},
    onWarn: (() -> Unit)? = null,
    onReact: (Int) -> Unit = {},
    onBookmark: () -> Unit = {},
    onReactionsClick: () -> Unit = {},
    reactorStrip: ReactorStrip? = null,
    onLoadReactorStrip: () -> Unit = {}
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by TuiVozApp.graph.settings.settings.collectAsState()
    val dataSaving = rememberDataSaving()
    val full = settings.fullNumbers != "off"
    val apiBase = TuiVozApp.graph.api.baseUrl
    val attachmentThumbs = remember(post.attachments) {
        post.attachments.associate { it.attachmentId to it }
    }
    val saveAttachment = rememberSaveAttachment { result ->
        when (result) {
            is SaveDeviceFileResult.Loading -> toast(context, "Đang tải tệp…")
            is SaveDeviceFileResult.Success -> toast(context, "Đã lưu ${result.name}")
            is SaveDeviceFileResult.Error -> toast(context, result.message)
            SaveDeviceFileResult.Cancelled -> Unit
        }
    }
    val inlineIds = remember(post.message) { BbCode.inlineAttachIds(post.message) }
    val extras = remember(post.attachments, inlineIds) {
        post.attachments.filterNot { inlineIds.contains(it.attachmentId) }
    }
    val extraImages = remember(extras) { extras.filter { it.isImage } }
    val extraFiles = remember(extras) { extras.filterNot { it.isImage } }
    val bodyGallery = remember(post.messageParsed, post.message, apiBase, attachmentThumbs) {
        collectPostGalleryItems(post.messageParsed, post.message, apiBase, attachmentThumbs)
    }
    val postGallery = remember(bodyGallery, extraImages) {
        val extraItems = extraImages.map { att ->
            GalleryItem(
                url = "https://voz.vn/attachments/${att.attachmentId}/",
                filename = att.filename,
                attachmentId = att.attachmentId,
                width = att.width,
                height = att.height
            )
        }
        bodyGallery + extraItems
    }
    var galleryOpen by remember(post.postId) { mutableStateOf(false) }
    var galleryStart by remember(post.postId) { mutableIntStateOf(0) }
    val user = post.user
    val userBanned = rememberBannedMark(post.userId, user)
    val actionTint = if (tv.isDark) tv.text else tv.link
    var postBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var screenshotMenu by remember { mutableStateOf(false) }
    var screenshotBytes by remember { mutableStateOf<ByteArray?>(null) }
    var postNumberMenu by remember { mutableStateOf(false) }
    var memberTarget by remember { mutableStateOf<Long?>(null) }
    var signatureExpanded by remember(post.postId) { mutableStateOf(false) }
    var signatureContentHeight by remember(post.postId) { mutableIntStateOf(0) }
    var signatureBoxHeight by remember(post.postId) { mutableIntStateOf(0) }

    androidx.compose.runtime.DisposableEffect(post.postId) {
        onDispose {
            screenshotBytes = null
            screenshotMenu = false
            capturing = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords -> postBounds = coords.boundsInWindow() }
            .background(tv.contentBg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(tv.quoteBg)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Avatar(
                user = user,
                size = 48.dp,
                onClick = if (post.userId > 0) ({ memberTarget = post.userId }) else null
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = post.username,
                    color = tv.link,
                    fontSize = (16 * uiScale).sp,
                    lineHeight = (24 * uiScale).sp,
                    fontWeight = FontWeight.SemiBold,
                    textDecoration = if (userBanned) TextDecoration.LineThrough else null,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(enabled = post.userId > 0) { memberTarget = post.userId }
                )
                if (!user?.userTitle.isNullOrBlank()) {
                    Text(
                        text = user?.userTitle.orEmpty(),
                        color = tv.text,
                        fontSize = (12 * uiScale).sp,
                        lineHeight = (18 * uiScale).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!user?.banners.isNullOrEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    UserBadges(user, Modifier.fillMaxWidth())
                }
            }
            if (user != null) {
                Spacer(Modifier.width(10.dp))
                Column(Modifier.width(((if (full) 126 else 104) * uiScale).dp)) {
                    StatLine("Bài viết", Fmt.num(user.messageCount, full), uiScale)
                    StatLine("Điểm", Fmt.num(user.reactionScore, full), uiScale)
                    if (user.registerDate > 0) StatLine("Tham gia", Fmt.joinDate(user.registerDate, full), uiScale)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(tv.border))
        Column(Modifier.fillMaxWidth().padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = Fmt.postDate(post.postDate, full),
                    color = tv.dimmed,
                    fontSize = (12 * uiScale).sp,
                    modifier = Modifier.weight(1f)
                )
                if (post.lastEditDate > 0) {
                    Text("· Đã sửa ${Fmt.timeAgo(post.lastEditDate, full)}", color = tv.dimmed, fontSize = (12 * uiScale).sp)
                }
                if (settings.postScreenshot && !capturing) {
                    Box {
                        PostIconAction(R.drawable.ic_camera, "Chụp bài viết", tv.dimmed) {
                            if (!capturing) {
                                scope.launch {
                                    capturing = true
                                    toast(context, "Đang chụp bài viết…")
                                    try {
                                        withFrameNanos { }
                                        withFrameNanos { }
                                        val window = context.findActivity()?.window
                                            ?: throw IllegalStateException("Không chụp được bài viết.")
                                        val bounds = postBounds
                                            ?: throw IllegalStateException("Không xác định được vùng bài viết.")
                                        val visible = Rect(0, 0, window.decorView.width, window.decorView.height)
                                        val source = Rect(
                                            bounds.left.toInt(),
                                            bounds.top.toInt(),
                                            bounds.right.toInt(),
                                            bounds.bottom.toInt()
                                        )
                                        if (!source.intersect(visible) || source.width() <= 0 || source.height() <= 0) {
                                            throw IllegalStateException("Không xác định được vùng bài viết.")
                                        }
                                        val bitmap = captureWindowRect(window, source)
                                        val bytes = try {
                                            withContext(Dispatchers.IO) { PostScreenshot.encodePng(bitmap) }
                                        } finally {
                                            bitmap.recycle()
                                        }
                                        if (bytes == null) throw IllegalStateException("Không tạo được ảnh PNG.")
                                        screenshotBytes = bytes
                                        screenshotMenu = true
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        toast(context, e.message ?: "Không chụp được bài viết.")
                                    } finally {
                                        capturing = false
                                    }
                                }
                            }
                        }
                        DropdownMenu(
                            expanded = screenshotMenu,
                            onDismissRequest = {
                                screenshotMenu = false
                                screenshotBytes = null
                            },
                            modifier = Modifier
                                .widthIn(min = 210.dp)
                                .background(tv.contentBg)
                                .border(1.dp, tv.border, RoundedCornerShape(4.dp))
                        ) {
                            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                val bytes = screenshotBytes
                                PostMenuOption("Sao chép vào bộ nhớ tạm") {
                                    if (bytes != null) {
                                        val ok = PostScreenshot.copyImage(context, bytes, PostScreenshot.fileName(post.postId))
                                        toast(context, if (ok) "Đã sao chép ảnh." else "Không sao chép được ảnh.")
                                        if (ok) { screenshotMenu = false; screenshotBytes = null }
                                    }
                                }
                                PostMenuOption("Chia sẻ") {
                                    if (bytes != null) {
                                        val ok = PostScreenshot.shareImage(
                                            context,
                                            bytes,
                                            PostScreenshot.fileName(post.postId),
                                            threadTitle
                                        )
                                        if (!ok) toast(context, "Không chia sẻ được ảnh.")
                                        if (ok) { screenshotMenu = false; screenshotBytes = null }
                                    }
                                }
                                PostMenuOption("Tải xuống") {
                                    if (bytes != null) {
                                        val ok = PostScreenshot.downloadImage(context, bytes, PostScreenshot.fileName(post.postId))
                                        toast(context, if (ok) "Đã lưu ảnh bài viết." else "Không lưu được ảnh.")
                                        if (ok) { screenshotMenu = false; screenshotBytes = null }
                                    }
                                }
                            }
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .clickable { onBookmark() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_bookmark),
                        contentDescription = if (post.isBookmarked) "Bỏ đánh dấu" else "Đánh dấu bài viết",
                        tint = if (post.isBookmarked) actionTint else tv.dimmed,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Box {
                    Text(
                        text = "#${post.position + 1}",
                        color = tv.link,
                        fontSize = (13 * uiScale).sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .clickable { postNumberMenu = !postNumberMenu }
                            .padding(horizontal = 3.dp, vertical = 2.dp)
                    )
                    DropdownMenu(
                        expanded = postNumberMenu,
                        onDismissRequest = { postNumberMenu = false },
                        modifier = Modifier
                            .widthIn(min = 210.dp)
                            .background(tv.contentBg)
                            .border(1.dp, tv.border, RoundedCornerShape(4.dp))
                    ) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            val tid = post.threadId.takeIf { it > 0L } ?: threadId
                            PostMenuOption("Sao chép liên kết voz.vn") {
                                val url = vozPostUrl(tid, threadTitle, post.postId)
                                val ok = PostScreenshot.copyText(context, url)
                                toast(context, if (ok) "Đã sao chép liên kết" else "Không sao chép được liên kết")
                                if (ok) postNumberMenu = false
                            }
                            PostMenuOption("Sao chép liên kết web") {
                                val url = webPostUrl(apiBase, tid, threadTitle, threadPage, post.postId)
                                val ok = PostScreenshot.copyText(context, url)
                                toast(context, if (ok) "Đã sao chép liên kết" else "Không sao chép được liên kết")
                                if (ok) postNumberMenu = false
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            BbCodeView(
                html = post.messageParsed,
                bbcode = post.message,
                dataSaving = dataSaving,
                attachmentThumbs = attachmentThumbs,
                enableGallery = false,
                onImageClick = { url ->
                    val start = bodyGallery.indexOfFirst { it.url == url }.coerceAtLeast(0)
                    galleryStart = start
                    galleryOpen = postGallery.isNotEmpty()
                }
            )
            if (extras.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("Tệp đính kèm", color = tv.text, fontSize = (13 * uiScale).sp, fontWeight = FontWeight.SemiBold)
                if (extraImages.isNotEmpty()) {
                    extraImages.chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { att ->
                                val url = Fmt.attachmentViewUrl(apiBase, att, inline = true)
                                val thumb = att.thumbnailUrl.takeIf { it.isNotBlank() }
                                val previewUrl = if (dataSaving && att.isImage && thumb != null) {
                                    Fmt.imageSrc(apiBase, thumb, settings.proxyImages)
                                } else {
                                    att.thumbnailUrl.takeIf { it.isNotBlank() }?.let { Fmt.avatarUrl(it) } ?: url
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(140.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(tv.surfaceRaised)
                                        .clickable {
                                            val extraIndex = extraImages.indexOf(att)
                                            galleryStart = (bodyGallery.size + extraIndex).coerceAtLeast(0)
                                            galleryOpen = true
                                        }
                                ) {
                                    TvImage(
                                        url = previewUrl,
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
                }
                extraFiles.forEach { att ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .background(tv.surfaceCode, RoundedCornerShape(3.dp))
                            .clickable { saveAttachment(att) }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("📎 ${att.filename.ifBlank { "attachment-${att.attachmentId}" }}", color = tv.text, fontSize = (13 * uiScale).sp, modifier = Modifier.weight(1f))
                        Text("${Fmt.fileSize(att.fileSize)} · Tải xuống", color = tv.dimmed, fontSize = (11 * uiScale).sp)
                    }
                }
            }
            if (!user?.signature.isNullOrBlank()) {
                val signatureHtml = remember(user?.signature) { BbCode.signatureHtml(user?.signature) }
                val postScale = LocalPostScale.current
                val density = androidx.compose.ui.platform.LocalDensity.current
                val signatureMaxHeight = with(density) { (60f * postScale).sp.toDp() }
                val signatureMaxHeightPx = with(density) { signatureMaxHeight.toPx().toInt() }
                Spacer(Modifier.height(10.dp))
                DashedDividerLine(color = tv.border)
                Spacer(Modifier.height(8.dp))
                val showSignatureToggle = if (signatureExpanded) signatureContentHeight > signatureMaxHeightPx + 1
                    else signatureContentHeight > signatureBoxHeight + 1
                if (showSignatureToggle && !signatureExpanded) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Xem thêm",
                            color = tv.dimmed,
                            fontSize = (11 * uiScale).sp,
                            modifier = Modifier
                                .padding(bottom = 4.dp)
                                .clickable { signatureExpanded = true }
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (signatureExpanded) Modifier else Modifier.heightIn(max = signatureMaxHeight))
                        .clipToBounds()
                        .onSizeChanged { signatureBoxHeight = it.height }
                ) {
                    Box(Modifier.wrapContentHeight(unbounded = true)) {
                        Box(Modifier.onSizeChanged { signatureContentHeight = it.height }) {
                            BbCodeView(
                                html = signatureHtml,
                                baseFontSizeSp = 12f,
                                textColorOverride = tv.dimmed,
                                allowImageDownload = false,
                                enableGallery = false
                            )
                        }
                    }
                }
                if (showSignatureToggle && signatureExpanded) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Thu gọn",
                            color = tv.dimmed,
                            fontSize = (11 * uiScale).sp,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .clickable { signatureExpanded = false }
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    PostIconAction(R.drawable.ic_report, "Báo cáo bài viết", tv.dimmed, onReport)
                    if (post.canEdit && onEdit != null) PostIconAction(R.drawable.ic_edit, "Sửa bài viết", tv.dimmed, onEdit)
                    if (post.canSoftDelete && onDelete != null) PostIconAction(R.drawable.ic_delete, "Xoá bài viết", tv.dimmed, onDelete)
                    if (canWarn && onWarn != null && user?.userId != TuiVozApp.graph.appState.session.value.me?.userId) {
                        PostIconAction(R.drawable.ic_warn, "Cảnh cáo", tv.dimmed, onWarn)
                    }
                }
                Spacer(Modifier.weight(1f))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val active = reactions.filter { it.active || (post.reactionCounts[it.reactionId.toString()] ?: 0) > 0 }
                    active.forEach { reaction ->
                        val count = post.reactionCounts[reaction.reactionId.toString()] ?: 0
                        val mine = post.visitorReactionId == reaction.reactionId
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable(enabled = post.canReact) { onReact(reaction.reactionId) }
                                .padding(3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TvImage(
                                url = Fmt.avatarUrl(reaction.imageUrl),
                                contentDescription = reaction.title,
                                modifier = Modifier.size(18.dp),
                                contentScale = ContentScale.Fit
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = reaction.title,
                                color = if (mine) tv.accentText else actionTint,
                                fontSize = (14 * uiScale).sp,
                                fontWeight = if (mine) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1
                            )
                            if (count > 0) {
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = count.toString(),
                                    color = if (mine) tv.accentText else tv.dimmed,
                                    fontSize = (12 * uiScale).sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable { onReactionsClick() }
                                )
                            }
                        }
                    }
                    PostIconAction(R.drawable.ic_quote, "Trích dẫn", actionTint, onQuote)
                    PostIconAction(R.drawable.ic_reply, "Trả lời", actionTint, onReply)
                }
            }
            val totalReactions = post.reactionCounts.values.sum()
            val showStrip = settings.reactorNames && !dataSaving && totalReactions > 0
            if (showStrip) {
                val strip = reactorStrip
                LaunchedEffect(post.postId, strip == null) {
                    if (strip == null) onLoadReactorStrip()
                }
                val users = strip?.users.orEmpty()
                val stripLoading = strip == null || strip.loading
                if (stripLoading || users.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(tv.quoteBg)
                            .clickable { onReactionsClick() }
                            .padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (stripLoading) {
                            Text(
                                text = "Đang tải thành viên…",
                                color = tv.dimmed,
                                fontSize = (12 * uiScale).sp,
                                lineHeight = (18 * uiScale).sp
                            )
                        } else {
                            val byId = reactions.associateBy { it.reactionId }
                            val iconIds = users.map { it.reactionId }.filter { it > 0 }.distinct()
                            if (iconIds.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    iconIds.forEach { id ->
                                        val r = byId[id]
                                        if (r != null && r.imageUrl.isNotBlank()) {
                                            TvImage(
                                                url = Fmt.avatarUrl(r.imageUrl),
                                                contentDescription = r.title,
                                                modifier = Modifier.size((16 * uiScale).dp),
                                                contentScale = ContentScale.Fit
                                            )
                                        }
                                    }
                                }
                            }
                            val shown = users.take(6)
                            val more = users.size - shown.size
                            FlowRow(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalArrangement = Arrangement.Center
                            ) {
                                shown.forEachIndexed { index, u ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = u.username,
                                            color = tv.link,
                                            fontSize = (12 * uiScale).sp,
                                            lineHeight = (18 * uiScale).sp,
                                            modifier = Modifier.clickable { onUserClick(u.userId) }
                                        )
                                        if (index < shown.lastIndex || more > 0) {
                                            Text(
                                                text = ",",
                                                color = tv.dimmed,
                                                fontSize = (12 * uiScale).sp,
                                                lineHeight = (18 * uiScale).sp
                                            )
                                        }
                                    }
                                }
                                if (more > 0) {
                                    Text(
                                        text = "và $more người khác",
                                        color = tv.dimmed,
                                        fontSize = (12 * uiScale).sp,
                                        lineHeight = (18 * uiScale).sp,
                                        textDecoration = TextDecoration.Underline
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (galleryOpen && postGallery.isNotEmpty()) {
        GalleryOverlay(
            items = postGallery,
            startIndex = galleryStart,
            onDismiss = { galleryOpen = false }
        )
    }

    val target = memberTarget
    if (target != null && target > 0L) {
        MemberCardPopup(
            userId = target,
            fallbackUser = if (post.userId == target) user else null,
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
private fun StatLine(label: String, value: String, uiScale: Float) {
    val tv = tvColors()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            label,
            color = tv.dimmed,
            fontSize = (11 * uiScale).sp,
            lineHeight = (16.5f * uiScale).sp,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            softWrap = false
        )
        Text(
            value,
            color = tv.text,
            fontSize = (11 * uiScale).sp,
            lineHeight = (16.5f * uiScale).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

private suspend fun captureWindowRect(window: Window, rect: Rect): Bitmap = suspendCancellableCoroutine { cont ->
    val bitmap = Bitmap.createBitmap(rect.width(), rect.height(), Bitmap.Config.ARGB_8888)
    val lock = Any()
    var cancelled = false
    var callbackDone = false
    cont.invokeOnCancellation {
        synchronized(lock) {
            if (!callbackDone) cancelled = true
        }
    }
    try {
        PixelCopy.request(
            window,
            rect,
            bitmap,
            { result ->
                val shouldRecycle = synchronized(lock) {
                    callbackDone = true
                    cancelled
                }
                if (shouldRecycle) {
                    bitmap.recycle()
                    return@request
                }
                if (result == PixelCopy.SUCCESS) {
                    if (cont.isActive) cont.resume(bitmap) else bitmap.recycle()
                } else {
                    bitmap.recycle()
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("Không chụp được bài viết ($result)."))
                }
            },
            Handler(Looper.getMainLooper())
        )
    } catch (e: Exception) {
        synchronized(lock) {
            callbackDone = true
        }
        bitmap.recycle()
        if (cont.isActive) cont.resumeWithException(e)
    }
}

@Composable
private fun PostMenuOption(text: String, onClick: () -> Unit) {
    val tv = tvColors()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text = text,
            color = tv.text,
            fontSize = (13 * LocalUiScale.current).sp,
            lineHeight = (19.5f * LocalUiScale.current).sp,
            maxLines = 1
        )
    }
}

@Composable
private fun PostIconAction(iconRes: Int, description: String, tint: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(24.dp).clip(RoundedCornerShape(4.dp)).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = description,
            tint = tint,
            modifier = Modifier.size(15.dp)
        )
    }
}
