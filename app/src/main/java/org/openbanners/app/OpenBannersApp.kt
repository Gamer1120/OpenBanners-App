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
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** Tiny manual DI container. */
class AppContainer(context: Context) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", "OpenBannersApp/${BuildConfig.VERSION_NAME} (Android; +https://openbanners.org)").build())
        }
        // Tests only (NavigationContractTest): a faked API answers instead of the network.
        .addInterceptor { chain -> fakeNetwork?.intercept(chain) ?: chain.proceed(chain.request()) }
        .build()

    companion object {
        /** Set by tests before the app starts requests; null in the app. */
        @Volatile var fakeNetwork: okhttp3.Interceptor? = null
    }
    val settings = AppSettings(context)
    val auth = AuthManager(context, http)
    val bannergress = BannergressApi(http, { auth.accessToken() })
    val openBanners = OpenBannersApi(http, { auth.accessToken() })
    val db = AppDatabase.create(context)
    val repo = BannerRepository(db.cache(), bannergress)
    val places = org.openbanners.app.data.PlaceStore(context.filesDir.resolve("places"), bannergress)
    val yourPlaces = org.openbanners.app.data.YourPlaces(places, settings)
    /** Search's "Did you mean …?" (typos, other names via OpenStreetMap Nominatim). */
    val geocoder = org.openbanners.app.data.NominatimGeocoder(http)
    val placeSuggest = org.openbanners.app.data.PlaceSuggest(
        places = { q -> bannergress.places(query = q) },
        geocode = { geocoder.search(it) },
        around = { lat, lng ->
            val near = runCatching {
                bannergress.banners(org.openbanners.app.data.BannerQuery(near = lat to lng, sort = org.openbanners.app.data.BannerSort.CLOSEST, limit = 5))
            }.getOrDefault(emptyList())
            places.chainAt(lat, lng, near.map { it.startPlaceId }).let { it.city ?: it.region ?: it.country }
        },
    )
    val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    val sync = org.openbanners.app.data.SettingsSync(context, openBanners, { auth.state.value.signedIn }, appScope)

    init {
        registerSyncedSettings(context)
        settings.onSyncedChange = { sync.changed(it) }
        appScope.launch {
            var was = auth.state.value.signedIn
            if (was) sync.schedule(1000)
            auth.state.collect { s ->
                if (s.signedIn && !was) sync.schedule(0)
                if (!s.signedIn && was) sync.onSignedOut()
                was = s.signedIn
            }
        }
        appScope.launch { org.openbanners.app.i18n.I18n.refreshOverrides(http) }
    }

    /** The website's synced settings (src/settingsSync.js SETTING_ADAPTERS), in the same JSON formats. */
    private fun registerSyncedSettings(context: Context) {
        val i18nPrefs = context.getSharedPreferences("i18n", Context.MODE_PRIVATE)
        fun adapter(read: () -> JsonElement?, write: (JsonElement?) -> Unit) = object : org.openbanners.app.data.SyncedSetting {
            override fun read() = read()
            override fun write(value: JsonElement?) = write(value)
        }
        sync.register("language", adapter({ i18nPrefs.getString("choice", null)?.let { JsonPrimitive(it) } }) { v ->
            val code = (v as? JsonPrimitive)?.content ?: org.openbanners.app.i18n.I18n.AUTO
            org.openbanners.app.i18n.I18n.setChoice(code)
            appScope.launch { org.openbanners.app.i18n.I18n.refreshOverrides(http) }
        })
        sync.register("mapFilters", adapter({ settings.mapFiltersJson() }) { v -> settings.setMapFilters(org.openbanners.app.data.MapFilters.fromJson(v), fromSync = true) })
        sync.register("mapRowFolded", adapter({ settings.mapRowFolded.value?.let { JsonPrimitive(it) } }) { v -> settings.setMapRowFolded((v as? JsonPrimitive)?.content?.toBooleanStrictOrNull(), fromSync = true) })
        sync.register("viewMode", adapter({ settings.viewModeRaw()?.let { JsonPrimitive(it) } }) { v -> settings.setViewMode((v as? JsonPrimitive)?.content ?: "visual", fromSync = true) })
        sync.register("city", adapter({ settings.cityJson() }) { v ->
            settings.setCity((v as? kotlinx.serialization.json.JsonObject)?.let { runCatching { org.openbanners.app.data.ApiJson.decodeFromJsonElement(org.openbanners.app.data.Place.serializer(), it) }.getOrNull() }, fromSync = true)
        })
        sync.register("introDismissed", adapter({ if (settings.introDismissed.value) JsonPrimitive(true) else null }) { v -> if ((v as? JsonPrimitive)?.content == "true") settings.dismissIntro(fromSync = true) })
        // Mission Day planner's recent plans: SharedPreferences "planner"/"recentPlans", the website's JSON format.
        sync.register("recentPlans", adapter({ org.openbanners.app.planner.RecentPlans.read(context)?.let { runCatching { org.openbanners.app.data.ApiJson.parseToJsonElement(it) }.getOrNull() } }) { v ->
            org.openbanners.app.planner.RecentPlans.write(context, v?.let { org.openbanners.app.data.SettingsMerge.joinRecentPlans(it, null).toString() })
        })
        org.openbanners.app.planner.RecentPlans.onChanged = { appScope.launch { sync.changed("recentPlans") } }
    }

    /** Language picked in the app (also tells settings sync). */
    fun setLanguage(code: String) {
        if (org.openbanners.app.i18n.I18n.setChoice(code)) {
            sync.changed("language")
            appScope.launch { org.openbanners.app.i18n.I18n.refreshOverrides(http) }
        }
    }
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
