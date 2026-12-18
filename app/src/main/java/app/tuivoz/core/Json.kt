/** JSON helpers for XenForo/v1 payloads. */
package app.tuivoz.core

import org.json.JSONArray
import org.json.JSONObject

fun JSONObject.str(key: String, default: String = ""): String {
    if (!has(key) || isNull(key)) return default
    val value = opt(key)
    return when (value) {
        null, JSONObject.NULL -> default
        is String -> value
        is JSONObject, is JSONArray -> value.toString()
        else -> value.toString()
    }
}

fun JSONObject.strOrNull(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val value = str(key)
    return value.ifBlank { null }
}

fun JSONObject.long(key: String, default: Long = 0L): Long {
    if (!has(key) || isNull(key)) return default
    return when (val value = opt(key)) {
        is Number -> value.toLong()
        is String -> value.trim().toLongOrNull() ?: default
        is Boolean -> if (value) 1L else 0L
        else -> default
    }
}

fun JSONObject.int(key: String, default: Int = 0): Int = long(key, default.toLong()).toInt()

fun JSONObject.double(key: String, default: Double = 0.0): Double {
    if (!has(key) || isNull(key)) return default
    return when (val value = opt(key)) {
        is Number -> value.toDouble()
        is String -> value.trim().toDoubleOrNull() ?: default
        else -> default
    }
}

fun JSONObject.bool(key: String, default: Boolean = false): Boolean {
    if (!has(key) || isNull(key)) return default
    return when (val value = opt(key)) {
        is Boolean -> value
        is Number -> value.toInt() != 0
        is String -> value.equals("true", true) || value == "1"
        else -> default
    }
}

fun JSONObject.obj(key: String): JSONObject? = if (has(key) && !isNull(key)) optJSONObject(key) else null

fun JSONObject.arr(key: String): JSONArray = if (has(key) && !isNull(key)) optJSONArray(key) ?: JSONArray() else JSONArray()

fun JSONObject.objList(key: String): List<JSONObject> {
    val array = arr(key)
    val out = ArrayList<JSONObject>(array.length())
    for (i in 0 until array.length()) {
        array.optJSONObject(i)?.let { out.add(it) }
    }
    return out
}

fun JSONObject.strList(key: String): List<String> {
    val array = arr(key)
    val out = ArrayList<String>(array.length())
    for (i in 0 until array.length()) {
        if (!array.isNull(i)) out.add(array.optString(i))
    }
    return out
}

fun JSONObject.stringMap(key: String): Map<String, String> {
    val source = obj(key) ?: return emptyMap()
    val out = LinkedHashMap<String, String>()
    val iterator = source.keys()
    while (iterator.hasNext()) {
        val k = iterator.next()
        if (!source.isNull(k)) out[k] = source.str(k)
    }
    return out
}

fun JSONObject.intMap(key: String): Map<String, Int> {
    val source = obj(key) ?: return emptyMap()
    val out = LinkedHashMap<String, Int>()
    val iterator = source.keys()
    while (iterator.hasNext()) {
        val k = iterator.next()
        out[k] = source.int(k)
    }
    return out
}

fun JSONObject.toJsonString(): String = toString()

fun jsonOf(vararg pairs: Pair<String, Any?>): JSONObject {
    val out = JSONObject()
    for ((key, value) in pairs) {
        if (value != null) out.put(key, value)
    }
    return out
}

fun JSONArray.toJsonObjectList(): List<JSONObject> {
    val out = ArrayList<JSONObject>(length())
    for (i in 0 until length()) optJSONObject(i)?.let { out.add(it) }
    return out
}

fun JSONArray.toStringList(): List<String> {
    val out = ArrayList<String>(length())
    for (i in 0 until length()) if (!isNull(i)) out.add(optString(i))
    return out
}
