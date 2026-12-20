package org.openbanners.app.ui.map

import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * What a tap on a count bubble on the Map does (website DiscoveryMap openCluster): zoom in until the group splits;
 * when even the closest zoom can't split it (banners that start at the same portal), its banners become the list.
 *
 * Plain Web Mercator maths in dp (osmdroid scales its 256 px tiles to the screen density, and the bubbles group
 * within 34 dp), so it can be unit-tested. Positions are (latitude, longitude).
 */
object ClusterZoom {
    /** Dots closer together than this many dp share one count bubble (website CLUSTER_RADIUS_PX). */
    const val RADIUS_DP = 34.0
    private const val TILE_DP = 256.0
    private const val MAX_LAT = 85.05112878

    sealed interface Action
    /** Fly to [latitude], [longitude] (the camera centre) at [zoom]. */
    data class ZoomTo(val latitude: Double, val longitude: Double, val zoom: Double) : Action
    /** Zooming in can't split the group: list its banners. */
    data object ShowGroup : Action

    /** Position in dp on the whole world map at [zoom] (x east, y south). */
    fun project(p: Pair<Double, Double>, zoom: Double): Pair<Double, Double> {
        val size = TILE_DP * 2.0.pow(zoom)
        val s = sin(p.first.coerceIn(-MAX_LAT, MAX_LAT) * PI / 180)
        return (p.second + 180) / 360 * size to (0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * size
    }

    fun unproject(x: Double, y: Double, zoom: Double): Pair<Double, Double> {
        val size = TILE_DP * 2.0.pow(zoom)
        val lat = 90 - 360 * atan(exp((y / size - 0.5) * 2 * PI)) / PI
        return lat to x / size * 360 - 180
    }

    /** How many bubbles [points] make at [zoom], grouped like the Map's dots: each joins the first group within reach. */
    fun groupCount(points: List<Pair<Double, Double>>, zoom: Double, radiusDp: Double = RADIUS_DP): Int {
        val anchors = mutableListOf<Pair<Double, Double>>()
        for (p in points) {
            val (x, y) = project(p, zoom)
            if (anchors.none { (ax, ay) -> (ax - x) * (ax - x) + (ay - y) * (ay - y) <= radiusDp * radiusDp }) anchors += x to y
        }
        return anchors.size
    }

    /** The highest zoom at which all [points] fit in [widthDp] x [heightDp]; infinite when they share one spot. */
    fun fitZoom(points: List<Pair<Double, Double>>, widthDp: Double, heightDp: Double): Double {
        val projected = points.map { project(it, 0.0) }
        val spanX = projected.maxOf { it.first } - projected.minOf { it.first }
        val spanY = projected.maxOf { it.second } - projected.minOf { it.second }
        val zx = if (spanX > 0) log2(max(widthDp, 1.0) / spanX) else Double.POSITIVE_INFINITY
        val zy = if (spanY > 0) log2(max(heightDp, 1.0) / spanY) else Double.POSITIVE_INFINITY
        return min(zx, zy)
    }

    /**
     * What tapping the bubble of [points] does at [zoom]. [widthDp] x [heightDp] is the free part of the map (its
     * size minus padding); [offsetYDp] moves the group up by that much (the bottom sheet covers the map's bottom).
     * Never zooms out: either a zoom-in that splits the group (the whole group in view when possible, otherwise
     * the first half step where it splits, website openCluster), or [ShowGroup].
     */
    fun onTap(
        points: List<Pair<Double, Double>>,
        zoom: Double,
        maxZoom: Double,
        widthDp: Double,
        heightDp: Double,
        offsetYDp: Double = 0.0,
        step: Double = 0.5,
    ): Action {
        if (points.size < 2) return ShowGroup
        val center = (points.maxOf { it.first } + points.minOf { it.first }) / 2 to (points.maxOf { it.second } + points.minOf { it.second }) / 2
        fun target(z: Double): ZoomTo {
            val (x, y) = project(center, z)
            val (lat, lng) = unproject(x, y + offsetYDp, z)
            return ZoomTo(lat, lng, z)
        }
        val fit = min(fitZoom(points, widthDp, heightDp), maxZoom)
        if (fit > zoom + 1e-6 && groupCount(points, fit) > 1) return target(fit)
        var z = zoom + step
        while (z < maxZoom - 1e-6) {
            if (groupCount(points, z) > 1) return target(z)
            z += step
        }
        if (maxZoom > zoom + 1e-6 && groupCount(points, maxZoom) > 1) return target(maxZoom)
        return ShowGroup
    }

    /**
     * The box around [points], safe to hand to osmdroid's zoomToBoundingBox. osmdroid reads a box whose east and
     * west edges are equal as one that goes round the whole world (getLongitudeSpanWithDateLine = 360°), so fitting
     * points that share one longitude (banners or portals at the same spot) zoomed out to the world map. Such a box
     * gets a hair of width; zoomToBoundingBox then caps the zoom at the map's maximum.
     */
    fun safeBox(points: List<GeoPoint>): BoundingBox {
        val box = BoundingBox.fromGeoPointsSafe(points)
        if (box.lonEast > box.lonWest) return box
        val lng = points.first().longitude
        return BoundingBox(box.latNorth, min(lng + 1e-7, 180.0), box.latSouth, min(lng, 180.0 - 1e-7))
    }
}
