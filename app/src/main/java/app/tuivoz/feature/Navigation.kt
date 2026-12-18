/** App navigation destinations. */
package app.tuivoz.feature

data class NavEntry(val id: Long, val screen: Screen)

sealed class Screen {
    data object Home : Screen()
    data class Forum(val nodeId: Long, val title: String = "") : Screen()
    data class SearchForum(val nodeId: Long, val title: String = "") : Screen()
    data object NewThreads : Screen()
    data class ThreadDetail(
        val threadId: Long,
        val page: Int = 1,
        val focusPostId: Long? = null,
        val unread: Boolean = false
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
