package org.openbanners.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode(val label: String) { SYSTEM("System default"), LIGHT("Light"), DARK("Dark") }

/** Small device settings (SharedPreferences, observed as StateFlows). */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _theme = MutableStateFlow(runCatching { ThemeMode.valueOf(prefs.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM))
    val theme: StateFlow<ThemeMode> = _theme
    private val _dynamicColor = MutableStateFlow(prefs.getBoolean("dynamicColor", true))
    val dynamicColor: StateFlow<Boolean> = _dynamicColor
    private val _onlineOnly = MutableStateFlow(prefs.getBoolean("onlineOnly", true))
    val onlineOnly: StateFlow<Boolean> = _onlineOnly

    fun setTheme(mode: ThemeMode) { prefs.edit().putString("theme", mode.name).apply(); _theme.value = mode }
    fun setDynamicColor(on: Boolean) { prefs.edit().putBoolean("dynamicColor", on).apply(); _dynamicColor.value = on }
    fun setOnlineOnly(on: Boolean) { prefs.edit().putBoolean("onlineOnly", on).apply(); _onlineOnly.value = on }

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
