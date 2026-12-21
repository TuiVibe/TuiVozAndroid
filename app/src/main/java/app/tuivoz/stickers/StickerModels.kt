/** Sticker models and normalization (ports web lib/stickers.js). */
package app.tuivoz.stickers

import app.tuivoz.core.Fmt
import app.tuivoz.core.jsonOf
import app.tuivoz.core.objList
import app.tuivoz.core.str
import org.json.JSONArray
import org.json.JSONObject

data class StickerImage(
    val url: String,
    val base64: String? = null,
    val deleteUrl: String? = null
)

data class StickerAlbum(
    val id: String,
    val name: String,
    val type: String,
    val preview: String,
    val images: List<StickerImage>,
    val link: String? = null,
    val albumId: String? = null,
    val savedAt: String = ""
)

object StickerRules {
    private val dataImageRe = Regex("^data:image/(png|jpe?g|gif|webp|svg\\+xml);base64,", RegexOption.IGNORE_CASE)
    private val whitespaceRe = Regex("\\s+")
    private val albumIdRe = Regex("^[\\w-]{1,32}$")
    private val imgurAlbumUrlRe = Regex("imgur\\.com/a/(.+?)(?:[/?#]|$)", RegexOption.IGNORE_CASE)

    const val MAX_RECENT = 30
    const val MAX_ALBUMS = 100
    const val MAX_IMAGES = 500
    const val MAX_NAME = 60
    const val MAX_BASE64 = 20_000_000
    const val DEFAULT_CLIENT_ID = "66850c248e91c93"

    fun makeId(prefix: String = "a"): String =
        "$prefix${System.currentTimeMillis().toString(36)}${(10000..99999).random()}"

    fun normalizeUrl(value: String?): String? {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty()) return null
        if (dataImageRe.containsMatchIn(raw)) {
            return if (raw.length <= MAX_BASE64) raw else null
        }
        if (raw.length > 1000) return null
        return try {
            val uri = java.net.URI(raw)
            if (uri.scheme != "https") return null
            if (uri.userInfo != null) return null
            raw
        } catch (_: Exception) {
            null
        }
    }

    fun normalizeImage(raw: JSONObject?): StickerImage? {
        if (raw == null) return null
        val url = normalizeUrl(raw.str("url")) ?: return null
        val base64 = raw.str("base64").takeIf { Fmt.isDataImage(it) && it.length <= MAX_BASE64 }
        val deleteUrl = raw.str("deleteUrl").takeIf { it.startsWith("https://") }
        return StickerImage(url, base64, deleteUrl)
    }

    fun normalizeAlbum(raw: JSONObject?): StickerAlbum? {
        if (raw == null) return null
        val name = raw.str("name").replace(whitespaceRe, " ").trim().take(MAX_NAME)
        if (name.isEmpty()) return null
        val images = raw.objList("images").mapNotNull { normalizeImage(it) }.take(MAX_IMAGES)
        if (images.isEmpty()) return null
        val type = if (raw.str("type") == "pikvn") "pikvn" else "imgur"
        val id = raw.str("id").take(64).ifBlank { makeId() }
        val preview = raw.str("preview").takeIf { it.isNotBlank() } ?: images.first().base64 ?: images.first().url
        return StickerAlbum(
            id = id,
            name = name,
            type = type,
            preview = preview,
            images = images,
            link = if (type == "imgur") normalizeUrl(raw.str("link")) else null,
            albumId = if (type == "imgur") raw.str("albumId").takeIf { albumIdRe.matches(it) } else null,
            savedAt = raw.str("savedAt").ifBlank { System.currentTimeMillis().toString() }
        )
    }

    fun toJson(album: StickerAlbum): JSONObject {
        val images = JSONArray()
        album.images.forEach { img ->
            images.put(jsonOf("url" to img.url, "base64" to img.base64, "deleteUrl" to img.deleteUrl))
        }
        return jsonOf(
            "id" to album.id,
            "name" to album.name,
            "type" to album.type,
            "preview" to album.preview,
            "images" to images,
            "link" to album.link,
            "albumId" to album.albumId,
            "savedAt" to album.savedAt
        )
    }

    fun toJson(image: StickerImage): JSONObject =
        jsonOf("url" to image.url, "base64" to image.base64, "deleteUrl" to image.deleteUrl)

    fun parseAlbums(array: JSONArray?, max: Int = MAX_ALBUMS): List<StickerAlbum> {
        if (array == null) return emptyList()
        val out = ArrayList<StickerAlbum>()
        for (i in 0 until array.length()) {
            normalizeAlbum(array.optJSONObject(i))?.let { out.add(it) }
            if (out.size >= max) break
        }
        return out
    }

    fun parseImages(array: JSONArray?, max: Int = MAX_RECENT): List<StickerImage> {
        if (array == null) return emptyList()
        val out = ArrayList<StickerImage>()
        for (i in 0 until array.length()) {
            val item = array.opt(i)
            val obj = when (item) {
                is JSONObject -> item
                is String -> JSONObject().put("url", item)
                else -> null
            }
            normalizeImage(obj)?.let { out.add(it) }
            if (out.size >= max) break
        }
        return out
    }

    fun albumsToJsonArray(albums: List<StickerAlbum>): JSONArray {
        val array = JSONArray()
        albums.forEach { array.put(toJson(it)) }
        return array
    }

    fun imagesToJsonArray(images: List<StickerImage>): JSONArray {
        val array = JSONArray()
        images.forEach { array.put(toJson(it)) }
        return array
    }

    fun extractAlbumId(value: String?): String? {
        val match = imgurAlbumUrlRe.find(value.orEmpty()) ?: return null
        val path = match.groupValues[1]
        val parts = path.split("-")
        val candidate = if (parts.size > 1) parts.last() else path
        return candidate.takeIf { albumIdRe.matches(it) }
    }
}
