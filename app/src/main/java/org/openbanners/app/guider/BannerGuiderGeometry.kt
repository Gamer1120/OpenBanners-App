package org.openbanners.app.guider

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Where BannerGuider keeps your location on screen; port of the website's src/bannerGuiderLocationGeometry.js
 * (the pure geometry, without the DOM debug dump). The map follows you with your dot in the middle of the part of
 * the map the mission controls don't cover. On the website the controls sit at the top left, so the dot moves into
 * the band right of them; in the app the controls are a panel at the bottom, so the dot moves into the band above
 * it (same idea, [preferredVerticalCenter] is the app's addition).
 */
object BannerGuiderGeometry {
    const val COMPACT_VIEWPORT_MAX_WIDTH = 480.0
    const val FULL_OVERLAY_OFFSET_MIN_WIDTH = 768.0
    const val COMPACT_OVERLAY_OFFSET_WEIGHT = 1.0

    data class Point(val x: Double, val y: Double)

    data class Rect(val left: Double, val top: Double, val right: Double, val bottom: Double) {
        val width get() = right - left
        val height get() = bottom - top
    }

    data class Horizontal(
        val visibleCenterX: Double,
        val overlayRight: Double?,
        val overlayBandCenterX: Double?,
        val overlayOffsetWeight: Double,
        val targetX: Double,
        val reason: String,
    )

    data class Vertical(val visibleCenterY: Double, val overlayTop: Double?, val targetY: Double, val reason: String)

    data class Geometry(
        val canCalculate: Boolean,
        val reason: String? = null,
        val visibleRect: Rect? = null,
        val horizontal: Horizontal? = null,
        val vertical: Vertical? = null,
        val targetPoint: Point? = null,
    )

    fun clamp(value: Double, low: Double, high: Double) = min(max(value, low), high)

    fun round(value: Double, decimals: Int = 3): Double {
        if (!value.isFinite()) return value
        var m = 1.0
        repeat(decimals) { m *= 10 }
        return (value * m).roundToLong() / m
    }

    /** A usable rect (finite, not empty), rounded like the website; else null. */
    fun normalizeRect(rect: Rect?): Rect? {
        rect ?: return null
        val values = listOf(rect.left, rect.top, rect.right, rect.bottom)
        if (!values.all { it.isFinite() } || rect.width <= 0 || rect.height <= 0) return null
        return Rect(round(rect.left), round(rect.top), round(rect.right), round(rect.bottom))
    }

    fun intersection(first: Rect?, second: Rect?): Rect? {
        if (first == null || second == null) return null
        val r = Rect(max(first.left, second.left), max(first.top, second.top), min(first.right, second.right), min(first.bottom, second.bottom))
        if (r.width <= 0 || r.height <= 0) return null
        return normalizeRect(r)
    }

    fun center(rect: Rect?): Point? = rect?.let { Point(round(it.left + it.width / 2), round(it.top + it.height / 2)) }

    fun overlayOffsetWeight(visibleWidth: Double): Double {
        if (visibleWidth <= COMPACT_VIEWPORT_MAX_WIDTH) return COMPACT_OVERLAY_OFFSET_WEIGHT
        return clamp(
            COMPACT_OVERLAY_OFFSET_WEIGHT + (visibleWidth - COMPACT_VIEWPORT_MAX_WIDTH) /
                (FULL_OVERLAY_OFFSET_MIN_WIDTH - COMPACT_VIEWPORT_MAX_WIDTH) * (1 - COMPACT_OVERLAY_OFFSET_WEIGHT),
            COMPACT_OVERLAY_OFFSET_WEIGHT, 1.0,
        )
    }

    /** The website's rule: with controls on the left, the middle of the band right of them. */
    fun preferredHorizontalCenter(visible: Rect, overlay: Rect?): Horizontal? {
        val c = center(visible) ?: return null
        val fallback = Horizontal(c.x, null, null, 0.0, c.x, "no-overlay")
        overlay ?: return fallback
        val overlayRight = clamp(overlay.right, visible.left, visible.right)
        if (overlayRight <= visible.left || overlayRight >= visible.right) {
            return fallback.copy(overlayRight = overlayRight, reason = "overlay-outside-usable-range")
        }
        val bandCenter = overlayRight + (visible.right - overlayRight) / 2
        val weight = overlayOffsetWeight(visible.width)
        val target = c.x + (bandCenter - c.x) * weight
        return Horizontal(c.x, round(overlayRight), round(bandCenter), round(weight, 4), round(target), "overlay-adjusted")
    }

    /** The app's rule: with the controls along the bottom, the middle of the band above them. */
    fun preferredVerticalCenter(visible: Rect, overlay: Rect?): Vertical? {
        val c = center(visible) ?: return null
        val fallback = Vertical(c.y, null, c.y, "no-overlay")
        overlay ?: return fallback
        val overlayTop = clamp(overlay.top, visible.top, visible.bottom)
        if (overlayTop <= visible.top || overlayTop >= visible.bottom) {
            return fallback.copy(overlayTop = overlayTop, reason = "overlay-outside-usable-range")
        }
        return Vertical(c.y, round(overlayTop), round(visible.top + (overlayTop - visible.top) / 2), "overlay-adjusted")
    }

    /** Whether the controls are a bottom panel (along the bottom edge, at least half the width) rather than a side box. */
    fun isBottomPanel(visible: Rect, overlay: Rect?): Boolean =
        overlay != null && overlay.bottom >= visible.bottom - 1 && overlay.width >= visible.width / 2

    /**
     * Where on the map view (container coordinates) your location should be. [container] and [viewport] in screen
     * coordinates, [overlay] the controls' rect (null: none), [mapSize] the map's own size.
     */
    fun geometry(container: Rect?, viewport: Rect?, overlay: Rect?, mapSize: Point? = null): Geometry {
        val containerRect = normalizeRect(container) ?: return Geometry(false, "missing-map-container-rect")
        val visible = intersection(containerRect, normalizeRect(viewport)) ?: containerRect
        val overlayRect = normalizeRect(overlay)
        val bottom = isBottomPanel(visible, overlayRect)
        val horizontal = preferredHorizontalCenter(visible, if (bottom) null else overlayRect)!!
        val vertical = preferredVerticalCenter(visible, if (bottom) overlayRect else null)!!
        val maxX = mapSize?.x?.takeIf { it.isFinite() } ?: containerRect.width
        val maxY = mapSize?.y?.takeIf { it.isFinite() } ?: containerRect.height
        val target = Point(
            round(clamp(horizontal.targetX - containerRect.left, 0.0, maxX)),
            round(clamp(vertical.targetY - containerRect.top, 0.0, maxY)),
        )
        return Geometry(true, null, visible, horizontal, vertical, target)
    }

    /**
     * The map centre (container point) that puts [userPoint] on [targetPoint] (getCenteredMapTarget): move the
     * current centre by the difference. Null when something is missing (then centre on the user).
     */
    fun centeredMapTarget(targetPoint: Point?, userPoint: Point?, currentCenterPoint: Point?): Point? {
        if (targetPoint == null || userPoint == null || currentCenterPoint == null) return null
        return Point(currentCenterPoint.x - (targetPoint.x - userPoint.x), currentCenterPoint.y - (targetPoint.y - userPoint.y))
    }
}

/** Location following rules of the website's LocationMarker.jsx (pure parts). */
object GuiderLocation {
    const val MIN_DIRECTION_DISTANCE_METERS = 5.0
    const val MIN_DIRECTION_CHANGE_DEGREES = 8.0
    const val MIN_POSITION_CHANGE_METERS = 8.0
    const val MAX_TRACKED_ACCURACY_METERS = 75.0

    fun normalizeHeading(heading: Double?): Double? {
        if (heading == null || !heading.isFinite()) return null
        return ((heading % 360) + 360) % 360
    }

    fun headingDifference(first: Double?, second: Double?): Double {
        if (first == null || second == null || !first.isFinite() || !second.isFinite()) return Double.POSITIVE_INFINITY
        val d = abs(first - second) % 360
        return if (d > 180) 360 - d else d
    }

    /** Compass bearing (0 = north) from one position to the next. */
    fun bearing(fromLat: Double, fromLng: Double, toLat: Double, toLng: Double): Double {
        val lat1 = Math.toRadians(fromLat)
        val lat2 = Math.toRadians(toLat)
        val dLng = Math.toRadians(toLng - fromLng)
        val y = sin(dLng) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLng)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    /** Fixes worse than 75 m are ignored. */
    fun isTrackable(accuracy: Double?) = accuracy == null || !accuracy.isFinite() || accuracy <= MAX_TRACKED_ACCURACY_METERS

    /** The distance a new fix must be from the last one to count as moving (depends on both accuracies). */
    fun acceptThreshold(nextAccuracy: Double?, previousAccuracy: Double?): Double = max(
        MIN_POSITION_CHANGE_METERS,
        max(
            min(if (nextAccuracy != null && nextAccuracy.isFinite()) nextAccuracy * 0.5 else MIN_POSITION_CHANGE_METERS, 24.0),
            min(if (previousAccuracy != null && previousAccuracy.isFinite()) previousAccuracy * 0.35 else MIN_POSITION_CHANGE_METERS, 16.0),
        ),
    )

    /** shouldAcceptPositionUpdate: the first fix, or one far enough from the last. [distance] in metres. */
    fun shouldAccept(hasPrevious: Boolean, distance: Double, nextAccuracy: Double?, previousAccuracy: Double?): Boolean =
        !hasPrevious || distance >= acceptThreshold(nextAccuracy, previousAccuracy)

    /** The direction shown: changes only by 8° or more. */
    fun nextDirection(current: Double?, next: Double?): Double? {
        if (next == null || !next.isFinite()) return current
        if (current != null && current.isFinite() && headingDifference(current, next) < MIN_DIRECTION_CHANGE_DEGREES) return current
        return next
    }
}

/** Mission stepping of the website's MapOverlay / BannerMarkers. currentMission = missions opened so far (0…n). */
object GuiderMissions {
    /** Which missions are drawn: all before starting and at the end, else the one in progress and the next one. */
    fun isShown(index: Int, currentMission: Int, missionCount: Int): Boolean =
        currentMission == 0 || index == currentMission || index + 1 == currentMission || currentMission == missionCount

    /** "3/18", or "-/18" before the first mission. */
    fun counter(currentMission: Int, missionCount: Int) = (if (currentMission != 0) currentMission.toString() else "-") + "/" + missionCount

    fun decrement(currentMission: Int) = if (currentMission > 0) currentMission - 1 else currentMission
    fun increment(currentMission: Int, missionCount: Int) = if (currentMission < missionCount) currentMission + 1 else currentMission

    /** A saved or linked mission number, kept in 0…n. */
    fun coerce(value: Int?, missionCount: Int): Int = (value ?: 0).coerceIn(0, maxOf(missionCount, 0))

    /** Rainbow colours like generateRainbowColors: hsl(i * 360 / n, 100%, 50%) as ARGB. */
    fun rainbowColors(count: Int): List<Int> = (0 until count).map { i -> hueToArgb((i * (360.0 / count)) % 360) }

    /** hsl(hue, 100%, 50%) (the same as HSV with full saturation and value). */
    fun hueToArgb(hue: Double): Int {
        val h = ((hue % 360) + 360) % 360 / 60
        val x = 1 - abs(h % 2 - 1)
        val (r, g, b) = when (h.toInt()) {
            0 -> Triple(1.0, x, 0.0)
            1 -> Triple(x, 1.0, 0.0)
            2 -> Triple(0.0, 1.0, x)
            3 -> Triple(0.0, x, 1.0)
            4 -> Triple(x, 0.0, 1.0)
            else -> Triple(1.0, 0.0, x)
        }
        fun c(v: Double) = kotlin.math.round(v * 255).toInt()
        return (0xFF shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
    }
}
