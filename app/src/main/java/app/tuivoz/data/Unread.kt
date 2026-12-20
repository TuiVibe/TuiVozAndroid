/** First-unread-post resolver, port of TuiVoz web lib/unread.js. */
package app.tuivoz.data

import app.tuivoz.core.Post
import app.tuivoz.core.Thread
import app.tuivoz.core.obj
import kotlinx.coroutines.CancellationException

data class UnreadTarget(val page: Int, val postId: Long?)

private const val END_WALK = 3

suspend fun resolveUnread(thread: Thread, fetchPostPage: suspend (Int) -> List<Post>): UnreadTarget? {
    val readDate = thread.visitorReadDate
    if (readDate <= 0L) return UnreadTarget(1, null)
    val lastPage = thread.lastPage
    if (lastPage <= 1) return UnreadTarget(1, null)

    var found: UnreadTarget? = null
    var page = lastPage
    var bracketed = false
    var walked = 0
    while (walked < END_WALK && page >= 1) {
        val posts = try {
            fetchPostPage(page)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return found
        }
        if (posts.isEmpty()) return found
        val firstUnread = posts.firstOrNull { it.postDate > readDate }
        if (firstUnread == null) {
            bracketed = true
            break
        }
        found = UnreadTarget(page, firstUnread.postId)
        if (page == 1 || posts.first().postDate <= readDate) return found
        walked += 1
        page -= 1
    }
    if (found == null) return null
    if (bracketed) return found

    var lo = 1
    var hi = page
    while (lo <= hi) {
        val mid = (lo + hi) / 2
        val posts = try {
            fetchPostPage(mid)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            break
        }
        if (posts.isEmpty()) break
        if (posts.first().postDate > readDate) {
            found = UnreadTarget(mid, posts.first().postId)
            hi = mid - 1
        } else {
            lo = mid + 1
        }
    }
    return found
}

/**
 * Last-read-post resolver for a fully read thread. Used when the thread has a
 * read marker so opening from the home screen continues at the post the user
 * stopped at instead of jumping to the latest post.
 */
suspend fun resolveLastRead(thread: Thread, fetchPostPage: suspend (Int) -> List<Post>): UnreadTarget? {
    val readDate = thread.visitorReadDate
    if (readDate <= 0L) return null
    val lastPage = thread.lastPage

    suspend fun lastReadOnPage(page: Int): UnreadTarget? {
        val posts = try {
            fetchPostPage(page)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        val lastRead = posts.lastOrNull { it.postDate <= readDate } ?: return null
        return UnreadTarget(page, lastRead.postId)
    }

    if (lastPage <= 1) return lastReadOnPage(1)
    lastReadOnPage(lastPage)?.let { return it }

    var lo = 1
    var hi = lastPage - 1
    var candidate = 0
    while (lo <= hi) {
        val mid = (lo + hi) / 2
        val posts = try {
            fetchPostPage(mid)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            break
        }
        if (posts.isEmpty()) break
        if (posts.first().postDate <= readDate) {
            candidate = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    return if (candidate > 0) lastReadOnPage(candidate) else null
}

/**
 * `/unread` target for a thread:
 * - never read: page 1 at the beginning;
 * - has unread posts: first unread post;
 * - fully read: last read post so reading continues where it stopped.
 */
suspend fun TuiVozApi.resolveUnreadTarget(threadId: Long): UnreadTarget {
    val meta = threadMeta(threadId)
    val thread = Thread.from(meta.obj("thread")) ?: return UnreadTarget(1, null)
    if (thread.visitorReadDate <= 0L) return UnreadTarget(1, null)
    if (thread.isUnread) {
        return resolveUnread(thread) { page -> Post.list(threadPosts(threadId, page)) }
            ?: UnreadTarget(1, null)
    }
    return resolveLastRead(thread) { page -> Post.list(threadPosts(threadId, page)) }
        ?: UnreadTarget(1, null)
}
