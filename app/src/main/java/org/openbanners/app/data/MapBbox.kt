package org.openbanners.app.data

import java.util.Locale

/**
 * The map's shareable area, same format as the website's /map?bbox=west,south,east,north (Leaflet toBBoxString):
 * the place page's Map button and the map's Share send it, openbanners.org/map?bbox=… links open it.
 */
object MapBbox {
    data class Box(val west: Double, val south: Double, val east: Double, val north: Double) {
        val centerLat get() = (south + north) / 2
        val centerLng get() = (west + east) / 2
    }

    fun format(west: Double, south: Double, east: Double, north: Double): String =
        listOf(west, south, east, north).joinToString(",") { String.format(Locale.ROOT, "%.5f", it).trimEnd('0').trimEnd('.') }

    fun of(place: Place): String? {
        val s = place.boundaryMinLatitude ?: return null; val n = place.boundaryMaxLatitude ?: return null
        val w = place.boundaryMinLongitude ?: return null; val e = place.boundaryMaxLongitude ?: return null
        return format(w, s, e, n)
    }

    /** null for anything that isn't four numbers in range with south < north. */
    fun parse(value: String?): Box? {
        val parts = value?.split(',')?.map { it.trim().toDoubleOrNull() } ?: return null
        if (parts.size != 4 || parts.any { it == null || it.isNaN() }) return null
        val (w, s, e, n) = parts.map { it!! }
        if (s < -90 || n > 90 || s >= n || w < -180 || e > 180 || w == e) return null
        return Box(w, s, e, n)
    }

    fun siteUrl(bbox: String) = BannerLinks.SITE + "/map?bbox=" + bbox
}
