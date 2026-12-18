/** URL helpers for the configurable TuiVoz API host. */
package app.tuivoz.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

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
