package me.jstephan.iptv

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import me.jstephan.iptv.data.Http
import me.jstephan.iptv.data.MetadataCache
import okio.Path.Companion.toOkioPath

/** Sets up the image loader once: thousands of posters and logos, so generous caches and the app's own HTTP client. */
class IptvApplication : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        MetadataCache.init(cacheDir)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { Http.client })) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("images").toOkioPath())
                .maxSizeBytes(512L * 1024 * 1024)
                .build()
        }
        .build()
}
