package org.openbanners.app.rerouter

/*
 * Port of the website's src/bannerRerouter/routeGenerator.js, part 1: geometry, targets and scores.
 * Kept line-by-line close to the JavaScript (same names, same evaluation order) so the routes match exactly;
 * see JsCompat.kt for the JavaScript number/sort semantics this relies on.
 */

internal const val EARTH_RADIUS_METERS = 6371000.0
internal const val DEFAULT_MISSIONS = 12
internal const val BASE_TARGET_MIN_M = 4500.0
internal const val BASE_TARGET_MAX_M = 5500.0
internal const val BASE_HARD_MAX_TOTAL_M = 20000.0
internal const val MAX_LEG_M = 450.0
internal const val SECTORS = 16.0
internal const val RING_RADIUS_MIN_M = 1000.0
internal const val RING_RADIUS_MAX_M = 2200.0
internal const val DENSITY_RADIUS_M = 80.0
internal const val MAX_TAIL_M = 250.0
internal const val MAX_BRIDGE_STEPS = 16
internal const val MIN_PROGRESS_M = 1.0
internal const val MAX_NEAR_INSERTIONS = 50
internal const val MAX_NEAR_SCAN = 800
internal const val MAX_TOTAL_INSERTS = 3000
internal const val MAX_EXTEND_TRIES = 3000
internal const val TOPK_BACKBONE_PICK = 3
internal const val RESTARTS = 5
internal const val ATTEMPTS = 3
internal const val HARD_BOUND_RESTARTS = 8
internal const val HARD_BOUND_ATTEMPTS = 5
internal const val LOOP_REPAIR_UNUSED_LIMIT = 24
internal const val LOOP_REPAIR_SWAP_LIMIT = 14
internal const val UNIQUE_SEARCH_STALE_BATCH_LIMIT = 3
internal const val PI = Math.PI
internal const val PPM = Umm.PORTALS_PER_MISSION

/** An annotated portal (prepareAnnotatedPortals): pool portal + local x/y metres from the start + density. */
internal class RPortal(val src: PoolPortal, val x: Double, val y: Double) {
    val portalKey: String = src.portalKey
    val latitude: Double = src.latitude
    val longitude: Double = src.longitude
    val sourceOrderIndex: Int = src.sourceOrderIndex
    val title: String get() = src.title
    var density: Int = 0
}

/** Cancellation hook for the running generation (set per thread by RouteGenerator.generate). */
internal val cancelHook = ThreadLocal<(() -> Unit)?>()
internal fun checkCancelled() { cancelHook.get()?.invoke() }

internal fun toRadians(value: Double): Double = (value * PI) / 180

internal fun clamp(value: Double, minimum: Double, maximum: Double): Double = Math.min(maximum, Math.max(minimum, value))

internal fun max3(a: Double, b: Double, c: Double) = Math.max(Math.max(a, b), c)
internal fun max4(a: Double, b: Double, c: Double, d: Double) = Math.max(Math.max(Math.max(a, b), c), d)

internal fun dedupeRoundedNumbers(values: List<Double>, precision: Int = 3): List<Double> {
    val seen = HashSet<Double>()
    val out = ArrayList<Double>()
    values.forEach { value ->
        if (!value.isFinite()) return@forEach
        var normalized = Js.toFixed(value, precision).toDouble()
        if (normalized == 0.0) normalized = 0.0
        if (!seen.add(normalized)) return@forEach
        out += normalized
    }
    return out
}

internal fun calculateDistanceMeters(a: RPortal?, b: RPortal?): Double {
    if (a == null || b == null) return 0.0
    return haversine(a.latitude, a.longitude, b.latitude, b.longitude)
}

internal fun haversine(latA: Double, lngA: Double, latB: Double, lngB: Double): Double {
    val latitudeDelta = toRadians(latB - latA)
    val longitudeDelta = toRadians(lngB - lngA)
    val latitudeA = toRadians(latA)
    val latitudeB = toRadians(latB)
    val haversineTerm =
        Js.sin(latitudeDelta / 2) * Js.sin(latitudeDelta / 2) +
            Js.cos(latitudeA) * Js.cos(latitudeB) * Js.sin(longitudeDelta / 2) * Js.sin(longitudeDelta / 2)
    val centralAngle = 2 * Js.atan2(Js.sqrt(haversineTerm), Js.sqrt(1 - haversineTerm))
    return EARTH_RADIUS_METERS * centralAngle
}

/** formatDistance(): "640 m" / "5.2 km" (English; the page translates "Unavailable"). */
internal fun formatDistance(distanceMeters: Double): String {
    if (!distanceMeters.isFinite()) return "Unavailable"
    if (distanceMeters < 1000) return Js.intString(Js.round(distanceMeters)) + " m"
    return Js.toFixed(distanceMeters / 1000, 1) + " km"
}

internal fun coordKey(portal: RPortal?): String? = portal?.portalKey

internal fun bearingRadians(a: RPortal, b: RPortal): Double {
    val y = Js.sin(toRadians(b.longitude - a.longitude)) * Js.cos(toRadians(b.latitude))
    val x = Js.cos(toRadians(a.latitude)) * Js.sin(toRadians(b.latitude)) -
        Js.sin(toRadians(a.latitude)) * Js.cos(toRadians(b.latitude)) * Js.cos(toRadians(b.longitude - a.longitude))
    val angle = Js.atan2(y, x)
    return (angle + 2 * PI) % (2 * PI)
}

internal class Segment(val distance: Double, val t: Double)

internal fun segmentDistanceMeters(point: RPortal, segmentStart: RPortal, segmentEnd: RPortal): Segment {
    val vectorX = segmentEnd.x - segmentStart.x
    val vectorY = segmentEnd.y - segmentStart.y
    val relativeX = point.x - segmentStart.x
    val relativeY = point.y - segmentStart.y
    val vectorLengthSquared = vectorX * vectorX + vectorY * vectorY
    if (vectorLengthSquared == 0.0) {
        return Segment(Js.hypot(point.x - segmentStart.x, point.y - segmentStart.y), 0.0)
    }
    val t = clamp((relativeX * vectorX + relativeY * vectorY) / vectorLengthSquared, 0.0, 1.0)
    val closestX = segmentStart.x + t * vectorX
    val closestY = segmentStart.y + t * vectorY
    return Segment(Js.hypot(point.x - closestX, point.y - closestY), t)
}

internal class LoopClosureConfig(
    val mode: String,
    val preferredTailGapMeters: Double,
    val acceptableTailGapMeters: Double,
    val tailPenaltyWeight: Double,
    val shouldExtendTail: Boolean,
    val includesReturnToStart: Boolean,
)

private val STRICT_CONFIG = LoopClosureConfig(Umm.LOOP_CLOSURE_MODE_STRICT, 120.0, 180.0, 2.8, true, true)
private val NO_LOOP_CONFIG = LoopClosureConfig(Umm.LOOP_CLOSURE_MODE_NO_LOOP, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, 0.0, false, false)
private val PREFER_CONFIG = LoopClosureConfig(Umm.LOOP_CLOSURE_MODE_PREFER, 250.0, 325.0, 0.75, true, true)

internal fun getLoopClosureConfig(options: RouteOptions): LoopClosureConfig = when (Umm.normalizeLoopClosureMode(options.loopClosureMode)) {
    Umm.LOOP_CLOSURE_MODE_STRICT -> STRICT_CONFIG
    Umm.LOOP_CLOSURE_MODE_NO_LOOP -> NO_LOOP_CONFIG
    else -> PREFER_CONFIG
}

internal fun routeUsesPathDistance(options: RouteOptions) = !getLoopClosureConfig(options).includesReturnToStart
internal fun getRouteDistanceMode(options: RouteOptions) = if (routeUsesPathDistance(options)) "path" else "loop"
internal fun getRouteDistanceModeLabel(options: RouteOptions) = if (routeUsesPathDistance(options)) "Path" else "Loop"
internal fun routeRequiresStrictLoopClosure(options: RouteOptions) = getLoopClosureConfig(options).mode == Umm.LOOP_CLOSURE_MODE_STRICT

internal fun getTailGapMeters(portals: List<RPortal>): Double {
    if (portals.size < 2) return 0.0
    return calculateDistanceMeters(portals[portals.size - 1], portals[0])
}

internal fun routeMatchesLoopClosure(portals: List<RPortal>, options: RouteOptions): Boolean {
    val config = getLoopClosureConfig(options)
    if (!config.includesReturnToStart) return true
    return getTailGapMeters(portals) <= config.acceptableTailGapMeters
}

/** getRouteTargets(). */
internal class Targets(
    val exactPortalCount: Int,
    val segmentCount: Int,
    val defaultTargetMinMeters: Double,
    val defaultTargetMaxMeters: Double,
    val defaultTargetCenterMeters: Double,
    val targetMinMeters: Double,
    val targetMaxMeters: Double,
    val preferredTargetMinMeters: Double,
    val preferredTargetMaxMeters: Double,
    val preferredTargetCenterMeters: Double,
    val hardMinMeters: Double?,
    val hasHardMinMeters: Boolean,
    val hardMaxMeters: Double,
    val hasHardMaxMeters: Boolean,
    val generationMaxMeters: Double,
    val requiresExpandedSearch: Boolean,
    val distanceStretchRatio: Double,
    val effectiveTargetMinMeters: Double,
    val defaultAverageHopMeters: Double,
    val preferredAverageHopMeters: Double,
    val minimumAverageHopMeters: Double,
    val prefersExtendedDistance: Boolean,
    val prefersLongHopSearch: Boolean,
)

internal fun getRouteTargets(missionCount: Int, routeOptions: RouteOptions): Targets {
    val scale = missionCount.toDouble() / DEFAULT_MISSIONS
    val options = routeOptions.normalized()
    val exactPortalCount = missionCount * PPM
    val segmentCount = Math.max(1, exactPortalCount - (if (routeUsesPathDistance(options)) 1 else 0))
    val defaultMinMeters = BASE_TARGET_MIN_M * scale
    val defaultMaxMeters = BASE_TARGET_MAX_M * scale
    val customMinMeters = options.minLoopDistanceMeters
    val customMaxMeters = options.maxLoopDistanceMeters
    var targetMinMeters = customMinMeters ?: defaultMinMeters
    var targetMaxMeters = customMaxMeters ?: defaultMaxMeters
    var preferredTargetMinMeters = defaultMinMeters
    var preferredTargetMaxMeters = defaultMaxMeters
    if (customMinMeters != null && customMaxMeters == null) targetMaxMeters = Math.max(defaultMaxMeters, targetMinMeters)
    if (customMaxMeters != null && customMinMeters == null) targetMinMeters = Math.min(defaultMinMeters, targetMaxMeters)
    if (customMinMeters != null) preferredTargetMinMeters = Math.max(preferredTargetMinMeters, customMinMeters)
    if (customMaxMeters != null) preferredTargetMaxMeters = Math.min(preferredTargetMaxMeters, customMaxMeters)
    if (preferredTargetMinMeters > preferredTargetMaxMeters) {
        if (customMinMeters != null && customMaxMeters != null) {
            preferredTargetMinMeters = customMinMeters
            preferredTargetMaxMeters = customMaxMeters
        } else if (customMinMeters != null) {
            preferredTargetMaxMeters = Math.max(defaultMaxMeters, customMinMeters)
        } else if (customMaxMeters != null) {
            preferredTargetMinMeters = Math.min(defaultMinMeters, customMaxMeters)
        }
    }
    val naturalHardMaxMeters = max4(
        BASE_HARD_MAX_TOTAL_M,
        BASE_HARD_MAX_TOTAL_M * scale,
        preferredTargetMaxMeters + 2500,
        preferredTargetMaxMeters * 1.45,
    )
    val hardMaxMeters = customMaxMeters ?: naturalHardMaxMeters
    val generationMaxMeters = Math.min(hardMaxMeters, naturalHardMaxMeters)
    val requiresExpandedSearch =
        (customMinMeters != null && customMinMeters > defaultMinMeters) ||
            (customMaxMeters != null && customMaxMeters < naturalHardMaxMeters)
    val defaultTargetCenterMeters = (defaultMinMeters + defaultMaxMeters) / 2
    val preferredTargetCenterMeters = (preferredTargetMinMeters + preferredTargetMaxMeters) / 2
    val distanceStretchRatio = preferredTargetCenterMeters / Math.max(defaultTargetCenterMeters, 1.0)
    val effectiveTargetMinMeters = customMinMeters ?: defaultMinMeters
    val segments = Math.max(segmentCount, 1).toDouble()
    val defaultAverageHopMeters = defaultTargetCenterMeters / segments
    val preferredAverageHopMeters = preferredTargetCenterMeters / segments
    val minimumAverageHopMeters = targetMinMeters / segments
    val prefersExtendedDistance = preferredTargetMinMeters > defaultMaxMeters * 1.5 || distanceStretchRatio > 1.8
    val prefersLongHopSearch =
        minimumAverageHopMeters >= Math.max(220.0, options.maxSingleHopMeters * 0.62) || distanceStretchRatio > 3.6
    return Targets(
        exactPortalCount, segmentCount, defaultMinMeters, defaultMaxMeters, defaultTargetCenterMeters,
        targetMinMeters, targetMaxMeters, preferredTargetMinMeters, preferredTargetMaxMeters, preferredTargetCenterMeters,
        customMinMeters, customMinMeters != null, hardMaxMeters, customMaxMeters != null, generationMaxMeters,
        requiresExpandedSearch, distanceStretchRatio, effectiveTargetMinMeters, defaultAverageHopMeters,
        preferredAverageHopMeters, minimumAverageHopMeters, prefersExtendedDistance, prefersLongHopSearch,
    )
}

internal fun routeMatchesHardDistanceBounds(distanceMeters: Double, targets: Targets): Boolean {
    val hardMin = targets.hardMinMeters
    if (targets.hasHardMinMeters && hardMin != null && hardMin.isFinite() && distanceMeters < hardMin) return false
    if (targets.hasHardMaxMeters && targets.hardMaxMeters.isFinite() && distanceMeters > targets.hardMaxMeters) return false
    return true
}

internal fun pathLength(portals: List<RPortal>): Double {
    if (portals.size < 2) return 0.0
    var total = 0.0
    for (index in 1 until portals.size) total += calculateDistanceMeters(portals[index - 1], portals[index])
    return total
}

internal fun loopLength(portals: List<RPortal>): Double {
    if (portals.size < 2) return 0.0
    return pathLength(portals) + calculateDistanceMeters(portals[portals.size - 1], portals[0])
}

internal fun getRouteDistanceMeters(portals: List<RPortal>, options: RouteOptions): Double =
    if (routeUsesPathDistance(options)) pathLength(portals) else loopLength(portals)

internal fun withLockedEndPortal(portals: List<RPortal>, endPortal: RPortal?): List<RPortal> {
    if (endPortal == null) return portals
    val endKey = coordKey(endPortal)
    val out = ArrayList<RPortal>(portals.size + 1)
    portals.forEach { if (coordKey(it) != endKey) out += it }
    out += endPortal
    return out
}

internal fun getProjectedRouteDistanceMeters(portals: List<RPortal>, options: RouteOptions, endPortal: RPortal?): Double =
    getRouteDistanceMeters(withLockedEndPortal(portals, endPortal), options)

/** getProjectedRouteDistanceMeters([...route, portal], ...) without building the array twice. */
internal fun projectedDistanceWith(route: List<RPortal>, portal: RPortal, options: RouteOptions, endPortal: RPortal?): Double {
    val list = ArrayList<RPortal>(route.size + 1)
    list.addAll(route)
    list += portal
    return getProjectedRouteDistanceMeters(list, options, endPortal)
}

internal fun preferredMin(targets: Targets) = targets.preferredTargetMinMeters
internal fun preferredMax(targets: Targets) = targets.preferredTargetMaxMeters

internal fun getEffectiveDistanceTargetMinMeters(targets: Targets): Double {
    val hardMin = targets.hardMinMeters
    if (targets.hasHardMinMeters && hardMin != null && hardMin.isFinite()) return hardMin
    if (targets.preferredTargetMinMeters.isFinite()) return targets.preferredTargetMinMeters
    return if (targets.targetMinMeters.isFinite()) targets.targetMinMeters else 0.0
}

internal fun estimateAppendDistanceGain(route: List<RPortal>, portal: RPortal?, options: RouteOptions, endPortal: RPortal?): Double {
    if (route.isEmpty() || portal == null) return 0.0
    val lastPortal = route[route.size - 1]
    if (routeUsesPathDistance(options)) {
        if (endPortal != null) {
            return calculateDistanceMeters(lastPortal, portal) + calculateDistanceMeters(portal, endPortal) -
                calculateDistanceMeters(lastPortal, endPortal)
        }
        return calculateDistanceMeters(lastPortal, portal)
    }
    val closurePortal = endPortal ?: route[0]
    return calculateDistanceMeters(lastPortal, portal) + calculateDistanceMeters(portal, closurePortal) -
        calculateDistanceMeters(lastPortal, closurePortal)
}

internal class DistancePressure(val targetHopMeters: Double, val isUnderPressure: Boolean)

internal fun computeDistancePressureState(
    route: List<RPortal>, exactPortalCount: Int, targets: Targets, options: RouteOptions, endPortal: RPortal?,
): DistancePressure {
    val currentDistanceMeters = getProjectedRouteDistanceMeters(route, options, endPortal)
    val remainingInsertions = Math.max(0, exactPortalCount - route.size)
    val exactSegmentCount = Math.max(1, exactPortalCount - (if (routeUsesPathDistance(options)) 1 else 0))
    val effectiveTargetMinMeters = getEffectiveDistanceTargetMinMeters(targets)
    val preferredTargetMinMeters =
        if (targets.preferredTargetMinMeters.isFinite()) targets.preferredTargetMinMeters else effectiveTargetMinMeters
    val remainingDistanceMeters = Math.max(0.0, effectiveTargetMinMeters - currentDistanceMeters)
    val neededAverageMeters = if (remainingInsertions > 0) remainingDistanceMeters / remainingInsertions else 0.0
    val preferredAverageMeters = preferredTargetMinMeters / exactSegmentCount
    val targetHopMeters = Math.max(preferredAverageMeters, neededAverageMeters)
    return DistancePressure(
        targetHopMeters,
        remainingDistanceMeters > 0 && neededAverageMeters > preferredAverageMeters * 0.92,
    )
}

internal fun routeMatchesPreferredDistanceWindow(distanceMeters: Double, targets: Targets): Boolean =
    distanceMeters >= preferredMin(targets) && distanceMeters <= preferredMax(targets)

internal fun turnPenaltyRadians(portals: List<RPortal>): Double {
    if (portals.size < 3) return 0.0
    var total = 0.0
    for (index in 1 until portals.size - 1) {
        val bearingIn = bearingRadians(portals[index - 1], portals[index])
        val bearingOut = bearingRadians(portals[index], portals[index + 1])
        total += Math.abs(((bearingOut - bearingIn + PI) % (2 * PI)) - PI)
    }
    return total
}

internal fun computeDistanceFromTarget(distanceMeters: Double, targets: Targets): Double {
    if (distanceMeters < preferredMin(targets)) return preferredMin(targets) - distanceMeters
    if (distanceMeters > preferredMax(targets)) return distanceMeters - preferredMax(targets)
    return 0.0
}

internal fun computeRouteScore(portals: List<RPortal>, targets: Targets, options: RouteOptions): Double {
    val distanceMeters = getRouteDistanceMeters(portals, options)
    val distancePenalty = computeDistanceFromTarget(distanceMeters, targets)
    val config = getLoopClosureConfig(options)
    val tailGapPenalty = Math.max(0.0, getTailGapMeters(portals) - config.preferredTailGapMeters)
    val turnRoute = if (config.includesReturnToStart && portals.isNotEmpty()) portals + portals[0] else portals
    return 0.45 * distanceMeters +
        420 * turnPenaltyRadians(turnRoute) +
        0.95 * computeHopDistributionPenalty(portals, targets, options) +
        1.5 * distancePenalty +
        config.tailPenaltyWeight * tailGapPenalty -
        28 * portals.size
}

internal fun getEndAnchorProjectionFraction(portal: RPortal?, endPortal: RPortal?): Double {
    if (portal == null || endPortal == null || !portal.x.isFinite() || !portal.y.isFinite() || !endPortal.x.isFinite() || !endPortal.y.isFinite()) {
        return 0.0
    }
    val endLengthSquared = endPortal.x * endPortal.x + endPortal.y * endPortal.y
    if (endLengthSquared <= 0) return 0.0
    return (portal.x * endPortal.x + portal.y * endPortal.y) / endLengthSquared
}

internal fun getEndAnchorOvershootPenalty(portal: RPortal?, endPortal: RPortal?): Double {
    if (endPortal == null || portal == null || coordKey(portal) == coordKey(endPortal)) return 0.0
    val projectionFraction = getEndAnchorProjectionFraction(portal, endPortal)
    val endLengthMeters = Js.hypot(endPortal.x, endPortal.y)
    if (projectionFraction <= 1.02 || endLengthMeters <= 0) return 0.0
    return (projectionFraction - 1.02) * endLengthMeters
}

internal fun getImportedOrderRangePenalty(portal: RPortal?, startPortal: RPortal?, endPortal: RPortal?): Double {
    if (portal == null || startPortal == null || endPortal == null) return 0.0
    val lowerBound = Math.min(startPortal.sourceOrderIndex, endPortal.sourceOrderIndex)
    val upperBound = Math.max(startPortal.sourceOrderIndex, endPortal.sourceOrderIndex)
    if (portal.sourceOrderIndex < lowerBound) return ((lowerBound - portal.sourceOrderIndex) * 65).toDouble()
    if (portal.sourceOrderIndex > upperBound) return ((portal.sourceOrderIndex - upperBound) * 95).toDouble()
    return 0.0
}

internal fun computeEndAnchorPenalty(portals: List<RPortal>, endPortal: RPortal?): Double {
    if (endPortal == null || portals.isEmpty()) return 0.0
    val normalizedRoute = withLockedEndPortal(portals, endPortal)
    val startPortal = normalizedRoute.getOrNull(0)
    val tailPortals = normalizedRoute.jsSlice(Math.max(0, normalizedRoute.size - 7), -1)
    var previousRemainingDistanceMeters = Double.POSITIVE_INFINITY
    var totalPenalty = 0.0
    for (i in 0 until normalizedRoute.size - 1) {
        val portal = normalizedRoute[i]
        totalPenalty += getEndAnchorOvershootPenalty(portal, endPortal)
        totalPenalty += getImportedOrderRangePenalty(portal, startPortal, endPortal)
    }
    tailPortals.forEach { portal ->
        val remainingDistanceMeters = calculateDistanceMeters(portal, endPortal)
        if (previousRemainingDistanceMeters.isFinite() && remainingDistanceMeters > previousRemainingDistanceMeters + 20) {
            totalPenalty += remainingDistanceMeters - previousRemainingDistanceMeters
        }
        previousRemainingDistanceMeters = remainingDistanceMeters
    }
    return totalPenalty
}

internal fun computeDirectionalBacktrackPenalty(portals: List<RPortal>, endPortal: RPortal?): Double {
    if (endPortal == null || portals.size < 3) return 0.0
    val normalizedRoute = withLockedEndPortal(portals, endPortal)
    var previous = calculateDistanceMeters(normalizedRoute[0], endPortal)
    var penalty = 0.0
    for (i in 1 until normalizedRoute.size - 1) {
        val remaining = calculateDistanceMeters(normalizedRoute[i], endPortal)
        if (remaining > previous + 25) penalty += remaining - previous
        previous = remaining
    }
    return penalty
}

internal fun computeMaxHopMeters(portals: List<RPortal>): Double {
    if (portals.size < 2) return 0.0
    var maxHop = 0.0
    for (index in 1 until portals.size) maxHop = Math.max(maxHop, calculateDistanceMeters(portals[index - 1], portals[index]))
    return maxHop
}

internal fun getRouteHopDistances(portals: List<RPortal>, options: RouteOptions): DoubleArray {
    if (portals.size < 2) return DoubleArray(0)
    val loop = !routeUsesPathDistance(options)
    val hops = DoubleArray(portals.size - 1 + (if (loop) 1 else 0))
    for (i in 1 until portals.size) hops[i - 1] = calculateDistanceMeters(portals[i - 1], portals[i])
    if (loop) hops[hops.size - 1] = calculateDistanceMeters(portals[portals.size - 1], portals[0])
    return hops
}

internal fun computeHopDistributionPenalty(portals: List<RPortal>, targets: Targets, options: RouteOptions): Double {
    val hops = getRouteHopDistances(portals, options)
    if (hops.isEmpty()) return 0.0
    val n = hops.size
    var sum = 0.0
    for (h in hops) sum += h
    val meanHopMeters = sum / n
    val targetHopMeters = Math.max(1.0, if (targets.minimumAverageHopMeters.isFinite()) targets.minimumAverageHopMeters else meanHopMeters)
    var varianceSum = 0.0
    for (h in hops) {
        val d = h - meanHopMeters
        varianceSum += d * d
    }
    val variance = varianceSum / n
    val standardDeviationMeters = Math.sqrt(variance)
    val oversizeThresholdMeters = max3(targetHopMeters * 2.4, meanHopMeters * 2.2, 220.0)
    var oversizePenalty = 0.0
    for (h in hops) oversizePenalty += Math.max(0.0, h - oversizeThresholdMeters)
    var frontLoadPenalty = 0.0
    var cumulative = 0.0
    for (hopIndex in 0 until n) {
        cumulative += hops[hopIndex]
        val expected = ((hopIndex + 1).toDouble() / n) * (meanHopMeters * n)
        val allowance = Math.max(targetHopMeters * 1.15, 220.0)
        if (cumulative > expected + allowance) frontLoadPenalty += cumulative - expected - allowance
    }
    return 1.45 * oversizePenalty + 0.35 * standardDeviationMeters + 0.08 * frontLoadPenalty
}

internal fun computeMissionChunkPenalty(portals: List<RPortal>): Double {
    if (portals.size < PPM) return 0.0
    var penalty = 0.0
    var startIndex = 0
    while (startIndex + PPM <= portals.size) {
        val chunk = portals.subList(startIndex, startIndex + PPM)
        val missionPathMeters = pathLength(chunk)
        val last = chunk[chunk.size - 1]
        val endpoint = calculateDistanceMeters(chunk[0], last)
        var backtrack = 0.0
        var previous = endpoint
        for (i in 1 until chunk.size - 1) {
            val remaining = calculateDistanceMeters(chunk[i], last)
            if (remaining > previous + 20) backtrack += remaining - previous
            previous = remaining
        }
        penalty += 0.75 * Math.max(0.0, missionPathMeters - endpoint) + 210 * turnPenaltyRadians(chunk) + 0.55 * backtrack
        startIndex += PPM
    }
    return penalty
}

internal fun computeAnchorCorridorPenalty(portals: List<RPortal>, endPortal: RPortal?): Double {
    if (endPortal == null || portals.size < 3) return 0.0
    val normalizedRoute = withLockedEndPortal(portals, endPortal)
    val startPortal = normalizedRoute[0]
    val anchorLengthMeters = Math.max(calculateDistanceMeters(startPortal, endPortal), 1.0)
    var penalty = 0.0
    var previousProgress = 0.0
    for (i in 1 until normalizedRoute.size - 1) {
        val portal = normalizedRoute[i]
        val progress = getEndAnchorProjectionFraction(portal, endPortal)
        val lateral = segmentDistanceMeters(portal, startPortal, endPortal).distance
        if (progress < previousProgress - 0.03) penalty += (previousProgress - progress - 0.03) * anchorLengthMeters * 3.4
        if (progress < -0.005) penalty += (-0.005 - progress) * anchorLengthMeters * 12
        if (progress > 1.04) penalty += (progress - 1.04) * anchorLengthMeters * 2.8
        penalty += 0.12 * lateral
        previousProgress = progress
    }
    return penalty
}

internal fun computeProjectedRouteScore(portals: List<RPortal>, targets: Targets, options: RouteOptions, endPortal: RPortal?): Double {
    val normalizedRoute = withLockedEndPortal(portals, endPortal)
    return computeRouteScore(normalizedRoute, targets, options) +
        1.35 * computeEndAnchorPenalty(normalizedRoute, endPortal) +
        0.42 * computeDirectionalBacktrackPenalty(normalizedRoute, endPortal) +
        0.95 * computeAnchorCorridorPenalty(normalizedRoute, endPortal) +
        0.22 * computeMaxHopMeters(normalizedRoute) +
        180 * turnPenaltyRadians(normalizedRoute) +
        0.9 * computeMissionChunkPenalty(normalizedRoute)
}

internal fun prepareAnnotatedPortals(portals: List<PoolPortal>, startPortal: PoolPortal): List<RPortal> {
    val metersPerDegreeLongitude = 111320 * Js.cos(toRadians(startPortal.latitude))
    val metersPerDegreeLatitude = 110540.0
    val annotated = portals.map { p ->
        RPortal(p, (p.longitude - startPortal.longitude) * metersPerDegreeLongitude, (p.latitude - startPortal.latitude) * metersPerDegreeLatitude)
    }
    val n = annotated.size
    for (i in 0 until n) {
        if (i % 64 == 0) checkCancelled()
        val portal = annotated[i]
        var density = 0
        for (j in 0 until n) {
            if (j == i) continue
            if (calculateDistanceMeters(portal, annotated[j]) <= DENSITY_RADIUS_M) density += 1
        }
        portal.density = density
    }
    return annotated
}

internal fun dedupeKeepFirst(portals: List<RPortal>): MutableList<RPortal> {
    val seen = HashSet<String>()
    val out = ArrayList<RPortal>(portals.size)
    portals.forEach { p ->
        val key = coordKey(p) ?: return@forEach
        if (!seen.add(key)) return@forEach
        out += p
    }
    return out
}

internal fun buildUnusedPool(annotatedPortals: List<RPortal>, usedPortalKeys: Set<String?>): MutableList<RPortal> {
    val out = ArrayList<RPortal>()
    annotatedPortals.forEach { if (!usedPortalKeys.contains(coordKey(it))) out += it }
    return out
}

internal fun keySet(portals: List<RPortal>): HashSet<String?> {
    val set = HashSet<String?>(portals.size * 2)
    portals.forEach { set += coordKey(it) }
    return set
}

/** JS sort by a numeric key (comparator key(a) - key(b)); the key is computed once per element. */
internal fun <T> sortByKey(list: MutableList<T>, key: (T) -> Double): MutableList<T> {
    if (list.size < 2) return list
    val keyed = ArrayList<Pair<T, Double>>(list.size)
    list.forEach { keyed += it to key(it) }
    Js.sort(keyed) { a, b -> a.second - b.second }
    for (i in keyed.indices) list[i] = keyed[i].first
    return list
}

/** JS sort by a numeric key, descending (comparator key(b) - key(a)). */
internal fun <T> sortByKeyDescending(list: MutableList<T>, key: (T) -> Double): MutableList<T> {
    if (list.size < 2) return list
    val keyed = ArrayList<Pair<T, Double>>(list.size)
    list.forEach { keyed += it to key(it) }
    Js.sort(keyed) { a, b -> b.second - a.second }
    for (i in keyed.indices) list[i] = keyed[i].first
    return list
}

/** Array.prototype.splice(array.indexOf(item), 1) by identity (indexOf -1 removes the last element, as in JS). */
internal fun <T> MutableList<T>.spliceOut(item: T) {
    var index = -1
    for (i in indices) if (this[i] === item) { index = i; break }
    if (index >= 0) removeAt(index) else if (isNotEmpty()) removeAt(size - 1)
}

/** Array.prototype.includes by identity. */
internal fun <T> List<T>.containsSame(item: T): Boolean {
    for (e in this) if (e === item) return true
    return false
}
