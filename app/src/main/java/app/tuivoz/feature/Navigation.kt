/** App navigation destinations. */
package app.tuivoz.feature

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf

data class NavEntry(val id: Long, val screen: Screen)

val LocalScreenReady = staticCompositionLocalOf<() -> Unit> { {} }

@Composable
fun ScreenReadyWhen(ready: Boolean) {
    val markReady = LocalScreenReady.current
    LaunchedEffect(ready) {
        if (ready) markReady()
    }
}

sealed class Screen {
    data object Home : Screen()
    data class Forum(val nodeId: Long, val title: String = "") : Screen()
    data class SearchForum(val nodeId: Long, val title: String = "") : Screen()
    data object NewThreads : Screen()
    data class ThreadDetail(
        val threadId: Long,
        val page: Int = 1,
        val focusPostId: Long? = null,
        val unread: Boolean = false,
        val resumeScrollOffset: Int = 0,
        val resumePostId: Long = 0L
    ) : Screen()
    data class ComposeThread(val nodeId: Long, val nodeTitle: String = "") : Screen()
    data object Search : Screen()
    data class SearchResults(val searchId: Long, val query: String, val member: String = "") : Screen()
    data object Alerts : Screen()
    data object Dms : Screen()
    data class ConversationDetail(val conversationId: Long) : Screen()
    data object Bookmarks : Screen()
    data object Watched : Screen()
    data class UserProfile(val userId: Long) : Screen()
    data class ProfilePostDetail(val profilePostId: Long) : Screen()
    data object Settings : Screen()
    data object ForumLogin : Screen()
}
