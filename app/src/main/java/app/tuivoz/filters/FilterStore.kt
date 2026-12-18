/** Persistent filter store. */
package app.tuivoz.filters

import android.content.Context
import app.tuivoz.core.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray

class FilterStore(context: Context) {
    private val prefs = Prefs(context)
    private val key = "filters_v1"
    private val _filters = MutableStateFlow(load())
    val filters: StateFlow<List<UserFilter>> = _filters

    private fun load(): List<UserFilter> {
        val raw = prefs.getString(key)
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val seen = HashSet<String>()
            val out = ArrayList<UserFilter>()
            for (i in 0 until array.length()) {
                val f = FilterEngine.normalizeFilter(array.optJSONObject(i)) ?: continue
                if (seen.add(f.id)) out.add(f)
                if (out.size >= 200) break
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(list: List<UserFilter>): List<UserFilter> {
        val clean = list.mapNotNull { FilterEngine.normalizeFilter(FilterEngine.toJson(it)) }.take(200)
        val array = JSONArray()
        clean.forEach { array.put(FilterEngine.toJson(it)) }
        prefs.putString(key, array.toString())
        _filters.value = clean
        return clean
    }

    fun add(filter: UserFilter): UserFilter? {
        val current = _filters.value
        if (current.size >= 200) return null
        val normalized = FilterEngine.normalizeFilter(FilterEngine.toJson(filter)) ?: return null
        save(current + normalized)
        return normalized
    }

    fun update(filter: UserFilter) {
        save(_filters.value.map { if (it.id == filter.id) filter else it })
    }

    fun remove(id: String) = save(_filters.value.filterNot { it.id == id })

    fun setEnabled(id: String, enabled: Boolean) {
        save(_filters.value.map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    fun move(id: String, toIndex: Int) {
        val list = _filters.value.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return
        val item = list.removeAt(from)
        list.add(toIndex.coerceIn(0, list.size), item)
        save(list)
    }

    fun restore(list: List<UserFilter>, addOnly: Boolean) {
        val incoming = list.mapNotNull { FilterEngine.normalizeFilter(FilterEngine.toJson(it)) }
        if (!addOnly) {
            save(incoming)
            return
        }
        val ids = _filters.value.map { it.id }.toSet()
        save(_filters.value + incoming.filterNot { it.id in ids })
    }
}
