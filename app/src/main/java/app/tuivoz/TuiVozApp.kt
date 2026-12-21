/** Application entry: boots graph. */
package app.tuivoz

import android.app.Application
import android.os.Build
import app.tuivoz.core.AppGraph
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.request.crossfade

class TuiVozApp : Application(), SingletonImageLoader.Factory {
    private val graphRef by lazy { AppGraph(this) }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val graph = graphRef
        return ImageLoader.Builder(this)
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
                add(
                    app.tuivoz.cache.ContentCacheImageFetcher.Factory(
                        cache = graph.contentCache,
                        tokenProvider = { graph.api.token },
                        apiBaseProvider = { graph.api.baseUrl },
                        client = graph.networkClients.image
                    )
                )
            }
            .diskCache(null as coil3.disk.DiskCache?)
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
