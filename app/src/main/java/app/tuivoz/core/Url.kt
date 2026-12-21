/** URL helpers for the configurable TuiVoz API host. */
package app.tuivoz.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.text.Normalizer
import java.util.Locale

private val combiningMarksRe = Regex("\\p{M}+")
private val nonSlugCharsRe = Regex("[^a-z0-9]+")

/**
 * Accepts a bare domain, a full TuiVoz URL with path/query/fragment, or a URL without scheme.
 * Returns only the origin, e.g. https://tuivoz.vercel.app
 */
fun normalizeTuiVozBaseUrl(input: String): String? {
    val raw = input.trim()
    if (raw.isEmpty()) return null
    val withScheme = when {
        raw.startsWith("//") -> "https:$raw"
        raw.contains("://") -> raw
        else -> "https://$raw"
    }
    val url = withScheme.toHttpUrlOrNull() ?: return null
    if (url.scheme != "http" && url.scheme != "https") return null
    if (url.host.isBlank()) return null
    val defaultPort = (url.scheme == "http" && url.port == 80) || (url.scheme == "https" && url.port == 443)
    return buildString {
        append(url.scheme).append("://").append(url.host)
        if (!defaultPort) append(':').append(url.port)
    }
}

fun slugify(text: String): String {
    val lowered = text.lowercase(Locale.ROOT).replace('đ', 'd')
    val decomposed = Normalizer.normalize(lowered, Normalizer.Form.NFD)
    val plain = decomposed.replace(combiningMarksRe, "")
    return plain.replace(nonSlugCharsRe, "-").trim('-')
}

fun threadWebPath(threadId: Long, title: String): String {
    val slug = slugify(title)
    return if (slug.isNotEmpty()) "/t/$slug.$threadId/" else "/t/$threadId/"
}

fun withPagePath(path: String, page: Int): String {
    val base = if (path.endsWith("/")) path else "$path/"
    return if (page > 1) "${base}page-$page/" else base
}

fun vozPostUrl(threadId: Long, title: String, postId: Long): String {
    if (threadId <= 0L || postId <= 0L) return ""
    val path = threadWebPath(threadId, title).trimEnd('/')
    return "https://voz.vn$path/post-$postId"
}

fun webPostUrl(baseUrl: String, threadId: Long, title: String, page: Int, postId: Long): String {
    if (threadId <= 0L || postId <= 0L) return ""
    val base = baseUrl.trimEnd('/')
    return "$base${withPagePath(threadWebPath(threadId, title), page)}#post-$postId"
}
