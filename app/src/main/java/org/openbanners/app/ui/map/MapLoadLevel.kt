package org.openbanners.app.ui.map

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.max
import org.openbanners.app.data.BannerQuery

/**
 * When the Map loads every banner in view and when only the biggest ones (website discoveryMapData.js
 * MIN_LOAD_TILE_LEVEL / isTooFarOutToLoad, 2027-01-02, Michael: "I need to zoom in quite far on the map before it
 * starts loading banners"). The view's tile level is the level whose power-of-two degree tiles are at least half the
 * view's larger side; below level 6 (5.6° tiles, about a country: zoom 6 on a phone) the map shows an overview of the
 * banners with the most missions instead of the closest ones, and says "Only the biggest banners – zoom in to see all".
 * It used to stay empty below zoom 9.5.
 */
object MapLoadLevel {
    const val MIN_LOAD_TILE_LEVEL = 6

    /** Longitude span of [b]; a view across the date line (west > east) wraps. */
    private fun lngSpan(b: BannerQuery.Bounds): Double {
        val d = b.maxLng - b.minLng
        return if (d < 0) d + 360 else d
    }

    fun tileLevel(b: BannerQuery.Bounds): Int {
        val span = max(max(abs(b.maxLat - b.minLat), lngSpan(b)), 1e-6)
        return floor(log2(360 / (span / 2))).toInt().coerceIn(0, 18)
    }

    fun tooFarOut(b: BannerQuery.Bounds): Boolean = tileLevel(b) < MIN_LOAD_TILE_LEVEL

    /** [b] as a valid Bannergress box: inside ±90/±180, and the whole width of the world when it crosses the date line. */
    fun queryBounds(b: BannerQuery.Bounds): BannerQuery.Bounds {
        val wraps = b.maxLng < b.minLng || lngSpan(b) >= 360
        return BannerQuery.Bounds(
            minLat = b.minLat.coerceIn(-90.0, 90.0), maxLat = b.maxLat.coerceIn(-90.0, 90.0),
            minLng = if (wraps) -180.0 else b.minLng.coerceIn(-180.0, 180.0),
            maxLng = if (wraps) 180.0 else b.maxLng.coerceIn(-180.0, 180.0),
        )
    }
}
