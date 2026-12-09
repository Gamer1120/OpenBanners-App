package org.openbanners.app

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import org.openbanners.app.data.AppSettings
import org.openbanners.app.data.AuthManager
import org.openbanners.app.data.BannerRepository
import org.openbanners.app.data.BannergressApi
import org.openbanners.app.data.OpenBannersApi
import org.openbanners.app.data.db.AppDatabase
import org.osmdroid.config.Configuration
import java.util.concurrent.TimeUnit

/** Tiny manual DI container. */
class AppContainer(context: Context) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", "OpenBannersApp/${BuildConfig.VERSION_NAME} (Android)").build())
        }
        .build()
    val settings = AppSettings(context)
    val auth = AuthManager(context, http)
    val bannergress = BannergressApi(http, { auth.accessToken() })
    val openBanners = OpenBannersApi(http, { auth.accessToken() })
    val db = AppDatabase.create(context)
    val repo = BannerRepository(db.cache(), bannergress)
    val places = org.openbanners.app.data.PlaceStore(context.filesDir.resolve("places"), bannergress)
}

class OpenBannersApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        org.openbanners.app.i18n.I18n.init(this)
        container = AppContainer(this)
        Configuration.getInstance().apply {
            userAgentValue = "OpenBannersApp/${BuildConfig.VERSION_NAME} (org.openbanners.app)"
            osmdroidBasePath = filesDir.resolve("osmdroid")
            osmdroidTileCache = cacheDir.resolve("osmdroid-tiles")
            tileFileSystemCacheMaxBytes = 200L * 1024 * 1024
            tileFileSystemCacheTrimBytes = 160L * 1024 * 1024
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.http })) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.2).build() }
        .diskCache { DiskCache.Builder().directory(context.cacheDir.resolve("images").toOkioPath()).maxSizeBytes(250L * 1024 * 1024).build() }
        .crossfade(true)
        .build()
}

val Context.container: AppContainer get() = (applicationContext as OpenBannersApp).container
