/** Member profile, profile wall, and wall post detail screens. */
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tuivoz.TuiVozApp
import app.tuivoz.core.Fmt
import app.tuivoz.core.Pagination
import app.tuivoz.core.ProfilePost
import app.tuivoz.core.ProfilePostComment
import app.tuivoz.core.User
import app.tuivoz.core.int
import app.tuivoz.core.obj
import app.tuivoz.core.objList
import app.tuivoz.core.str
import app.tuivoz.data.conversationIdFrom
import app.tuivoz.data.searchIdFrom
import app.tuivoz.settings.LocalUiScale
import app.tuivoz.ui.components.Avatar
import app.tuivoz.ui.components.BbCodeView
import app.tuivoz.ui.components.Block
import app.tuivoz.ui.components.DividerLine
import app.tuivoz.ui.components.EmptyBox
import app.tuivoz.ui.components.ErrorBox
import app.tuivoz.ui.components.LoadingBox
import app.tuivoz.ui.components.PaginationBar
import app.tuivoz.ui.components.rememberBannedMark
import app.tuivoz.ui.components.rememberRestorableListState
import app.tuivoz.ui.components.TvButton
import app.tuivoz.ui.components.TvHeaderButton
import app.tuivoz.ui.components.TvTextField
import app.tuivoz.ui.components.UserBadges
import app.tuivoz.ui.components.toast
import app.tuivoz.ui.components.tvColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun UserProfileScreen(
    userId: Long,
    onOpenUser: (Long) -> Unit,
    onOpenProfilePost: (Long) -> Unit,
    onOpenSearchResults: (Long, String, String) -> Unit,
    onOpenConversation: (Long) -> Unit
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val context = LocalContext.current.applicationContext
    val graph = TuiVozApp.graph
    val scope = rememberCoroutineScope()
    val session by graph.appState.session.collectAsState()
    var user by remember { mutableStateOf<User?>(null) }
    var posts by remember { mutableStateOf<List<ProfilePost>>(emptyList()) }
    var pagination by remember { mutableStateOf(Pagination(1, 1, 0, 20)) }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var wallError by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var showComposePost by remember { mutableStateOf(false) }
    var postText by remember { mutableStateOf("") }
    var commentTarget by remember { mutableStateOf<ProfilePost?>(null) }
    var commentText by remember { mutableStateOf("") }
    var showDm by remember { mutableStateOf(false) }
    var dmTitle by remember { mutableStateOf("") }
    var dmText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(userId, reload) {
        loading = true
        error = null
        try {
            val res = graph.api.user(userId)
            val obj = res.obj("user") ?: res
            user = User.from(obj)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Không tải được hồ sơ."
        } finally {
            loading = false
        }
    }

    LaunchedEffect(userId, page, reload) {
        wallError = null
        try {
            val res = graph.api.profilePosts(userId, page)
            posts = res.objList("profile_posts").mapNotNull { ProfilePost.from(it) }
            pagination = Pagination.from(res.obj("pagination"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            posts = emptyList()
            wallError = e.message ?: "Không tải được tường nhà."
        }
    }

    val me = session.me
    val isMe = me?.userId == userId
    val profileBanned = rememberBannedMark(userId, user, onDemand = true)

    val listState = rememberRestorableListState(
        ready = !loading && posts.isNotEmpty(),
        resetKey = "user-$userId-$page"
    )
    ScreenReadyWhen(user != null || (!loading && (error != null || wallError != null)))

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = PaddingValues(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (loading && user == null) item { LoadingBox() }
        if (error != null) item { ErrorBox(error.orEmpty()) { reload++ } }
        val u = user
        if (u != null) {
            item {
                Block(title = "Hồ sơ thành viên") {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(user = u, size = 80.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    u.username,
                                    color = tv.text,
                                    fontSize = (22 * uiScale).sp,
                                    fontWeight = FontWeight.Medium,
                                    textDecoration = if (profileBanned) TextDecoration.LineThrough else null
                                )
                                if (u.userTitle.isNotBlank()) {
                                    Text(u.userTitle, color = tv.text, fontSize = (13 * uiScale).sp)
                                }
                                if (u.banners.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    UserBadges(u)
                                }
                                val location = u.raw?.str("location").orEmpty()
                                if (location.isNotBlank()) {
                                    Text("Từ $location", color = tv.dimmed, fontSize = (12 * uiScale).sp)
                                }
                                if (u.registerDate > 0) {
                                    Text("Tham gia ${Fmt.shortDate(u.registerDate)}", color = tv.dimmed, fontSize = (12 * uiScale).sp)
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            StatCell("Bài viết", Fmt.num(u.messageCount))
                            StatCell("Điểm tương tác", Fmt.num(u.reactionScore))
                            StatCell("Thành tích", Fmt.num(u.raw?.int("trophy_points") ?: 0))
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!isMe && u.canConverse && session.loggedIn) {
                                TvButton("Gửi tin nhắn", onClick = { showDm = true }, primary = false, small = true)
                            }
                            TvButton("Tất cả nội dung", onClick = {
                                scope.launch {
                                    try {
                                        val created = graph.api.searchMember(u.userId, null)
                                        val searchId = searchIdFrom(created)
                                        if (searchId != null) onOpenSearchResults(searchId, "", u.username)
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) { toast(context, e.message ?: "Không tìm được nội dung.") }
                                }
                            }, primary = false, small = true)
                        }
                    }
                }
            }
            item {
                Block(
                    title = "Bài trên tường",
                    extra = "${Fmt.num(pagination.total)} bài",
                    headerAction = {
                        if (session.loggedIn) {
                            TvHeaderButton("Đăng bài", onClick = { showComposePost = true })
                        }
                    }
                ) {
                    Column {
                        if (!wallError.isNullOrBlank()) {
                            Text(wallError.orEmpty(), color = tv.dangerText, fontSize = (13 * uiScale).sp, modifier = Modifier.padding(12.dp))
                        } else if (posts.isEmpty()) {
                            EmptyBox("Chưa có bài nào trên tường.")
                        }
                        posts.forEachIndexed { index, post ->
                            ProfilePostRow(
                                post = post,
                                onOpenUser = onOpenUser,
                                onComment = {
                                    if (!session.loggedIn) toast(context, "Đăng nhập để bình luận.")
                                    else {
                                        commentTarget = post
                                        commentText = ""
                                    }
                                },
                                onOpenPost = { onOpenProfilePost(post.profilePostId) }
                            )
                            if (index != posts.lastIndex) DividerLine()
                        }
                    }
                }
            }
            item { PaginationBar(pagination, onPage = { page = it }) }
        }
    }

    if (showComposePost) {
        AlertDialog(
            onDismissRequest = { showComposePost = false },
            title = { Text("Đăng bài lên tường") },
            text = {
                TvTextField(
                    value = postText,
                    onValueChange = { postText = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "Nội dung bài viết…",
                    minHeight = 120.dp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (postText.isBlank() || busy) return@TextButton
                    scope.launch {
                        busy = true
                        try {
                            graph.api.createProfilePost(userId, postText)
                            postText = ""
                            showComposePost = false
                            reload++
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            toast(context, e.message ?: "Đăng bài thất bại (cần scope profile_post:write).")
                        } finally {
                            busy = false
                        }
                    }
                }, enabled = !busy) { Text("Đăng") }
            },
            dismissButton = { TextButton(onClick = { showComposePost = false }) { Text("Huỷ") } }
        )
    }

    if (commentTarget != null) {
        AlertDialog(
            onDismissRequest = { commentTarget = null },
            title = { Text("Bình luận bài tường") },
            text = {
                TvTextField(
                    value = commentText,
                    onValueChange = { commentText = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "Nội dung bình luận…",
                    minHeight = 100.dp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = commentTarget ?: return@TextButton
                    if (commentText.isBlank() || busy) return@TextButton
                    scope.launch {
                        busy = true
                        try {
                            graph.api.createProfilePostComment(target.profilePostId, commentText)
                            commentText = ""
                            commentTarget = null
                            reload++
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            toast(context, e.message ?: "Bình luận thất bại.")
                        } finally {
                            busy = false
                        }
                    }
                }, enabled = !busy) { Text("Gửi") }
            },
            dismissButton = { TextButton(onClick = { commentTarget = null }) { Text("Huỷ") } }
        )
    }

    if (showDm) {
        AlertDialog(
            onDismissRequest = { showDm = false },
            title = { Text("Gửi tin nhắn cho ${user?.username.orEmpty()}") },
            text = {
                Column {
                    TvTextField(
                        value = dmTitle,
                        onValueChange = { dmTitle = it },
                        label = "Tiêu đề",
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    TvTextField(
                        value = dmText,
                        onValueChange = { dmText = it },
                        label = "Nội dung",
                        modifier = Modifier.fillMaxWidth(),
                        minHeight = 100.dp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = user ?: return@TextButton
                    if (dmTitle.isBlank() || dmText.isBlank() || busy) return@TextButton
                    scope.launch {
                        busy = true
                        try {
                            val res = graph.api.createConversation(listOf(target.userId), dmTitle.trim(), dmText)
                            val convId = conversationIdFrom(res)
                            showDm = false
                            dmTitle = ""
                            dmText = ""
                            if (convId != null && convId > 0L) onOpenConversation(convId) else toast(context, "Đã gửi tin nhắn.")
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
            dismissButton = { TextButton(onClick = { showDm = false }) { Text("Huỷ") } }
        )
    }
}

@Composable
fun ProfilePostDetailScreen(
    profilePostId: Long,
    onOpenUser: (Long) -> Unit
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val context = LocalContext.current.applicationContext
    val graph = TuiVozApp.graph
    val scope = rememberCoroutineScope()
    var post by remember { mutableStateOf<ProfilePost?>(null) }
    var comments by remember { mutableStateOf<List<ProfilePostComment>>(emptyList()) }
    var pagination by remember { mutableStateOf(Pagination(1, 1, 0, 20)) }
    var page by rememberSaveable { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var commentText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(profilePostId, page, reload) {
        loading = true
        error = null
        try {
            val res = graph.api.profilePost(profilePostId, page)
            val p = ProfilePost.from(res.obj("profile_post") ?: res)
            post = p
            val list = res.objList("comments").mapNotNull { ProfilePostComment.from(it) }
            comments = list.ifEmpty { p?.latestComments ?: emptyList() }
            pagination = Pagination.from(res.obj("pagination"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Không tải được bài tường."
        } finally {
            loading = false
        }
    }

    val listState = rememberRestorableListState(
        ready = !loading && comments.isNotEmpty(),
        resetKey = "profile-post-$profilePostId-$page"
    )
    ScreenReadyWhen(!loading || error != null)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().background(tv.pageBg),
        contentPadding = PaddingValues(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (loading && post == null) item { LoadingBox() }
        if (error != null) item { ErrorBox(error.orEmpty()) { reload++ } }
        val p = post
        if (p != null) {
            item {
                val postBanned = rememberBannedMark(p.userId, p.user)
                Block(title = "Bài trên tường") {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(user = p.user, size = 36.dp, onClick = if (p.userId > 0) ({ onOpenUser(p.userId) }) else null)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    p.username,
                                    color = tv.link,
                                    fontSize = (15 * uiScale).sp,
                                    fontWeight = FontWeight.Medium,
                                    textDecoration = if (postBanned) TextDecoration.LineThrough else null
                                )
                                if (!p.user?.userTitle.isNullOrBlank()) {
                                    Text(p.user?.userTitle.orEmpty(), color = tv.text, fontSize = (12 * uiScale).sp)
                                }
                                if (!p.user?.banners.isNullOrEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    UserBadges(p.user)
                                }
                                Text(Fmt.timeAgo(p.postDate), color = tv.dimmed, fontSize = (12 * uiScale).sp)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        BbCodeView(html = p.messageParsed, bbcode = p.message)
                    }
                }
            }
            items(comments) { comment ->
                val commentBanned = rememberBannedMark(comment.userId, comment.user)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(tv.contentBg, RoundedCornerShape(4.dp))
                        .padding(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(user = comment.user, size = 28.dp, onClick = if (comment.userId > 0) ({ onOpenUser(comment.userId) }) else null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            comment.username,
                            color = tv.link,
                            fontSize = (13 * uiScale).sp,
                            fontWeight = FontWeight.Medium,
                            textDecoration = if (commentBanned) TextDecoration.LineThrough else null
                        )
                        if (!comment.user?.banners.isNullOrEmpty()) {
                            Spacer(Modifier.width(4.dp))
                            UserBadges(comment.user)
                        }
                        Text(" · ${Fmt.timeAgo(comment.commentDate)}", color = tv.dimmed, fontSize = (11 * uiScale).sp)
                    }
                    Spacer(Modifier.height(4.dp))
                    BbCodeView(html = comment.messageParsed, bbcode = comment.message)
                }
            }
            item { PaginationBar(pagination, onPage = { page = it }) }
            item {
                Block(title = "Bình luận") {
                    Column(Modifier.padding(10.dp)) {
                        TvTextField(
                            value = commentText,
                            onValueChange = { commentText = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = "Nội dung bình luận…",
                            minHeight = 90.dp
                        )
                        Spacer(Modifier.height(8.dp))
                        TvButton(
                            "Gửi bình luận",
                            onClick = {
                                if (commentText.isBlank() || busy) return@TvButton
                                scope.launch {
                                    busy = true
                                    try {
                                        graph.api.createProfilePostComment(p.profilePostId, commentText)
                                        commentText = ""
                                        reload++
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        toast(context, e.message ?: "Bình luận thất bại.")
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            enabled = !busy,
                            small = true
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfilePostRow(
    post: ProfilePost,
    onOpenUser: (Long) -> Unit,
    onComment: () -> Unit,
    onOpenPost: () -> Unit
) {
    val tv = tvColors()
    val uiScale = LocalUiScale.current
    val banned = rememberBannedMark(post.userId, post.user)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenPost() }
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(user = post.user, size = 34.dp, onClick = if (post.userId > 0) ({ onOpenUser(post.userId) }) else null)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    post.username,
                    color = tv.link,
                    fontSize = (14 * uiScale).sp,
                    fontWeight = FontWeight.Medium,
                    textDecoration = if (banned) TextDecoration.LineThrough else null
                )
                Text(Fmt.timeAgo(post.postDate), color = tv.dimmed, fontSize = (11 * uiScale).sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        BbCodeView(html = post.messageParsed, bbcode = post.message)
        post.latestComments.forEach { comment ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .background(tv.surfaceQuote, RoundedCornerShape(3.dp))
                    .padding(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Avatar(user = comment.user, size = 22.dp, onClick = if (comment.userId > 0) ({ onOpenUser(comment.userId) }) else null)
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f)) {
                    val commentBanned = rememberBannedMark(comment.userId, comment.user)
                    Text(
                        comment.username,
                        color = tv.link,
                        fontSize = (12 * uiScale).sp,
                        fontWeight = FontWeight.Medium,
                        textDecoration = if (commentBanned) TextDecoration.LineThrough else null
                    )
                    BbCodeView(html = comment.messageParsed, bbcode = comment.message)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${post.commentCount} bình luận",
                color = tv.dimmed,
                fontSize = (12 * uiScale).sp,
                modifier = Modifier.clickable { onOpenPost() }
            )
            Spacer(Modifier.weight(1f))
            Text(
                "Bình luận",
                color = tv.link,
                fontSize = (12 * uiScale).sp,
                modifier = Modifier.clickable { onComment() }.padding(4.dp)
            )
        }
    }
}

@Composable
private fun StatCell(label: String, value: String) {
    val tv = tvColors()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = tv.text, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        Text(label, color = tv.dimmed, fontSize = 11.sp)
    }
}
