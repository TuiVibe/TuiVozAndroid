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

private val lookupMemberUrlRe = Regex("members/(?:[^/.\\s]+\\.)?(\\d+)/?(?:\\?|$)")
private val lookupIdRe = Regex("^(\\d+)$")
private val lookupUsernameRe = Regex("^[^\\s/.]{2,40}$")

fun searchIdFrom(payload: JSONObject): Long? =
    payload.obj("search")?.str("search_id")?.toLongOrNull()
        ?: payload.str("search_id").toLongOrNull()

sealed interface ProfileInput {
    data class UserId(val id: Long) : ProfileInput
    data class Username(val name: String) : ProfileInput
}

fun parseProfileInput(raw: String): ProfileInput? {
    val input = raw.trim()
    if (input.isEmpty()) return null
    val urlMatch = lookupMemberUrlRe.find(input)
    if (urlMatch != null) return ProfileInput.UserId(urlMatch.groupValues[1].toLongOrNull() ?: return null)
    val idMatch = lookupIdRe.matchEntire(input)
    if (idMatch != null) return ProfileInput.UserId(idMatch.groupValues[1].toLongOrNull() ?: return null)
    val name = input.removePrefix("@").trimEnd('/')
    if (lookupUsernameRe.matches(name)) return ProfileInput.Username(name)
    return null
}

suspend fun TuiVozApi.resolveMimicUser(raw: String): User {
    val parsed = parseProfileInput(raw)
        ?: throw IllegalStateException("Link hồ sơ hoặc tên thành viên không hợp lệ.")
    val userId = when (parsed) {
        is ProfileInput.UserId -> parsed.id
        is ProfileInput.Username -> findUserByName(parsed.name).userId
    }
    val res = user(userId)
    return User.from(res.obj("user") ?: res)
        ?: throw IllegalStateException("Không tìm thấy thành viên.")
}

fun threadIdFrom(payload: JSONObject): Long? =
    payload.obj("thread")?.str("thread_id")?.toLongOrNull()
        ?: payload.str("thread_id").toLongOrNull()

fun conversationIdFrom(payload: JSONObject): Long? =
    payload.obj("conversation")?.str("conversation_id")?.toLongOrNull()
        ?: payload.str("conversation_id").toLongOrNull()
