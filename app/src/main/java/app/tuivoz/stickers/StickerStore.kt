/** Persistent sticker album/recent store. */
package app.tuivoz.stickers

import android.content.Context
import app.tuivoz.core.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

class StickerStore(context: Context) {
    private val prefs = Prefs(context)
    private val albumsKey = "stickers_albums_v1"
    private val recentKey = "stickers_recent_v1"

    private val _albums = MutableStateFlow(loadAlbums())
    val albums: StateFlow<List<StickerAlbum>> = _albums

    private val _recent = MutableStateFlow(loadRecent())
    val recent: StateFlow<List<StickerImage>> = _recent

    private fun loadAlbums(): List<StickerAlbum> {
        val raw = prefs.getString(albumsKey)
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val out = ArrayList<StickerAlbum>()
            for (i in 0 until array.length()) {
                StickerRules.normalizeAlbum(array.optJSONObject(i))?.let { out.add(it) }
                if (out.size >= StickerRules.MAX_ALBUMS) break
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadRecent(): List<StickerImage> {
        val raw = prefs.getString(recentKey)
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val out = ArrayList<StickerImage>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                StickerRules.normalizeImage(item)?.let { out.add(it) }
                if (out.size >= StickerRules.MAX_RECENT) break
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveAlbums(list: List<StickerAlbum>): List<StickerAlbum> {
        val clean = list.mapNotNull { StickerRules.normalizeAlbum(StickerRules.toJson(it)) }.take(StickerRules.MAX_ALBUMS)
        val array = JSONArray()
        clean.forEach { array.put(StickerRules.toJson(it)) }
        prefs.putString(albumsKey, array.toString())
        _albums.value = clean
        return clean
    }

    private fun saveRecent(list: List<StickerImage>): List<StickerImage> {
        val clean = list.mapNotNull { StickerRules.normalizeImage(StickerRules.toJson(it)) }.take(StickerRules.MAX_RECENT)
        val array = JSONArray()
        clean.forEach { array.put(StickerRules.toJson(it)) }
        prefs.putString(recentKey, array.toString())
        _recent.value = clean
        return clean
    }

    fun addAlbum(album: StickerAlbum): StickerAlbum? {
        val clean = StickerRules.normalizeAlbum(StickerRules.toJson(album)) ?: return null
        val current = _albums.value
        if (current.size >= StickerRules.MAX_ALBUMS) return null
        saveAlbums(current + clean)
        return clean
    }

    fun updateAlbum(album: StickerAlbum) {
        saveAlbums(_albums.value.map { if (it.id == album.id) album else it })
    }

    fun renameAlbum(id: String, name: String) {
        val clean = name.replace(Regex("\\s+"), " ").trim().take(StickerRules.MAX_NAME)
        if (clean.isEmpty()) return
        updateAlbumOrIgnore(id) { it.copy(name = clean) }
    }

    private fun updateAlbumOrIgnore(id: String, transform: (StickerAlbum) -> StickerAlbum) {
        val album = _albums.value.firstOrNull { it.id == id } ?: return
        saveAlbums(_albums.value.map { if (it.id == id) transform(album) else it })
    }

    fun setAlbumImages(id: String, images: List<StickerImage>) {
        val clean = images.mapNotNull { StickerRules.normalizeImage(StickerRules.toJson(it)) }
        if (clean.isEmpty()) return
        updateAlbumOrIgnore(id) { it.copy(images = clean, preview = clean.first().base64 ?: clean.first().url) }
    }

    fun replaceAlbumImage(oldUrl: String, url: String, deleteUrl: String?) {
        val current = _albums.value
        var changed = false
        val next = current.map { album ->
            val index = album.images.indexOfFirst { it.url == oldUrl }
            if (index < 0) return@map album
            changed = true
            val images = album.images.toMutableList()
            images[index] = images[index].copy(url = url, deleteUrl = deleteUrl)
            album.copy(images = images, preview = if (album.preview == oldUrl || album.preview == album.images[index].base64) (images[index].base64 ?: url) else album.preview)
        }
        if (changed) saveAlbums(next)
    }

    fun removeAlbum(id: String) = saveAlbums(_albums.value.filterNot { it.id == id })

    fun removeAlbums(ids: Set<String>) = saveAlbums(_albums.value.filterNot { it.id in ids })

    fun moveAlbum(id: String, toIndex: Int) {
        val list = _albums.value.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return
        val item = list.removeAt(from)
        list.add(toIndex.coerceIn(0, list.size), item)
        saveAlbums(list)
    }

    fun addRecent(url: String, base64: String? = null): List<StickerImage> {
        val image = StickerRules.normalizeImage(JSONObject().put("url", url).apply { if (base64 != null) put("base64", base64) })
            ?: return _recent.value
        val next = listOf(image) + _recent.value.filterNot { it.url == image.url }
        return saveRecent(next)
    }

    fun removeRecent(url: String) = saveRecent(_recent.value.filterNot { it.url == url })

    fun clearRecent() = saveRecent(emptyList())

    fun restoreAlbums(list: List<StickerAlbum>, addOnly: Boolean) {
        if (!addOnly) {
            saveAlbums(list)
            return
        }
        val ids = _albums.value.map { it.id }.toSet()
        saveAlbums(_albums.value + list.filterNot { it.id in ids })
    }

    fun restoreRecent(list: List<StickerImage>, addOnly: Boolean) {
        if (!addOnly) {
            saveRecent(list)
            return
        }
        val urls = _recent.value.map { it.url }.toSet()
        saveRecent(_recent.value + list.filterNot { it.url in urls })
    }
}
