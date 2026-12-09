package org.openbanners.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.openbanners.app.i18n.tk

enum class ThemeMode(val label: String) { SYSTEM(tk("System default")), LIGHT(tk("Light")), DARK(tk("Dark")) }

/** Map layers: the website's four (src/mapLayers.js) plus "auto" (dark tiles in dark theme, the app's default). */
enum class MapLayer(val id: String, val label: String) {
    AUTO("auto", tk("Automatic")),
    DARK("dark", tk("Dark")),
    OSM("osm", "OpenStreetMap"),
    STREETS("streets", tk("Streets")),
    SATELLITE("satellite", tk("Satellite"));

    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: AUTO }
}

/** Small device settings (SharedPreferences, observed as StateFlows). [onSyncedChange] tells settings sync. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var onSyncedChange: (String) -> Unit = {}

    private val _theme = MutableStateFlow(runCatching { ThemeMode.valueOf(prefs.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM))
    val theme: StateFlow<ThemeMode> = _theme
    private val _dynamicColor = MutableStateFlow(prefs.getBoolean("dynamicColor", true))
    val dynamicColor: StateFlow<Boolean> = _dynamicColor
    private val _onlineOnly = MutableStateFlow(prefs.getBoolean("onlineOnly", true))
    val onlineOnly: StateFlow<Boolean> = _onlineOnly
    private val _filters = MutableStateFlow(prefs.getString("listFilters", null)?.let { runCatching { ApiJson.decodeFromString(BannerFilters.serializer(), it) }.getOrNull() }
        ?: BannerFilters(showOffline = !prefs.getBoolean("onlineOnly", true)))
    val filters: StateFlow<BannerFilters> = _filters
    private val _mapFilters = MutableStateFlow(MapFilters.fromJson(prefs.getString("mapFilters", null)?.let { runCatching { ApiJson.parseToJsonElement(it) }.getOrNull() }))
    val mapFilters: StateFlow<MapFilters> = _mapFilters
    private val _mapLayer = MutableStateFlow(MapLayer.of(prefs.getString("mapLayer", null)))
    val mapLayer: StateFlow<MapLayer> = _mapLayer
    private val _viewMode = MutableStateFlow(prefs.getString("viewMode", null) ?: "visual")
    /** "visual" (pictures, the website's Wall) or "compact" (rows, the website's List). */
    val viewMode: StateFlow<String> = _viewMode
    private val _introDismissed = MutableStateFlow(prefs.getBoolean("introDismissed", false))
    val introDismissed: StateFlow<Boolean> = _introDismissed
    private val _mapRowFolded = MutableStateFlow(if (prefs.contains("mapRowFolded")) prefs.getBoolean("mapRowFolded", false) else null)
    val mapRowFolded: StateFlow<Boolean?> = _mapRowFolded
    private val _city = MutableStateFlow(prefs.getString("city", null)?.let { runCatching { ApiJson.decodeFromString(Place.serializer(), it) }.getOrNull() })
    /** The city picked last (the website's "Around {city}, your last city."). */
    val city: StateFlow<Place?> = _city

    fun setTheme(mode: ThemeMode) { prefs.edit().putString("theme", mode.name).apply(); _theme.value = mode }
    fun setDynamicColor(on: Boolean) { prefs.edit().putBoolean("dynamicColor", on).apply(); _dynamicColor.value = on }
    fun setOnlineOnly(on: Boolean) { prefs.edit().putBoolean("onlineOnly", on).apply(); _onlineOnly.value = on }
    fun setFilters(f: BannerFilters) { prefs.edit().putString("listFilters", ApiJson.encodeToString(BannerFilters.serializer(), f)).apply(); _filters.value = f }
    fun setMapLayer(l: MapLayer) { prefs.edit().putString("mapLayer", l.id).apply(); _mapLayer.value = l }

    fun setMapFilters(f: MapFilters, fromSync: Boolean = false) {
        prefs.edit().putString("mapFilters", f.toJson().toString()).apply(); _mapFilters.value = f.normalized()
        if (!fromSync) onSyncedChange("mapFilters")
    }
    fun setViewMode(mode: String, fromSync: Boolean = false) {
        val m = if (mode == "compact") "compact" else "visual"
        prefs.edit().putString("viewMode", m).apply(); _viewMode.value = m
        if (!fromSync) onSyncedChange("viewMode")
    }
    fun dismissIntro(fromSync: Boolean = false) {
        prefs.edit().putBoolean("introDismissed", true).apply(); _introDismissed.value = true
        if (!fromSync) onSyncedChange("introDismissed")
    }
    fun setMapRowFolded(v: Boolean?, fromSync: Boolean = false) {
        if (v == null) prefs.edit().remove("mapRowFolded").apply() else prefs.edit().putBoolean("mapRowFolded", v).apply()
        _mapRowFolded.value = v
        if (!fromSync) onSyncedChange("mapRowFolded")
    }
    fun setCity(p: Place?, fromSync: Boolean = false) {
        val slim = p?.let { Place(id = it.id, longName = it.longName, shortName = it.shortName, formattedAddress = it.formattedAddress, numberOfBanners = it.numberOfBanners, type = it.type,
            boundaryMinLatitude = it.boundaryMinLatitude, boundaryMaxLatitude = it.boundaryMaxLatitude, boundaryMinLongitude = it.boundaryMinLongitude, boundaryMaxLongitude = it.boundaryMaxLongitude) }
        if (slim == null) prefs.edit().remove("city").apply() else prefs.edit().putString("city", ApiJson.encodeToString(Place.serializer(), slim)).apply()
        _city.value = slim
        if (!fromSync) onSyncedChange("city")
    }

    // Raw values for settings sync (null = never set on this device).
    fun mapFiltersJson(): JsonElement? = if (prefs.contains("mapFilters")) _mapFilters.value.toJson() else null
    fun viewModeRaw(): String? = prefs.getString("viewMode", null)
    fun cityJson(): JsonObject? = _city.value?.let { p ->
        kotlinx.serialization.json.buildJsonObject {
            put("id", kotlinx.serialization.json.JsonPrimitive(p.id))
            p.longName?.let { put("longName", kotlinx.serialization.json.JsonPrimitive(it)) }
            p.shortName?.let { put("shortName", kotlinx.serialization.json.JsonPrimitive(it)) }
            p.formattedAddress?.let { put("formattedAddress", kotlinx.serialization.json.JsonPrimitive(it)) }
            put("numberOfBanners", kotlinx.serialization.json.JsonPrimitive(p.numberOfBanners))
            p.type?.let { put("type", kotlinx.serialization.json.JsonPrimitive(it)) }
        }
    }

    var mapCamera: Triple<Double, Double, Double>?
        get() = if (prefs.contains("mapLat")) Triple(prefs.getFloat("mapLat", 0f).toDouble(), prefs.getFloat("mapLng", 0f).toDouble(), prefs.getFloat("mapZoom", 13f).toDouble()) else null
        set(v) { if (v != null) prefs.edit().putFloat("mapLat", v.first.toFloat()).putFloat("mapLng", v.second.toFloat()).putFloat("mapZoom", v.third.toFloat()).apply() }

    var lastLocation: Pair<Double, Double>?
        get() = if (prefs.contains("locLat")) prefs.getFloat("locLat", 0f).toDouble() to prefs.getFloat("locLng", 0f).toDouble() else null
        set(v) { if (v != null) prefs.edit().putFloat("locLat", v.first.toFloat()).putFloat("locLng", v.second.toFloat()).apply() }

    var recentSearches: List<String>
        get() = prefs.getString("recentSearches", "")!!.split('\n').filter { it.isNotBlank() }
        set(v) { prefs.edit().putString("recentSearches", v.take(8).joinToString("\n")).apply() }
}
