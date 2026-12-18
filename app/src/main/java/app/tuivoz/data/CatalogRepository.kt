/** Cached public catalogs (nodes, smilies, reactions). */
package app.tuivoz.data

import app.tuivoz.core.Prefs
import app.tuivoz.core.NodeCatalog
import app.tuivoz.core.Reaction
import app.tuivoz.core.Smilie
import org.json.JSONObject

class CatalogRepository(private val api: TuiVozApi, private val prefs: Prefs) {
    private val ttlMs = 24L * 60L * 60L * 1000L
    private var nodesMemory: NodeCatalog? = null
    private var smiliesMemory: List<Smilie>? = null
    private var reactionsMemory: List<Reaction>? = null

    private fun cacheKey(key: String): String = "catalog_${api.baseUrl.hashCode()}_$key"

    private fun readCached(key: String): JSONObject? {
        val raw = prefs.getString(cacheKey(key))
        if (raw.isBlank()) return null
        return try {
            val wrapper = JSONObject(raw)
            val t = wrapper.optLong("t")
            if (System.currentTimeMillis() - t > ttlMs) return null
            wrapper.optJSONObject("v")
        } catch (_: Exception) {
            null
        }
    }

    private fun storeCached(key: String, value: JSONObject) {
        try {
            prefs.putString(cacheKey(key), JSONObject().put("t", System.currentTimeMillis()).put("v", value).toString())
        } catch (_: Exception) { }
    }

    suspend fun nodes(force: Boolean = false): NodeCatalog {
        if (!force) nodesMemory?.let { return it }
        if (!force) readCached("nodes")?.let { cached ->
            val parsed = NodeCatalog.from(cached)
            nodesMemory = parsed
            return parsed
        }
        val fresh = api.nodes()
        storeCached("nodes", fresh)
        return NodeCatalog.from(fresh).also { nodesMemory = it }
    }

    suspend fun smilies(force: Boolean = false): List<Smilie> {
        if (!force) smiliesMemory?.let { return it }
        if (!force) readCached("smilies")?.let { cached ->
            val parsed = Smilie.list(cached)
            smiliesMemory = parsed
            return parsed
        }
        val fresh = api.smilies()
        storeCached("smilies", fresh)
        return Smilie.list(fresh).also { smiliesMemory = it }
    }

    suspend fun reactions(force: Boolean = false): List<Reaction> {
        if (!force) reactionsMemory?.let { return it }
        if (!force) readCached("reactions")?.let { cached ->
            val parsed = Reaction.list(cached)
            reactionsMemory = parsed
            return parsed
        }
        val fresh = api.reactions()
        storeCached("reactions", fresh)
        return Reaction.list(fresh).also { reactionsMemory = it }
    }

    fun invalidate() {
        nodesMemory = null
        smiliesMemory = null
        reactionsMemory = null
    }
}
