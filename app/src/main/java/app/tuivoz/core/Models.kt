/** Domain models parsed from v1 JSON. */
package app.tuivoz.core

import org.json.JSONObject

data class UserBadge(
    val text: String,
    val background: String,
    val color: String
)

data class User(
    val userId: Long,
    val username: String,
    val avatarUrls: Map<String, String>,
    val userTitle: String,
    val messageCount: Int,
    val reactionScore: Int,
    val registerDate: Long,
    val isBanned: Boolean,
    val canConverse: Boolean,
    val canPostProfile: Boolean,
    val signature: String,
    val banners: List<UserBadge> = emptyList(),
    val isStaff: Boolean = false,
    val canViewProfile: Boolean? = null,
    val canViewProfilePosts: Boolean? = null,
    val lastActivity: Long = 0L,
    val trophyPoints: Int = 0,
    val location: String = "",
    val canWarn: Boolean = false
) {
    val bestAvatar: String?
        get() = avatarUrls["m"] ?: avatarUrls["s"] ?: avatarUrls["l"] ?: avatarUrls["o"] ?: avatarUrls["h"] ?: avatarUrls.values.firstOrNull()

    /** Matches web bannedUsers.js: flags only mark "worth asking", error code decides. */
    val mayBeBanned: Boolean
        get() = !isStaff && canViewProfile == false && canViewProfilePosts == false

    companion object {
        fun from(o: JSONObject?): User? {
            if (o == null) return null
            val id = o.long("user_id")
            val name = o.str("username")
            if (id == 0L && name.isBlank()) return null
            return User(
                userId = id,
                username = name,
                avatarUrls = o.stringMap("avatar_urls"),
                userTitle = o.str("user_title"),
                messageCount = o.int("message_count"),
                reactionScore = o.int("reaction_score"),
                registerDate = o.long("register_date"),
                isBanned = o.bool("is_banned") || o.str("user_state") == "banned" || o.str("user_state") == "disabled",
                canConverse = o.bool("can_converse", true),
                canPostProfile = o.bool("can_post_profile"),
                signature = o.str("signature"),
                banners = o.objList("banners").mapNotNull { b ->
                    val text = b.str("text")
                    if (text.isBlank()) null else UserBadge(
                        text = text,
                        background = b.str("background"),
                        color = b.str("color")
                    )
                },
                isStaff = o.bool("is_staff"),
                canViewProfile = o.opt("can_view_profile") as? Boolean,
                canViewProfilePosts = o.opt("can_view_profile_posts") as? Boolean,
                lastActivity = o.long("last_activity"),
                trophyPoints = o.int("trophy_points"),
                location = o.str("location"),
                canWarn = o.bool("can_warn")
            )
        }

        fun parseList(o: JSONObject, key: String = "accounts"): List<User> =
            o.arr(key).toJsonObjectList().mapNotNull { from(it) }
    }
}

data class Thread(
    val threadId: Long,
    val title: String,
    val nodeId: Long,
    val forumTitle: String,
    val userId: Long,
    val username: String,
    val user: User?,
    val postDate: Long,
    val lastPostDate: Long,
    val lastPostUsername: String,
    val lastPostUserId: Long,
    val replyCount: Int,
    val viewCount: Int,
    val sticky: Boolean,
    val isUnread: Boolean,
    val visitorReadDate: Long,
    val isWatching: Boolean,
    val discussionOpen: Boolean,
    val canReply: Boolean,
    val canEdit: Boolean,
    val canDelete: Boolean,
    val prefixId: Int,
    val prefixTitle: String,
    val canModerate: Boolean = false
) {
    val lastPage: Int
        get() = maxOf(1, (replyCount + 20) / 20)

    companion object {
        fun from(o: JSONObject?): Thread? {
            if (o == null) return null
            val id = o.long("thread_id")
            if (id == 0L) return null
            val forum = o.obj("Forum") ?: o.obj("forum")
            val user = User.from(o.obj("User") ?: o.obj("user"))
            val prefix = o.obj("prefix") ?: o.obj("Prefix")
            return Thread(
                threadId = id,
                title = o.str("title"),
                nodeId = o.long("node_id").takeIf { it != 0L } ?: forum?.long("node_id") ?: 0L,
                forumTitle = forum?.str("title") ?: o.str("forum_title"),
                userId = o.long("user_id").takeIf { it != 0L } ?: user?.userId ?: 0L,
                username = o.str("username").ifBlank { user?.username ?: "" },
                user = user,
                postDate = o.long("post_date"),
                lastPostDate = o.long("last_post_date"),
                lastPostUsername = o.str("last_post_username"),
                lastPostUserId = o.long("last_post_user_id"),
                replyCount = o.int("reply_count"),
                viewCount = o.int("view_count"),
                sticky = o.bool("sticky"),
                isUnread = o.bool("is_unread"),
                visitorReadDate = o.long("visitor_read_date"),
                isWatching = o.bool("is_watching"),
                discussionOpen = o.bool("discussion_open", true),
                canReply = o.bool("can_reply", true),
                canEdit = o.bool("can_edit"),
                canDelete = o.bool("can_delete"),
                prefixId = prefix?.int("prefix_id") ?: o.int("prefix_id"),
                prefixTitle = prefix?.str("title") ?: o.str("prefix_title"),
                canModerate = o.bool("can_edit") || o.bool("can_lock_unlock") || o.bool("can_stick_unstick") ||
                    o.bool("can_move") || o.bool("can_soft_delete")
            )
        }

        fun list(o: JSONObject, key: String = "threads"): List<Thread> =
            o.arr(key).toJsonObjectList().mapNotNull { from(it) }
    }
}

data class Attachment(
    val attachmentId: Long,
    val filename: String,
    val fileSize: Long,
    val directUrl: String,
    val url: String,
    val thumbnailUrl: String,
    val width: Int,
    val height: Int,
    val isVideo: Boolean,
    val isAudio: Boolean
) {
    val isImage: Boolean
        get() = !isVideo && !isAudio && (thumbnailUrl.isNotBlank() || width > 0 || height > 0 ||
            IMAGE_EXTENSION.containsMatchIn(filename))

    companion object {
        private val IMAGE_EXTENSION = Regex("\\.(jpe?g|png|gif|webp|avif|bmp|svg)$", RegexOption.IGNORE_CASE)

        fun from(o: JSONObject): Attachment = Attachment(
            attachmentId = o.long("attachment_id"),
            filename = o.str("filename"),
            fileSize = o.long("file_size"),
            directUrl = o.str("direct_url"),
            url = o.str("url"),
            thumbnailUrl = o.str("thumbnail_url"),
            width = o.int("width"),
            height = o.int("height"),
            isVideo = o.bool("is_video"),
            isAudio = o.bool("is_audio")
        )
    }
}

data class Post(
    val postId: Long,
    val threadId: Long,
    val userId: Long,
    val username: String,
    val user: User?,
    val postDate: Long,
    val lastEditDate: Long,
    val message: String,
    val messageParsed: String,
    val position: Int,
    val reactionCounts: Map<String, Int>,
    val visitorReactionId: Int,
    val isBookmarked: Boolean,
    val canEdit: Boolean,
    val canSoftDelete: Boolean,
    val canReact: Boolean,
    val attachments: List<Attachment>
) {
    companion object {
        fun from(o: JSONObject?): Post? {
            if (o == null) return null
            val id = o.long("post_id")
            if (id == 0L) return null
            val user = User.from(o.obj("User") ?: o.obj("user"))
            return Post(
                postId = id,
                threadId = o.long("thread_id"),
                userId = o.long("user_id").takeIf { it != 0L } ?: user?.userId ?: 0L,
                username = o.str("username").ifBlank { user?.username ?: "" },
                user = user,
                postDate = o.long("post_date"),
                lastEditDate = o.long("last_edit_date"),
                message = o.str("message"),
                messageParsed = o.str("message_parsed"),
                position = o.int("position"),
                reactionCounts = o.intMap("reaction_counts"),
                visitorReactionId = o.int("visitor_reaction_id"),
                isBookmarked = o.bool("is_bookmarked"),
                canEdit = o.bool("can_edit"),
                canSoftDelete = o.bool("can_soft_delete"),
                canReact = o.bool("can_react", true),
                attachments = o.objList("Attachments").map { Attachment.from(it) }
            )
        }

        fun list(o: JSONObject, key: String = "posts"): List<Post> =
            o.arr(key).toJsonObjectList().mapNotNull { from(it) }
    }
}

data class Node(
    val nodeId: Long,
    val title: String,
    val description: String,
    val nodeTypeId: String,
    val displayInList: Boolean,
    val discussionCount: Int,
    val messageCount: Int,
    val lastPostDate: Long,
    val lastThreadId: Long,
    val lastPostId: Long = 0L,
    val lastThreadTitle: String,
    val lastPostUsername: String,
    val lastPostUserId: Long,
    val isUnread: Boolean = false
) {
    val isSearchForum: Boolean get() = nodeTypeId == "SearchForum"
    val isCategory: Boolean get() = nodeTypeId == "Category"

    companion object {
        fun from(o: JSONObject): Node {
            val data = o.obj("type_data") ?: JSONObject()
            return Node(
                nodeId = o.long("node_id"),
                title = o.str("title"),
                description = o.str("description"),
                nodeTypeId = o.str("node_type_id"),
                displayInList = o.bool("display_in_list", true),
                discussionCount = data.int("discussion_count"),
                messageCount = data.int("message_count"),
                lastPostDate = data.long("last_post_date"),
                lastThreadId = data.long("last_thread_id"),
                lastPostId = data.long("last_post_id"),
                lastThreadTitle = data.str("last_thread_title"),
                lastPostUsername = data.str("last_post_username"),
                lastPostUserId = data.long("last_post_user_id"),
                isUnread = data.bool("is_unread")
            )
        }
    }
}

data class NodeCatalog(
    val nodes: List<Node>,
    val treeMap: Map<String, List<Long>>
) {
    val byId: Map<Long, Node> by lazy { nodes.associateBy { it.nodeId } }

    fun children(parentId: Long, visibleOnly: Boolean = true): List<Node> =
        (treeMap[parentId.toString()] ?: emptyList())
            .mapNotNull { byId[it] }
            .filter { !visibleOnly || it.displayInList }

    companion object {
        fun from(o: JSONObject): NodeCatalog {
            val nodes = o.objList("nodes").map { Node.from(it) }
            val map = LinkedHashMap<String, List<Long>>()
            val tree = o.obj("tree_map")
            if (tree != null) {
                val keys = tree.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    map[key] = tree.arr(key).let { arr ->
                        val ids = ArrayList<Long>(arr.length())
                        for (i in 0 until arr.length()) ids.add(arr.optLong(i))
                        ids
                    }
                }
            }
            return NodeCatalog(nodes, map)
        }
    }
}

data class Smilie(
    val title: String,
    val imageUrl: String,
    val imageUrl2x: String,
    val width: Int,
    val height: Int,
    val codes: List<String>
) {
    companion object {
        fun list(o: JSONObject): List<Smilie> = o.objList("smilies").map { s ->
            Smilie(
                title = s.str("title"),
                imageUrl = s.str("image_url"),
                imageUrl2x = s.str("image_url_2x"),
                width = s.int("width", 24),
                height = s.int("height", 24),
                codes = s.strList("codes")
            )
        }
    }
}

data class Reaction(
    val reactionId: Int,
    val title: String,
    val imageUrl: String,
    val active: Boolean
) {
    companion object {
        fun list(o: JSONObject): List<Reaction> = o.objList("reactions").map {
            Reaction(
                reactionId = it.int("reaction_id"),
                title = it.str("title"),
                imageUrl = it.str("image_url"),
                active = it.bool("active")
            )
        }
    }
}

data class Pagination(
    val currentPage: Int,
    val lastPage: Int,
    val total: Int,
    val perPage: Int
) {
    companion object {
        fun from(o: JSONObject?): Pagination = Pagination(
            currentPage = o?.int("current_page")?.takeIf { it > 0 } ?: 1,
            lastPage = o?.int("last_page")?.takeIf { it > 0 } ?: 1,
            total = o?.int("total") ?: 0,
            perPage = o?.int("per_page") ?: 20
        )
    }
}

data class Alert(
    val alertId: Long,
    val userId: Long,
    val username: String,
    val user: User?,
    val contentType: String,
    val contentId: Long,
    val contentTitle: String,
    val contentAction: String,
    val eventDate: Long,
    val readDate: Long,
    val alertUrl: String,
    val alertText: String = "",
    val reactionTitle: String = "",
    val action: String = ""
) {
    val isUnread: Boolean get() = readDate == 0L

    companion object {
        fun from(o: JSONObject): Alert {
            val user = User.from(o.obj("User") ?: o.obj("user"))
            return Alert(
                alertId = o.long("alert_id"),
                userId = o.long("user_id").takeIf { it != 0L } ?: user?.userId ?: 0L,
                username = o.str("username").ifBlank { user?.username ?: "" },
                user = user,
                contentType = o.str("content_type"),
                contentId = o.long("content_id"),
                contentTitle = o.str("content_title"),
                contentAction = o.str("content_action"),
                eventDate = o.long("event_date"),
                readDate = o.long("read_date"),
                alertUrl = o.str("alert_url"),
                alertText = o.str("alert_text"),
                reactionTitle = o.str("reaction_title"),
                action = o.str("action")
            )
        }
    }
}

data class Conversation(
    val conversationId: Long,
    val title: String,
    val userId: Long,
    val username: String,
    val starter: User?,
    val recipients: Map<String, String>,
    val replyCount: Int,
    val lastMessageDate: Long,
    val isUnread: Boolean,
    val canReply: Boolean
) {
    val otherNames: String
        get() = recipients.filterKeys { it != userId.toString() }.values.joinToString(", ").ifBlank { username }

    companion object {
        fun from(o: JSONObject?): Conversation? {
            if (o == null) return null
            val id = o.long("conversation_id")
            if (id == 0L) return null
            val starter = User.from(o.obj("Starter") ?: o.obj("starter") ?: o.obj("User"))
            return Conversation(
                conversationId = id,
                title = o.str("title"),
                userId = o.long("user_id").takeIf { it != 0L } ?: starter?.userId ?: 0L,
                username = o.str("username").ifBlank { starter?.username ?: "" },
                starter = starter,
                recipients = o.stringMap("recipients"),
                replyCount = o.int("reply_count"),
                lastMessageDate = o.long("last_message_date"),
                isUnread = o.bool("is_unread"),
                canReply = o.bool("can_reply", true)
            )
        }
    }
}

data class ConversationMessage(
    val messageId: Long,
    val conversationId: Long,
    val userId: Long,
    val username: String,
    val user: User?,
    val message: String,
    val messageParsed: String,
    val messageDate: Long,
    val lastEditDate: Long,
    val canEdit: Boolean,
    val attachments: List<Attachment>
) {
    companion object {
        fun from(o: JSONObject?): ConversationMessage? {
            if (o == null) return null
            val id = o.long("message_id")
            if (id == 0L) return null
            val user = User.from(o.obj("User") ?: o.obj("user"))
            return ConversationMessage(
                messageId = id,
                conversationId = o.long("conversation_id"),
                userId = o.long("user_id").takeIf { it != 0L } ?: user?.userId ?: 0L,
                username = o.str("username").ifBlank { user?.username ?: "" },
                user = user,
                message = o.str("message"),
                messageParsed = o.str("message_parsed"),
                messageDate = o.long("message_date"),
                lastEditDate = o.long("last_edit_date"),
                canEdit = o.bool("can_edit"),
                attachments = o.objList("Attachments").map { Attachment.from(it) }
            )
        }
    }
}

data class ProfilePost(
    val profilePostId: Long,
    val userId: Long,
    val username: String,
    val user: User?,
    val message: String,
    val messageParsed: String,
    val postDate: Long,
    val commentCount: Int,
    val latestComments: List<ProfilePostComment>,
    val canComment: Boolean
) {
    companion object {
        fun from(o: JSONObject?): ProfilePost? {
            if (o == null) return null
            val id = o.long("profile_post_id")
            if (id == 0L) return null
            val user = User.from(o.obj("User") ?: o.obj("user"))
            return ProfilePost(
                profilePostId = id,
                userId = o.long("user_id").takeIf { it != 0L } ?: user?.userId ?: 0L,
                username = o.str("username").ifBlank { user?.username ?: "" },
                user = user,
                message = o.str("message"),
                messageParsed = o.str("message_parsed"),
                postDate = o.long("post_date"),
                commentCount = o.int("comment_count"),
                latestComments = parseLatestComments(o),
                canComment = o.bool("can_comment", true)
            )
        }

        private fun parseLatestComments(o: JSONObject): List<ProfilePostComment> {
            val key = when {
                o.has("LatestComments") && !o.isNull("LatestComments") -> "LatestComments"
                o.has("latest_comments") && !o.isNull("latest_comments") -> "latest_comments"
                else -> return emptyList()
            }
            val array = o.optJSONArray(key)
            if (array != null) return array.toJsonObjectList().mapNotNull { ProfilePostComment.from(it) }
            val obj = o.optJSONObject(key) ?: return emptyList()
            val list = ArrayList<ProfilePostComment>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                obj.optJSONObject(keys.next())?.let { c -> ProfilePostComment.from(c)?.let { list.add(it) } }
            }
            return list
        }
    }
}

data class ProfilePostComment(
    val commentId: Long,
    val profilePostId: Long,
    val userId: Long,
    val username: String,
    val user: User?,
    val message: String,
    val messageParsed: String,
    val commentDate: Long
) {
    companion object {
        fun from(o: JSONObject?): ProfilePostComment? {
            if (o == null) return null
            val id = o.long("profile_post_comment_id").takeIf { it != 0L } ?: o.long("comment_id")
            if (id == 0L) return null
            val user = User.from(o.obj("User") ?: o.obj("user"))
            return ProfilePostComment(
                commentId = id,
                profilePostId = o.long("profile_post_id"),
                userId = o.long("user_id").takeIf { it != 0L } ?: user?.userId ?: 0L,
                username = o.str("username").ifBlank { user?.username ?: "" },
                user = user,
                message = o.str("message"),
                messageParsed = o.str("message_parsed"),
                commentDate = o.long("comment_date").takeIf { it != 0L } ?: o.long("post_date")
            )
        }
    }
}

data class ReactionUser(
    val userId: Long,
    val username: String,
    val reactionId: Int,
    val reactionTitle: String,
    val avatarUrl: String
)

data class ReactorStrip(
    val loading: Boolean,
    val users: List<ReactionUser>
)

data class SearchResultRow(
    val post: Post,
    val thread: Thread?
)
