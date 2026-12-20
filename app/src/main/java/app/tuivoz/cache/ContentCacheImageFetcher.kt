/** Coil fetcher that reads/writes post and avatar images through [ContentCache]. */
package app.tuivoz.cache

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.Fetcher
import coil.fetch.FetchResult
import coil.fetch.SourceResult
import coil.request.Options
import app.tuivoz.data.TuiVozApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import java.io.IOException
import java.util.concurrent.TimeUnit

class ContentCacheImageFetcher(
    private val url: String,
    private val context: Context,
    private val cache: ContentCache,
    private val tokenProvider: () -> String?,
    private val apiBaseProvider: () -> String,
    private val client: OkHttpClient
) : Fetcher {
    override suspend fun fetch(): FetchResult? = withContext(Dispatchers.IO) {
        if (cache.isEnabled) {
            val cached = cache.get(ContentCache.NAMESPACE_IMAGE, url)
            if (cached != null) {
                return@withContext SourceResult(
                    source = ImageSource(Buffer().write(cached.bytes), context),
                    mimeType = cached.mime.ifBlank { guessMime(url) },
                    dataSource = DataSource.DISK
                )
            }
        } else {
            val cached = cache.getMemory(ContentCache.NAMESPACE_IMAGE, url)
            if (cached != null) {
                return@withContext SourceResult(
                    source = ImageSource(Buffer().write(cached.bytes), context),
                    mimeType = cached.mime.ifBlank { guessMime(url) },
                    dataSource = DataSource.MEMORY
                )
            }
        }

        val builder = Request.Builder()
            .url(url)
            .header("Accept", "image/*")
            .header("User-Agent", TuiVozApi.BROWSER_UA)
        val base = apiBaseProvider().trimEnd('/')
        if (base.isNotEmpty() && url.startsWith("$base/")) {
            tokenProvider()?.takeIf { it.isNotBlank() }?.let { builder.header("Authorization", "Bearer $it") }
        }

        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val bytes = response.body?.byteStream()?.use { stream ->
                val maxBytes = 64L * 1024L * 1024L
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) throw IOException("Ảnh quá lớn.")
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            } ?: throw IOException("Ảnh rỗng.")
            if (bytes.isEmpty()) throw IOException("Ảnh rỗng.")
            val mime = response.header("Content-Type")
                ?.substringBefore(';')
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: guessMime(url)
            if (cache.isEnabled) cache.put(ContentCache.NAMESPACE_IMAGE, url, bytes, mime)
            else cache.putMemory(ContentCache.NAMESPACE_IMAGE, url, ContentCache.Entry(bytes, mime))
            SourceResult(
                source = ImageSource(Buffer().write(bytes), context),
                mimeType = mime,
                dataSource = DataSource.NETWORK
            )
        }
    }

    class Factory(
        private val context: Context,
        private val cache: ContentCache,
        private val tokenProvider: () -> String? = { null },
        private val apiBaseProvider: () -> String = { "" }
    ) : Fetcher.Factory<Uri> {
        private val client = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()

        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val scheme = data.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return null
            return ContentCacheImageFetcher(
                url = data.toString(),
                context = context,
                cache = cache,
                tokenProvider = tokenProvider,
                apiBaseProvider = apiBaseProvider,
                client = client
            )
        }
    }

    companion object {
        private fun guessMime(url: String): String {
            val ext = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
            return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "image/jpeg"
        }
    }
}
