/** Application entry: boots graph. */
package app.tuivoz

import android.app.Application
import android.os.Build
import app.tuivoz.core.AppGraph
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder

class TuiVozApp : Application(), ImageLoaderFactory {
    private val graphRef by lazy { AppGraph(this) }

    override fun newImageLoader(): ImageLoader {
        val graph = graphRef
        return ImageLoader.Builder(this)
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
                add(
                    app.tuivoz.cache.ContentCacheImageFetcher.Factory(
                        context = this@TuiVozApp,
                        cache = graph.contentCache,
                        tokenProvider = { graph.api.token },
                        apiBaseProvider = { graph.api.baseUrl }
                    )
                )
            }
            .diskCache(null as coil.disk.DiskCache?)
            .crossfade(true)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        graph = graphRef
    }

    companion object {
        lateinit var graph: AppGraph
            private set
    }
}
