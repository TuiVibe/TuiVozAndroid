/** Shared API lookup/parsing helpers. */
package app.tuivoz.data

import app.tuivoz.core.User
import app.tuivoz.core.obj
import app.tuivoz.core.objList
import app.tuivoz.core.str
import org.json.JSONObject

suspend fun TuiVozApi.findUserByName(input: String): User {
    val username = input.trim().trimStart('@')
    if (username.isBlank()) throw IllegalStateException("Chưa nhập tên thành viên.")
    val found = findUser(username)
    return User.from(found.obj("exact"))
        ?: found.objList("recommendations").firstOrNull()?.let { User.from(it) }
        ?: found.objList("users").firstOrNull()?.let { User.from(it) }
        ?: throw IllegalStateException("Không tìm thấy thành viên.")
}

fun searchIdFrom(payload: JSONObject): Long? =
    payload.obj("search")?.str("search_id")?.toLongOrNull()
        ?: payload.str("search_id").toLongOrNull()

fun threadIdFrom(payload: JSONObject): Long? =
    payload.obj("thread")?.str("thread_id")?.toLongOrNull()
        ?: payload.str("thread_id").toLongOrNull()

fun conversationIdFrom(payload: JSONObject): Long? =
    payload.obj("conversation")?.str("conversation_id")?.toLongOrNull()
        ?: payload.str("conversation_id").toLongOrNull()
