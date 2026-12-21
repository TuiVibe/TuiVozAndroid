/** Resolves topbar shortcut links to in-app screens, mirroring TuiVoz web routes. */
package app.tuivoz.feature

import android.net.Uri
import app.tuivoz.core.Pagination
import app.tuivoz.core.Post
import app.tuivoz.core.Prefs
import app.tuivoz.core.ConversationMessage
import app.tuivoz.core.int
import app.tuivoz.core.long
import app.tuivoz.core.obj
import app.tuivoz.data.TuiVozApi
import kotlinx.coroutines.CancellationException

sealed interface NavTarget {
    data class InApp(val screen: Screen, val reset: Boolean = false) : NavTarget
    data class External(val url: String) : NavTarget
    data object Login : NavTarget
}

private val navPageSegRe = Regex("^page-(\\d+)$")
private val navPostSegRe = Regex("^post-(\\d+)$")
private val navFragmentPostRe = Regex("post-(\\d+)")

private fun idFromSegment(segment: String): Long = segment.substringAfterLast('.').toLongOrNull() ?: segment.toLongOrNull() ?: 0L

private fun joinUrl(base: String, raw: String): String {
    val clean = raw.trim()
    return when {
        clean.startsWith("http://") || clean.startsWith("https://") -> clean
        clean.startsWith("//") -> "https:$clean"
        clean.startsWith("/") -> base.trimEnd('/') + clean
        else -> base.trimEnd('/') + "/" + clean
    }
}

private suspend fun postLocationTarget(api: TuiVozApi, postId: Long, focusPostId: Long, fallback: String): NavTarget {
    return try {
        val res = api.post(postId)
        val obj = res.obj("post") ?: res
        val post = Post.from(obj)
        val threadId = post?.threadId?.takeIf { it > 0L }
            ?: obj.obj("Thread")?.long("thread_id")?.takeIf { it > 0L }
            ?: obj.obj("thread")?.long("thread_id")?.takeIf { it > 0L }
            ?: 0L
        if (threadId <= 0L) return NavTarget.External(fallback)
        val perPage = try {
            Pagination.from(api.thread(threadId, 1).obj("pagination")).perPage.takeIf { it > 0 } ?: 20
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            20
        }
        val position = post?.position?.takeIf { it >= 0 } ?: obj.int("position")
        val page = (position / perPage) + 1
        NavTarget.InApp(Screen.ThreadDetail(threadId, maxOf(1, page), focusPostId))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        NavTarget.External(fallback)
    }
}

private suspend fun profileCommentTarget(api: TuiVozApi, commentId: Long): NavTarget {
    return try {
        val res = api.profilePostComment(commentId)
        val postId = res.obj("comment")?.long("profile_post_id")?.takeIf { it > 0L }
            ?: res.obj("profile_post_comment")?.long("profile_post_id")?.takeIf { it > 0L }
            ?: res.long("profile_post_id").takeIf { it > 0L }
        if (postId != null) NavTarget.InApp(Screen.ProfilePostDetail(postId)) else NavTarget.InApp(Screen.Alerts, reset = true)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        NavTarget.InApp(Screen.Alerts, reset = true)
    }
}

private suspend fun conversationMessageTarget(api: TuiVozApi, messageId: Long): NavTarget {
    return try {
        val res = api.conversationMessage(messageId)
        val obj = res.obj("message") ?: res
        val conversationId = ConversationMessage.from(obj)?.conversationId?.takeIf { it > 0L }
            ?: obj.long("conversation_id").takeIf { it > 0L }
        if (conversationId != null) NavTarget.InApp(Screen.ConversationDetail(conversationId))
        else NavTarget.InApp(Screen.Dms, reset = true)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        NavTarget.InApp(Screen.Dms, reset = true)
    }
}

suspend fun resolveNavTarget(api: TuiVozApi, rawUrl: String): NavTarget {
    if (rawUrl.isBlank()) return NavTarget.InApp(Screen.Home)
    val base = api.baseUrl.trimEnd('/')
    val absolute = joinUrl(base, rawUrl)
    val uri = Uri.parse(absolute)
    val hosts = setOfNotNull(
        Uri.parse(base).host,
        Uri.parse(Prefs.DEFAULT_BASE_URL).host,
        "voz.vn",
        "www.voz.vn"
    )
    val host = uri.host.orEmpty()
    if (host.isNotEmpty() && host !in hosts) return NavTarget.External(absolute)

    val segments = uri.pathSegments.filter { it.isNotEmpty() }.toMutableList()
    if (segments.firstOrNull()?.equals("forum", ignoreCase = true) == true) segments.removeAt(0)
    var page = 1
    var pageFromPath = false
    uri.getQueryParameter("page")?.toIntOrNull()?.takeIf { it > 0 }?.let {
        page = it
        pageFromPath = true
    }
    val pageIndex = segments.indexOfFirst { navPageSegRe.matches(it) }
    if (pageIndex >= 0) {
        navPageSegRe.matchEntire(segments[pageIndex])?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.coerceAtLeast(1)?.let { page = it }
        pageFromPath = true
        segments.removeAt(pageIndex)
    }
    var pathPostId: Long? = null
    val postIndex = segments.indexOfFirst { navPostSegRe.matches(it) }
    if (postIndex >= 0) {
        pathPostId = navPostSegRe.matchEntire(segments[postIndex])?.groupValues?.getOrNull(1)?.toLongOrNull()
        segments.removeAt(postIndex)
    }
    val fragmentPostId = navFragmentPostRe
        .find(uri.fragment.orEmpty())?.groupValues?.getOrNull(1)?.toLongOrNull()
    val queryPostId = uri.getQueryParameter("post")?.toLongOrNull()

    val head = segments.getOrNull(0).orEmpty()
    val second = segments.getOrNull(1).orEmpty()
    val third = segments.getOrNull(2).orEmpty()
    val id = idFromSegment(second)

    return when {
        head.isEmpty() -> NavTarget.InApp(Screen.Home, reset = true)
        head == "p" && second.toLongOrNull() != null -> {
            val postId = second.toLong()
            postLocationTarget(api, postId, postId, absolute)
        }
        (head == "post" || head == "posts") && second.toLongOrNull() != null -> {
            val postId = second.toLong()
            postLocationTarget(api, postId, postId, absolute)
        }
        head == "goto" && second == "post" -> {
            val postId = uri.getQueryParameter("id")?.toLongOrNull()
                ?: return NavTarget.External(absolute)
            postLocationTarget(api, postId, postId, absolute)
        }
        head == "f" && third == "post-thread" && id > 0L -> NavTarget.InApp(Screen.ComposeThread(id))
        head == "f" && id > 0L -> NavTarget.InApp(Screen.Forum(id))
        head == "s" && id > 0L -> NavTarget.InApp(Screen.SearchForum(id))
        head == "t" && id > 0L -> {
            if (third == "unread") {
                NavTarget.InApp(Screen.ThreadDetail(id, 1, null, unread = true))
            } else {
                val focus = pathPostId ?: fragmentPostId ?: queryPostId
                when {
                    focus != null && !pageFromPath -> {
                        val target = postLocationTarget(api, focus, focus, absolute)
                        if (target is NavTarget.External) NavTarget.InApp(Screen.ThreadDetail(id, page, focus)) else target
                    }
                    else -> NavTarget.InApp(Screen.ThreadDetail(id, page, focus))
                }
            }
        }
        head == "new" -> NavTarget.InApp(Screen.NewThreads, reset = true)
        head == "search" -> {
            val searchId = uri.getQueryParameter("id")?.toLongOrNull()
                ?: uri.getQueryParameter("search_id")?.toLongOrNull()
            if (searchId != null) {
                NavTarget.InApp(
                    Screen.SearchResults(
                        searchId = searchId,
                        query = uri.getQueryParameter("q").orEmpty(),
                        member = uri.getQueryParameter("member").orEmpty()
                    )
                )
            } else {
                NavTarget.InApp(Screen.Search, reset = true)
            }
        }
        head == "direct-messages" || head == "dm" -> {
            when {
                second == "replies" && third.toLongOrNull() != null ->
                    conversationMessageTarget(api, third.toLong())
                second.toLongOrNull() != null -> NavTarget.InApp(Screen.ConversationDetail(second.toLong()))
                id > 0L && second.isNotEmpty() -> NavTarget.InApp(Screen.ConversationDetail(id))
                else -> NavTarget.InApp(Screen.Dms, reset = true)
            }
        }
        head == "alerts" -> NavTarget.InApp(Screen.Alerts, reset = true)
        head == "bookmarks" -> NavTarget.InApp(Screen.Bookmarks, reset = true)
        head == "watched" -> NavTarget.InApp(Screen.Watched, reset = true)
        head == "u" && id > 0L -> NavTarget.InApp(Screen.UserProfile(id))
        head == "pp" && second.toLongOrNull() != null -> NavTarget.InApp(Screen.ProfilePostDetail(second.toLong()))
        head == "profile-posts" && second == "comments" && third.toLongOrNull() != null ->
            profileCommentTarget(api, third.toLong())
        head == "profile-posts" && second.toLongOrNull() != null ->
            NavTarget.InApp(Screen.ProfilePostDetail(second.toLong()))
        head == "cai-dat-tuivoz" || head == "cai-dat" -> NavTarget.InApp(Screen.Settings, reset = true)
        head == "login" || head == "oauth-callback" -> NavTarget.Login
        head == "forum" && second == "login" -> NavTarget.InApp(Screen.ForumLogin)
        else -> NavTarget.External(absolute)
    }
}
